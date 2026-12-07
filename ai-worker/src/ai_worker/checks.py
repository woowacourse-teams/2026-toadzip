"""모델이 돌려준 추출 JSON을 관리 화면에 넘기기 전에 다듬는다.

모델은 첨부한 쪽 기준 번호를 쓰므로 원본 쪽 번호로 바꾼다. 자주 어기는 규칙과 검산 불일치는 값을 고치지 않고
경고로만 남겨 관리자가 보정 화면에서 확인하게 한다. 행 모집수와 대상별 합계처럼 화면이 이미 검산하는 것은 여기서 다시 하지 않는다.
"""

import json
import re
from functools import lru_cache
from decimal import ROUND_HALF_UP, Decimal, InvalidOperation
from typing import TYPE_CHECKING

from ai_worker.extraction import MODEL_RESPONSE_INVALID, PermanentError

if TYPE_CHECKING:
    from ai_worker.source_frame import SourceSupplyRow
    from ai_worker.supply_sheet import SupplySheet, Unit

INVALID_CODE = MODEL_RESPONSE_INVALID
_DATE = re.compile(r"\d{4}-\d{2}-\d{2}")


class PdfDefect(str):
    """PDF 자체의 문제를 알리는 경고. 이 경고만 자동 공개를 보류한다(holds_publication). PDF를 읽지 못했거나 단계끼리 읽은 값이
    달라, 또는 모델 답을 읽지 못해 공급행·수량·단지 값이 빠지거나 틀렸을 수 있는 경고가 여기 든다.
    LH·GH 공급 API와의 대조, 값 형태에 대한 권고, 처리 안내처럼 그 밖의 경고는 평범한 문자열이라 참고로만 남는다.
    표시가 없으면 보류하지 않으므로, 경고를 새로 만들 때는 보류할지 정해 표시한다.
    경고 문구를 바꿔도 분류가 따라가도록 문구가 아니라 만든 쪽이 표시한다. 문자열 연산을 거치면 표시가 사라지므로 경고를 가공하지 않는다."""


def holds_publication(warning: str) -> bool:
    return isinstance(warning, PdfDefect)
# 정수(24, 39)는 흔한 주택형 이름이라 소수점이 있을 때만 면적으로 본다(화면의 areaOnlyTypeName과 같은 기준).
_AREA_ONLY = re.compile(r"\d+\.\d+")
_TARGET_NOTATION = re.compile(r"「|\s\(")
_WHITESPACE = re.compile(r"\s+")
# PDF 글꼴에 따라 가운뎃점이 여러 글자로 뽑힌다. 모델이 그중 하나로 옮겨도 같은 글로 본다.
_MIDDLE_DOTS = re.compile(r"[ㆍ․‧•∙・]")
# 공고문은 연도 앞 따옴표를 섞어 쓰고(‘26, ’26, '26) 모델은 인용하며 다른 모양으로 옮긴다.
_QUOTE_MARKS = re.compile("[‘’`´]")
# 모델은 긴 원문을 줄여 인용하며 가운데를 줄임표로 잇는다(물금읍 청운로 41 ... 1105호). 줄임표는 원문 글이 아니라 조각의 경계다.
_ELLIPSIS = re.compile(r"\.{2,}|[…⋯]")
_DATE_FIELDS = ("postedDate", "applicationStartDate", "applicationEndDate", "winnerAnnouncementDate")


def json_object(reply: str) -> dict:
    """응답 뒤에 글이 더 붙는 경우가 있어(평가의 Extra data 실패) 첫 JSON 객체만 읽는다.
    NaN·Infinity는 JSON이 아니어서 화면이 결과를 읽지 못하므로 받지 않는다."""
    start = reply.find("{")
    if start < 0:
        raise PermanentError(INVALID_CODE, "AI 모델 응답에서 JSON을 찾지 못했습니다.")
    try:
        tree, _ = json.JSONDecoder(parse_constant=_reject_constant).raw_decode(reply, start)
    except (json.JSONDecodeError, ValueError) as error:
        raise PermanentError(INVALID_CODE, "AI 모델 응답을 JSON으로 읽지 못했습니다.") from error
    return tree


def first_json_object(reply: str, expected_data: dict[str, type] | None = None) -> dict:
    """본문·공급 단계 응답처럼 추출 결과를 data 아래에 두는 응답을 읽고, 그 단계가 맡은 칸이 있는지 확인한다."""
    tree = json_object(reply)
    data = tree.get("data")
    if not isinstance(data, dict):
        raise PermanentError(INVALID_CODE, "AI 모델 응답에 추출 결과(data)가 없습니다.")
    # 단계별 응답은 관리자 계약의 일부만 갖고, 합친 뒤 최종 구조를 다시 확인한다.
    expected = expected_data or {"announcement": dict, "schedules": list}
    if any(not isinstance(data.get(name), value_type) for name, value_type in expected.items()):
        raise PermanentError(INVALID_CODE, "AI 모델 응답의 추출 단계 형식이 맞지 않습니다.")
    return tree


def _reject_constant(name: str):
    raise ValueError(f"JSON이 아닌 값: {name}")


def review(tree: dict, sheet: "SupplySheet", pages: list[int], texts: list[str], lh_rows: list["SourceSupplyRow"],
           rental_rows: int) -> list[str]:
    """tree의 쪽 번호를 원본 기준으로 바꾸고 tree와 공급표 모델(sheet)의 경고를 돌려준다.
    texts는 원본 PDF 쪽마다 근거 인용문을 찾을 글(단계가 그 쪽을 다른 순서로 읽었으면 그 글도 이어 붙인 것), lh_rows는 참고 목록으로 준 LH API 행,
    rental_rows는 임대조건표에서 센 (주택형, 공급계층) 줄 수다. 공급표 경고는 경로 대신 단지·주택형·공급대상 이름으로 알린다."""
    lh_types = [row.type_name for row in lh_rows]
    warnings: list[str] = []
    _check_sheet_quotes(sheet, len(texts), texts, warnings)
    evidence = remap_pages(objects(tree.get("evidence")), pages, warnings)
    _check_quotes(evidence, texts, warnings)
    data = tree["data"]
    announcement = data["announcement"]
    _check_announcement(announcement, warnings)
    _check_complexes(announcement, objects(data.get("complexes")), warnings)
    for unit in sheet.units:
        _check_unit(unit, _text(announcement.get("postedDate")), set(lh_types), warnings)
    _check_lh_type_names(sheet, set(lh_types), warnings)
    _check_lh_counts(sheet.units, lh_rows, warnings)
    _check_target_count(sheet, rental_rows, warnings)
    return warnings


def _check_sheet_quotes(sheet: "SupplySheet", page_count: int, texts: list[str], warnings: list[str]) -> None:
    """공급표 근거는 원문 행 ID에서 원본 쪽을 복원했다. 쪽 범위와 인용문 낱말이 그 쪽 원문에 있는지만 본다."""
    for cite in sheet.evidence:
        label = sheet.label(cite.owner)
        page = cite.page
        if not isinstance(page, int) or isinstance(page, bool) or not 1 <= page <= page_count:
            warnings.append(PdfDefect(f"{label}: 첨부한 쪽 범위를 벗어난 근거 쪽 번호({page})"))
            continue
        missing = missing_words(_text(cite.quote), texts[page - 1])
        if missing:
            warnings.append(PdfDefect(f"{label}: 근거 인용문의 {', '.join(missing[:3])}이(가) {page}쪽 원문에 없음"))
    for shared in sheet.shared:
        page = shared.page
        if not isinstance(page, int) or isinstance(page, bool) or not 1 <= page <= page_count:
            names = ", ".join(sheet.label(owner) for owner in shared.owners)
            warnings.append(PdfDefect(f"공통 수량({names}): 첨부한 쪽 범위를 벗어난 근거 쪽 번호({page})"))


def _check_lh_type_names(sheet: "SupplySheet", lh_types: set[str], warnings: list[str]) -> None:
    """공급행 틀로 준 LH 주택형 이름(24A)을 PDF 공급 표 표기(24) 대신 옮겼는지 본다. 그 단위의 근거 인용에 이름이 없으면 경고한다."""
    quotes = {cite.owner: _WHITESPACE.sub("", _text(cite.quote)) for cite in sheet.evidence if not cite.field}
    for unit in sheet.units:
        housing_type, quote = _text(unit.name), quotes.get(unit)
        # 공급대상 괄호는 병합 셀이라 표 한 줄 인용에 없을 수 있어 괄호 앞 표기만 대조한다(화면과 같은 기준).
        core = _WHITESPACE.sub("", housing_type).split("(")[0]
        if housing_type in lh_types and quote and core not in quote:
            warnings.append(f"{unit.label()} 주택형 이름: 근거 인용에 없는 LH 주택형 이름({housing_type})")


def remap_pages(items: list[dict], pages: list[int], warnings: list[str],
                texts: list[str] | None = None) -> list[dict]:
    """원본 쪽 번호로 바꾼 항목을 돌려준다. 범위를 벗어난 항목은 그대로 두고 경고한다.
    texts(원본 쪽마다의 글)를 주면, 모델이 [첨부 N쪽 / 원본 M쪽] 표시에서 첨부 번호 대신 원본 번호 M을 적은 경우를 바로잡는다:
    첨부 번호로 바꾼 쪽에 인용문이 없고, 적은 번호가 보낸 원본 쪽이며 그 쪽에 인용문이 있으면 그 쪽을 쓴다."""
    remapped = []
    for item in items:
        page = item.get("page")
        whole = isinstance(page, int) and not isinstance(page, bool)
        mapped = pages[page - 1] if whole and 1 <= page <= len(pages) else None
        if texts is not None and whole and page in pages and page != mapped and _quoted_on(item, texts, page) \
                and (mapped is None or not _quoted_on(item, texts, mapped)):
            mapped = page
        if mapped is None:
            warnings.append(PdfDefect(f"{_label(item)}: 첨부한 쪽 범위를 벗어난 근거 쪽 번호({page})"))
            continue
        item["page"] = mapped
        remapped.append(item)
    return remapped


def _quoted_on(item: dict, texts: list[str], page: int) -> bool:
    quote = _text(item.get("quote"))
    return bool(quote.split()) and 1 <= page <= len(texts) and not missing_words(quote, texts[page - 1])


def missing_words(quote: str, page_text: str) -> list[str]:
    """quote의 낱말 가운데 쪽 글에 없는 것. 모델은 표 한 줄을 칸 순서대로 이어 인용하는데 PDF 글은 칸을 다른 순서로 뽑기도 해서,
    인용문 전체가 아니라 낱말마다 찾는다. 쪽 글의 공백과 줄바꿈, 가운뎃점·따옴표의 모양 차이는 무시한다.
    줄임표로 줄인 인용문은 줄임표를 빼고 앞뒤 조각의 낱말을 같은 방식으로 찾는다. 줄임표뿐인 인용문은 근거가 아니라 통째로 없는 것으로 본다."""
    words = _ELLIPSIS.sub(" ", quote).split()
    if not words and quote.strip():
        return [quote.strip()]
    compact = compact_text(page_text)
    return [word for word in words if _same_marks(word) not in compact]


# 같은 쪽 글을 요건마다 다시 줄이지 않게 기억한다. 워커는 오래 떠 있으므로 한 공고의 쪽 수만큼만 기억한다.
@lru_cache(maxsize=256)
def compact_text(text: str) -> str:
    return _same_marks(_WHITESPACE.sub("", text))


def _same_marks(text: str) -> str:
    return _QUOTE_MARKS.sub("'", _MIDDLE_DOTS.sub("·", text))


def _check_quotes(evidence: list[dict], texts: list[str], warnings: list[str]) -> None:
    """근거 인용문의 낱말이 모두 그 쪽 원문에 있는지 본다. 없으면 값이 다른 쪽에서 왔거나 지어낸 것일 수 있다."""
    for item in evidence:
        page = item["page"]
        missing = missing_words(_text(item.get("quote")), texts[page - 1])
        if missing:
            warnings.append(PdfDefect(f"{_label(item)}: 근거 인용문의 {', '.join(missing[:3])}이(가) {page}쪽 원문에 없음"))


def _check_lh_counts(rows: list["Unit"], lh_rows: list["SourceSupplyRow"], warnings: list[str]) -> None:
    """LH API 행은 공급행을 정하지 않는다. 같은 단지에서 전용면적(소수 둘째 자리)이 공급행의 면적(세부 주택형 포함) 가운데
    하나와 같은 LH 행이 그 공급행에 붙는다. 신청자 구분으로 나뉜 여러 LH 행이 한 공급행에 붙으므로 모집수 합계를 PDF 모집수와 맞대고,
    다르면 경고만 한다(PDF와 API 중 하나를 확인할 일이지 PDF 값을 못 쓰는 것은 아니다). LH 행 수와 공급행 수가 다른 것은 오류가 아니다.
    면적이 없는 LH 행은 맞댈 수 없어 조용히 넘긴다."""
    groups: dict[tuple[str, Decimal], list["SourceSupplyRow"]] = {}
    for lh_row in lh_rows:
        area = area_key(lh_row.exclusive_area)
        if area is not None:
            groups.setdefault((lh_row.complex_label, area), []).append(lh_row)
    if not groups:
        return
    labels = list(dict.fromkeys(label for label, _ in groups))
    pdf_complexes = {_complex_key(_text(row.complex_name)) for row in rows}
    # 같은 단지에서 면적이 겹치는 PDF 행은 화면이 공급행 하나로 접는다(형명만 다른 26A·26B, 신청자 구분 행). 그 행들을 함께 맞댄다.
    clusters: list[tuple[str, list[Decimal], list[int]]] = []
    for index, row in enumerate(rows):
        label = _lh_complex_label(_text(row.complex_name), labels, len(pdf_complexes) == 1)
        areas = list(dict.fromkeys(area for area in map(area_key, row.areas()) if area is not None))
        if label is None or not areas:
            continue
        touching = [cluster for cluster in clusters if cluster[0] == label and set(cluster[1]) & set(areas)]
        merged = (label, list(dict.fromkeys([*(area for cluster in touching for area in cluster[1]), *areas])),
                  sorted([index, *(at for cluster in touching for at in cluster[2])]))
        clusters = [cluster for cluster in clusters if cluster not in touching] + [merged]
    for label, areas, indexes in sorted(clusters, key=lambda cluster: cluster[2][0]):
        counts = [rows[at].values.get("totalSupplyHouseholdCount") for at in indexes]
        # 모집수가 비어 있으면 여러 주택형이 함께 쓰는 모집 칸으로 묶인 단위라 맞대지 않는다.
        if not all(isinstance(count, int) and not isinstance(count, bool) for count in counts):
            continue
        attached = [lh_row for area in areas for lh_row in groups.get((label, area), [])]
        expected = [lh_row.count() for lh_row in attached]
        # LH API는 모집수를 모르면 0을 보낸다. 하나라도 모르면 합계를 맞댈 수 없다.
        if not attached or not all(expected):
            continue
        total, count = sum(expected), sum(counts)
        if total == count:
            continue
        shown = ", ".join(str(area) for area in areas)
        head = (f"{rows[indexes[0]].label()} 모집수: 같은 전용면적({shown}) LH API 공급행 "
                f"{len(attached)}줄의 모집수 합계 {total}와 ")
        if len(indexes) == 1:
            warnings.append(f"{head.removesuffix('와 ')}와 다름({count})")
        else:
            members = ", ".join(rows[at].label() for at in indexes)
            warnings.append(f"{head}같은 면적 PDF 주택형 {len(indexes)}개({members})의 합 {count}가 다름")


def area_key(value: object) -> Decimal | None:
    """전용면적 비교 키. 소수 셋째 자리에서 반올림한다(HALF_UP, 백엔드 HousingTypeAreas와 같은 기준).
    round()는 은행가 반올림으로 26.125를 26.12로, float를 그대로 Decimal로 바꾸면 이진 오차로 26.365를 26.36으로 만든다."""
    if isinstance(value, bool) or not isinstance(value, (int, float, str)):
        return None
    try:
        area = Decimal(str(value).strip())
    except InvalidOperation:
        return None
    return area.quantize(Decimal("0.01"), ROUND_HALF_UP) if area.is_finite() else None


def _lh_complex_label(name: str, labels: list[str], single_pdf_complex: bool) -> str | None:
    """PDF 단지명에 맞는 LH 단지 이름. LH 이름은 "인천부평(도시재생뉴딜) 행복주택"처럼 PDF 표기보다 길어,
    같은 이름이 없으면 PDF 이름이 들어 있는 LH 단지가 하나뿐일 때만 고른다. 양쪽 모두 단지가 하나면 그 단지다."""
    if len(labels) == 1 and single_pdf_complex:
        return labels[0]
    key = _complex_key(name)
    if not key:
        return None
    found = [label for label in labels if _complex_key(label) == key] or [
        label for label in labels if key in _complex_key(label)]
    return found[0] if len(found) == 1 else None


def _complex_key(name: str) -> str:
    return _WHITESPACE.sub("", name)


def _check_target_count(sheet: "SupplySheet", rental_rows: int, warnings: list[str]) -> None:
    """추론을 낮추면 모델이 한 공급계층(예: 기존거주자)을 모든 주택형에서 통째로 빠뜨린다. 그래도 값은 맞아 보여
    다른 검산에 걸리지 않으므로, 공급대상 수가 임대조건표 줄 수보다 적으면 경고한다."""
    targets = len(sheet.entries())
    if targets < rental_rows:
        warnings.append(PdfDefect(f"공급표: 공급대상 {targets}개가 임대조건표 {rental_rows}줄보다 적어 빠진 대상이 있을 수 있음"))


_SUMMARY_WORDS = {"합계", "소계", "계", "총계"}
# 주택형 칸 하나에 여러 형을 적거나(26A/26B) 공급표가 형을 이어 붙인 이름(49A·49B)을 낱낱의 형으로 나눈다.
_TYPE_SEPARATORS = re.compile(r"[\s,，、/·ㆍ․‧•∙・]+")


def missing_housing_types(sheet: dict, row_values: dict[str, dict[str, str]],
                          lh_rows: list["SourceSupplyRow"]) -> list[str]:
    """PDF 보정 저장은 공급표에 없는 주택형을 지우고 이름이 다른 주택형을 새로 만든다(PDF 주택형이 기준, 사용자 결정).
    그래서 PDF 공급표 칸에 있는 주택형이 결과에 빠지면 저장 전에 관리자가 알도록 경고한다. 값은 고치지 않는다.
    row_values는 수량표 데이터 행 ID마다 주택형·주택타입 칸(supply_grouping.type_cells)이고, 주택형 칸이 비어 있는 행은 같은 표의
    윗행 주택형(세로 병합 칸)을 잇는다. 형 하나가 주택형 열(84)이나 주택타입 열(84A) 어느 이름으로든 결과에 있으면 빠진 것이 아니다.
    LH API 행은 공급행을 정하지 않지만, 형명도 전용면적도 같은 주택형이 결과에 하나도 없으면 PDF에서 빠뜨렸을 수 있어 함께 경고한다."""
    types = objects(sheet.get("housingTypes"))
    named = [_text(value.get("name")) for item in types for value in (item, *objects(item.get("houseTypes")))]
    extracted = {token for name in named for token in (_type_key(name), *_type_tokens(name)) if token}
    warnings, seen, current = [], set(), {}
    for row_id, values in row_values.items():
        table = row_id.rsplit(":", 1)[0]
        housing, house = _text(values.get("housingType")).strip(), _text(values.get("houseType")).strip()
        if housing:
            if _type_key(housing) in _SUMMARY_WORDS or _type_key(housing) == "-":
                current.pop(table, None)
                continue
            current[table] = housing
        housing = current.get(table, "")
        if not housing and not house:
            continue
        if any(_covered(name, extracted) for name in (housing, house) if name):
            continue
        label = housing if not house or _type_key(house) == _type_key(housing) else (
            f"{housing}(주택타입 {house})" if housing else house)
        if label not in seen:
            seen.add(label)
            page = row_id.split(":", 1)[0].removeprefix("P")
            warnings.append(PdfDefect(f"원본 {page}쪽 공급표의 주택형 {label}이(가) 추출 결과에 없어 "
                                      "저장하면 지금 공급표의 그 주택형이 지워질 수 있음"))
    areas = {area_key(item.get("exclusiveArea")) for item in types} | {
        area_key(house.get("exclusiveArea")) for item in types for house in objects(item.get("houseTypes"))}
    for lh_row in lh_rows:
        area = area_key(lh_row.exclusive_area)
        # LH 형명은 신청자 괄호를 붙인다(16A(대학생/청년)). 괄호 앞 형명이 결과에 있으면 면적이 비어 있어도 빠진 것이 아니다.
        core = _type_key(lh_row.type_name.split("(")[0])
        # 신청자 구분으로 나뉜 LH 행(44A(청년)·44A(고령자))은 같은 형이라 면적마다 한 번만 알린다.
        if area is None or area in areas or core in extracted or ("LH", area) in seen:
            continue
        seen.add(("LH", area))
        warnings.append(f"LH 공급정보의 주택형 {lh_row.type_name}(전용 {area}㎡)과 형명이나 전용면적이 "
                        "같은 주택형이 추출 결과에 없음")
    return warnings


def _covered(name: str, extracted: set[str]) -> bool:
    """주택형 칸 값이 결과 주택형 이름과 같거나, 칸에 적은 형마다 결과에 있으면 결과에 있는 것이다.
    형명 끝의 신청자·용도 괄호(31AS (주거약자용))는 떼고도 맞대 본다(화면이 주택형을 짝짓는 기준과 같다). 앞 괄호도 뗀다. 윗행
    '29 (주거약자)'의 줄바꿈된 표기가 다음 행 칸에 붙어 '(주거약자) 37'로 읽히고, 신청자 표기는 공급대상이 되어 결과 주택형 이름에 없다."""
    names = dict.fromkeys([name, re.sub(r"\s*\([^)]*\)\s*$", "", name), re.sub(r"^\s*\([^)]*\)\s*", "", name)])
    return any(_type_key(value) in extracted or bool(tokens := _type_tokens(value)) and all(token in extracted for token in tokens)
               for value in names if value)


def _type_key(name: str) -> str:
    return _WHITESPACE.sub("", _MIDDLE_DOTS.sub("·", name))


def _type_tokens(name: str) -> list[str]:
    return [token for token in _TYPE_SEPARATORS.split(name) if token]


def _check_announcement(announcement: dict, warnings: list[str]) -> None:
    for field in _DATE_FIELDS:
        value = _text(announcement.get(field))
        if value and not _DATE.fullmatch(value):
            warnings.append(PdfDefect(f"announcement.{field}: 날짜 형식이 아님({value})"))


def _check_complexes(announcement: dict, complexes: list[dict], warnings: list[str]) -> None:
    title = _text(announcement.get("name"))
    for index, complex_ in enumerate(complexes):
        if title and title == _text(complex_.get("sourceComplexName")):
            warnings.append(PdfDefect(f"complexes[{index}].sourceComplexName: 단지명이 공고 제목 전체와 같음"))


def _check_unit(unit: "Unit", posted_date: str, lh_types: set[str], warnings: list[str]) -> None:
    label = unit.label()
    housing_type = _text(unit.name)
    if housing_type and _AREA_ONLY.fullmatch(housing_type) and housing_type not in lh_types:
        warnings.append(f"{label} 주택형 이름: 면적 숫자만 있음({housing_type})")
    if unit.values.get("commonArea") is not None and unit.values.get("supplyArea") is not None:
        warnings.append(f"{label} 공급면적: 공용면적이 있는데 공급면적도 채워짐")
    move_in = _text(unit.values.get("expectedMoveInMonth"))
    if move_in and len(posted_date) >= 7 and move_in < posted_date[:7]:
        warnings.append(f"{label} 입주 예정 연월: 공고일보다 이른 연월({move_in})")
    for entry in unit.entries:
        name = _text(entry.label)
        if _TARGET_NOTATION.search(name):
            warnings.append(PdfDefect(f"{label} 공급대상: 표기 규칙 위반({name})"))


def _label(item: dict) -> str:
    if "path" in item:
        return _text(item.get("path"))
    return json.dumps(item.get("paths"), ensure_ascii=False, separators=(",", ":"))


def objects(value: object) -> list[dict]:
    """모델이 배열 자리에 다른 값을 넣어도 검사가 멈추지 않게, 객체 항목만 본다."""
    return [item for item in value if isinstance(item, dict)] if isinstance(value, list) else []


def _text(value: object) -> str:
    return value if isinstance(value, str) else ""


# 관리자 화면(extraction.ts validPath)이 읽는 경로 형식. 하나라도 어긋나면 화면이 추출 결과 전체를 거부한다.
_NOTE_PATH = re.compile(r"[A-Za-z][A-Za-z0-9]*(?:\[(?:\d+|\*)\]|\.[A-Za-z][A-Za-z0-9]*)*")


def normalize_note_paths(tree: dict, warnings: list[str]) -> None:
    """모델이 미확인·해당없음 경로를 complexes[].parkingCount처럼 쓰면 화면이 결과 전체를 읽지 못한다.
    빈 순번은 전체([*])로 바꾼다. 그래도 읽을 수 없는 미확인 경로는 읽을 수 있는 앞부분까지 넓히고(범위가 넓어져도 보수적이다),
    해당없음 경로는 넓히면 그 아래 값이 모두 반영에서 빠지므로 빼고 경고로 남긴다."""
    for key, holder, widen in (("unresolvedFields", tree.get("data", {}), True), ("notApplicable", tree, False)):
        kept = []
        for item in objects(holder.get(key)):
            original = item.get("path")
            path = re.sub(r"^\$\.?|^data\.", "", original.strip()).replace("[]", "[*]") if isinstance(original, str) else ""
            usable = path if _NOTE_PATH.fullmatch(path) else (_readable_prefix(path) if widen else "")
            if not usable:
                warnings.append(f"{key}: 경로를 읽을 수 없는 항목을 뺐습니다({original}: {item.get('reason')})")
                continue
            if usable != path:
                warnings.append(f"{key}: 읽을 수 없는 경로 {original}를 {usable}로 넓혔습니다.")
            kept.append({**item, "path": usable})
        if key in holder or kept:
            holder[key] = kept


def _readable_prefix(path: str) -> str:
    """경로 앞에서 온전한 마디(. 이나 [ 앞)까지만 남긴다."""
    match = _NOTE_PATH.match(path)
    prefix = match.group() if match else ""
    if prefix and path[len(prefix):][:1] not in ".[":
        prefix = re.sub(r"(?:\.[A-Za-z0-9]*|\[[^\]]*)$", "", prefix)
    return prefix


def deduplicate(items: list[dict]) -> list[dict]:
    seen, result = set(), []
    for item in items:
        marker = json.dumps(item, ensure_ascii=False, sort_keys=True)
        if marker not in seen:
            seen.add(marker)
            result.append(item)
    return result
