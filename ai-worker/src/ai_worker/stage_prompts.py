"""추출 단계별 프롬프트를 만든다. 문구와 응답 스키마는 prompts/ 폴더의 파일이 원본이다.
본문 단계에는 관리자 스키마에서 그 단계가 맡은 필드만 남겨 보내고, 신청자격 단계에는 신청자격 절의 쪽과 그 지시만 보낸다.
모델·문구·쪽 입력을 바꾸면 대표 PDF로 정확도를 다시 확인한다.
"""

import json
from importlib.resources import files

from ai_worker import pages, supply_grouping, tables
from ai_worker.eligibility_pages import EligibilityPages

_PROMPTS = files("ai_worker") / "prompts"


def _prompt_text(name: str) -> str:
    return (_PROMPTS / name).read_text(encoding="utf-8")


_INSTRUCTIONS = _prompt_text("announcement-pdf-extraction.txt")
_SUPPLY_INSTRUCTIONS = _prompt_text("announcement-pdf-supply-extraction.txt")
_SCHEMA = json.loads(_prompt_text("announcement-pdf-extraction-schema.json"))
_TEXT_PREFACE = _prompt_text("text-preface.txt")
_SCHEMA_SUFFIX = _prompt_text("schema-suffix.txt")
_ELIGIBILITY_INSTRUCTIONS = _prompt_text("announcement-pdf-eligibility.txt")
_SUPPLY_TITLES = _prompt_text("announcement-pdf-supply-titles.txt")
_SUPPLY_UNITS = _prompt_text("announcement-pdf-supply-units.txt")

# 단계마다 공고와 상관없이 글자 하나 다르지 않은 앞부분. 모델 호출은 이 부분을 캐시해 다음 공고가 싸게 읽는다.
# 공급 단계의 근거는 원본 쪽이 들어 있는 행 ID다. 첨부 순번 안내(_TEXT_PREFACE)를 함께 주면 모델이 행 ID에 첨부 순번을 쓰기도 한다.
_SUPPLY_HEAD = "[추출 단계: 공급 표]\n" + _SUPPLY_INSTRUCTIONS
_NOTICE_HEAD = _TEXT_PREFACE + "[추출 단계: 공고 본문]\n" + _INSTRUCTIONS + "\n\n"
_ELIGIBILITY_HEAD = "[추출 단계: 신청자격]\n" + _ELIGIBILITY_INSTRUCTIONS + "\n"
FIXED_HEADS = (_SUPPLY_HEAD, _NOTICE_HEAD, _ELIGIBILITY_HEAD)


def _notice_schema() -> str:
    """관리자 스키마에서 본문 단계가 맡은 필드만 남겨 모델이 동시에 채울 필드를 줄인다."""
    schema = json.loads(json.dumps(_SCHEMA))
    root = schema["properties"]
    data = root["data"]
    data_properties = data["properties"]
    data_names = ("announcement", "receptionPlaces", "complexes", "schedules", "unresolvedFields")
    root_names = ("notApplicable", "evidence")
    complex_fields = ("sourceComplexName", "address", "totalHouseholdCount", "parkingCount")

    data["properties"] = {name: data_properties[name] for name in data_names}
    data["properties"]["complexes"] = _project_complex_schema(data_properties["complexes"], complex_fields)
    data["required"] = [name for name in data["required"] if name in data_names]
    schema["properties"] = {name: value for name, value in root.items() if name in (*root_names, "data")}
    schema["required"] = [name for name in schema["required"] if name in schema["properties"]]
    return json.dumps(schema, ensure_ascii=False, indent=2)


def _project_complex_schema(schema: dict, fields: tuple[str, ...]) -> dict:
    item = json.loads(json.dumps(schema))
    properties = item["items"]["properties"]
    item["items"]["properties"] = {name: properties[name] for name in fields}
    item["items"]["required"] = [name for name in item["items"]["required"] if name in fields]
    return item


def supply_prompt(selected: pages.PromptPages) -> str:
    return _SUPPLY_HEAD + "\n\n" + _table_titles(selected.supply_tables) + _unit_tables(selected.supply_tables) \
        + selected.supply_text


def _unit_tables(supply_tables: list[tables.SupplyTable]) -> str:
    """집마다 호수를 한 줄씩 적은 표(매입임대)가 있는 공고에만 붙는 머리글. 공통 지시문은 주택형 표만 다뤄, 모델이 모집수를 비우고
    다른 동의 같은 호수(가동 501·나동 501)를 가리지 못했다. 동과 신청 대상은 표 위 글에 있어 함께 준다."""
    units = [table for table in supply_tables if "unitNumber" in table.columns and (table.header_found or not table.ambiguous)]
    if not units:
        return ""
    return _SUPPLY_UNITS + _title_lines(units) + "\n\n"


def _title_lines(supply_tables: list[tables.SupplyTable]) -> str:
    return "\n".join(f"- [표 {table.number} / 원본 {table.page}쪽] {' / '.join(table.title.splitlines()) or '(없음)'}"
                     for table in supply_tables)


def _table_titles(supply_tables: list[tables.SupplyTable]) -> str:
    """단지마다 표를 따로 두고 단지·블록 이름을 표 위 제목에 적은 공고에만 붙는 머리글. 표 행에는 단지명이 없어 표 위 글을 주지
    않으면 모델이 단지를 가릴 수 없고, 같은 이름의 주택형이 한 단지로 합쳐진다(부천시 행복주택 5개 단지). 그 밖의 공고에는 붙지 않아
    공통 지시문과 표 입력이 그대로다."""
    titled = supply_grouping.tables_titled_apart(supply_tables)
    if not titled:
        return ""
    return _SUPPLY_TITLES + _title_lines(titled) + "\n\n"


def notice_prompt(selected: pages.PromptPages) -> str:
    # 공급표의 열 역할을 읽었는데 단지명 열이 없으면 단지명이 표 밖(건설위치·블록 제목)에 있다. 표를 읽지 못했으면 단지명 열이 있는지 모른다.
    no_column = selected.supply_tables and not selected.table_structure_fallback
    candidates = "\n".join(f"- {name}" for name in selected.complex_candidates) or (
        "(후보 없음: 공급 표에 단지명 열이 없음)" if no_column else "(후보를 읽지 못함)")
    context = "[공급 표에서 읽은 단지명 후보]\n" + candidates + "\n\n"
    return (_NOTICE_HEAD + context + _SCHEMA_SUFFIX
            + _notice_schema() + "\n\n" + selected.notice_text)


def eligibility_prompt(source: EligibilityPages) -> str:
    """신청자격 단계는 신청자격 절의 쪽만 읽는다. 응답 형식은 지시문에 있어 스키마를 따로 붙이지 않는다(출력이 길수록 느리다).
    공급표가 신청자를 묶음(가군·나군)으로 나눴으면 그 이름을 주어 신청 경로를 공급대상에 잇게 한다."""
    groups = ""
    if source.applicant_groups:
        groups = "[공급표의 신청자 묶음]\n" + "\n".join(f"- {name}" for name in source.applicant_groups) + "\n\n"
    return _ELIGIBILITY_HEAD + groups + source.text
