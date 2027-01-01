"""PDF 쪽에서 표를 찾아 셀을 읽고, 공급표인지와 열 머리글의 역할(필드)을 판단한다(page_tables).

표 인식기는 병합 칸을 None, 실제 빈칸을 ''로 준다. 쪽을 고르고 프롬프트 글로 잇는 일은 pages가 한다.
"""

import logging
import re
from collections.abc import Iterable
from dataclasses import dataclass, field, replace
from itertools import takewhile

import pymupdf

from ai_worker import page_text, target_groups


log = logging.getLogger(__name__)

_WHITESPACE = re.compile(r"\s+")
# 표 칸 글자는 콤마가 줄바꿈 뒤로 밀려 "41854000\n, ,"처럼 나와 숫자·콤마·공백만으로 된 칸을 금액으로 본다.
_AMOUNT_CELL = re.compile(r"[\d,\s]+")
_DIGIT = re.compile(r"\d")
_DIGITS = re.compile(r"\d+")
_HANGUL = re.compile(r"[가-힣]")
_RENT_HEADER = re.compile(r"임대조건|월임대료")
_SUPPLY_TABLE_HEADER = re.compile(r"공급형|공급유형|주택형|모집\s*(?:호수|세대수|인원|가구)|임대보증금|월\s*임대료")
# 머리글 없이 시작하는 소득·자산 기준표의 첫 칸('4인 | 8,802,202')
_CRITERIA_ROW = re.compile(r"\d+(?:인|순위)")
_HOUSING_TYPE_HEAD = re.compile(r"공급형|주택형|공급유형")
_LONE_AREA = re.compile(r"(?<![\d.])\d{2,3}\.\d{2,4}(?![\d.])")  # 날짜(2026.11.10)는 면적이 아니다
_MONTH_DAY = re.compile(r"(?<![\d.])(?:0[1-9]|1[0-2])\.(?:0[1-9]|[12]\d|3[01])(?![\d.])")
# 상한 임대조건 표 위 제목 줄: [주거급여 수급자인 경우] 상한 임대조건, [주거급여 수급자가 아닌 경우] 임대조건 예시. 문장 속에서 그 제목을
# 가리키는 곳('[…] 상한 임대조건 참조')은 제목이 아니라, 줄 전체가 제목일 때만 본다.
_RENT_LIMIT_TITLE = re.compile(r"\[주거급여수급자(?:인|가아닌)경우\](?:상한임대조건|임대조건예시)")
# 새 제목으로 시작하는 줄(■ 임대조건, 【31A】 구간별 임대조건, 15. 갱신 임대조건, 가. 임대조건, <나래단지>). [단위 : 원]은 제목이 아니다.
_TITLE_MARK = re.compile(r"[■□◆◇▣▶▷●○◎]|\d{1,2}[.)](?!\d)|\(\d{1,2}\)|[가-하][.)]")
_NEW_TITLE = re.compile(rf"{_TITLE_MARK.pattern}|[【<]|\[(?!단위)")
# 제목 아래 설명 문장(○ …은 다음과 같습니다.)은 제목과 같은 기호로 시작해도 제목이 아니다.
_SENTENCE = re.compile(r"다\.?$")
_WORD = re.compile(r"[^\W\d_]")
_UNIT_NOTE = re.compile(r"[\[(]\s*단위[^\])]*[\])]")
_AREA_CELL = re.compile(r"\d{2,3}\.\d{2,4}")
_MONEY_CELL = re.compile(r"\d{1,3}(?:,\d{3})+")
_AREA_NUMBER = re.compile(r"\d+(?:\.\d+)?")
_HOUSE_TYPE_HEADER = re.compile(r"주택형|주택타입|신청형|주택유형|공급형")
# 단지명 열 머리글 낱말(블록·단지·지구·모집 단지). 후보가 아니다.
_COMPLEX_HEADER = re.compile(r"(?:모집)?(?:블록|단지|지구)")
# 단지명이 아닌 첫 열 머리글
_NOT_COMPLEX_HEADER = re.compile(r"유형|주택형|자격")
# 주택타입 표기: 형 번호에 타입 글자가 붙는다(16A·36B·84A1·59A-1). 타입 글자 없이 형 번호만 적은 칸(44)도 있다.
_HOUSE_TYPE_CODE = re.compile(r"\d{2,3}(?:[A-Za-z][A-Za-z0-9-]{0,3})?")
# 단지명 열 역할을 읽지 못한 표에서 첫 열을 단지명으로 볼 수 있는 머리글(단지명·주택명·모집 단지·블록·지구)
_FIRST_COLUMN_COMPLEX_HEADER = re.compile(r"단지|블록|지구|주택명")
_TABLE_HEADER = re.compile(r"단지명|공급형|주택형|공급대상|공급계층|청약구분|전용|임대조건|임대보증금|월임대료")
# 머리글 줄 뒤에 데이터 줄 글자(26·31)가 이어 붙을 수 있어 앞에서부터 보고, 뒤에 한글 낱말이 붙은 "공급형별 임대보증금" 같은 열은 뺀다.
# 다만 합계 줄 표기(총계·합계·계)가 머리글에 이어 붙은 "공급형별총계"는 주택형 열이다(대구연호 통합공공임대).
_HOUSING_TYPE_FALLBACK = re.compile(r"공급형별?(?:\([^)]*\))?(?:(?:총계|합계|소계|계)(?![가-힣])|(?![가-힣]))")
_MONEY_FIELDS = ("rentalDeposit", "monthlyRent", "convertedDeposit")
_AREA_FIELDS = ("exclusiveArea", "commonArea", "supplyArea")
# 모집 열이 없는 표의 '공급 호수' 열(학익 SK VIEW 재개발임대: 주택유형 | 주택형 | 공급 호수 | 호별 주택면적). 상위 머리글로
# 아래 줄마다 다시 이어 붙고(공급호수공급호수) 데이터 줄 숫자가 뒤에 붙어 읽힌다. 우선·일반 하위 열이나 당첨자·예비자 하위 열이
# 붙은 머리글은 아니다.
# '금회 공급' 열은 호수 단위를 칸에 적는다(3호).
# '공급가능 호수 (55호)'(파주 행복주택)도 이번에 공급하는 호수다.
_SUPPLY_COUNT_HEADER = re.compile(r"(?:금회)?공급(?:호수|세대수)(?:공급(?:호수|세대수)|[\d,])*|금회공급(?:[\d,]+(?:호|세대)?)*"
                                  r"|공급가능(?:호수|세대수)(?:\([\d,]+(?:호|세대)?\))?[\d,]*")
# 이번에 뽑는 수가 아니라 이미 기다리고 있는 예비자 수 열(공고일 기준 예비자수: 안성공도 참아름)
_WAITING_HEADER = re.compile(r"(?:잔여|기존|현재|대기|공고일기준).*예비")
_MONEY_UNIT = re.compile(r"만원|천원|원")
# 주택형 칸 하나에 세부 타입을 묶고(26B/C) 면적 칸마다 그 순서대로 값을 적은 칸(26.70/ 26.71)의 구분
_SLASH = re.compile(r"\s*/\s*")
# 매입임대 공고는 주택형 대신 집마다 호수(202·1103)를 한 줄씩 적는다. 끝 두 자리가 그 층의 몇 번째 집이다. 그 집에 신청할 수 있는
# 대상을 괄호로 붙이기도 한다(303 (청년)). 머리글이 같은 '호수'여도 세대 수를 적은 열은 이 모양이 아니다.
_UNIT_NUMBER_HEADER = re.compile(r"호(?:수|실)?")
_UNIT_NUMBER = re.compile(r"(?P<number>[1-9]\d?(?:0[1-9]|[1-4]\d))\s*호?\s*(?:\(\s*(?P<target>[가-힣·\s]+?)\s*\))?")
# 하위 열이 공급대상일 수 있는 모집수 머리글과, 대상이 아니라 수의 종류를 적은 하위 머리글
_TARGET_COUNT_HEADER = re.compile(r"(?:금회)?(?:(?P<reserve>예비(?:입주)?자)|입주자)?(?:공급|모집)(?:호수|세대수)")
_COUNT_SUM = re.compile(r"(?:총|합)?계(?:\([A-Z+]+\))?|소계|전체")
_COUNT_KIND = re.compile(r"호수|세대수|인원|입주자|당첨자|예비자|^예비$|공가|건설|^기존|^대기|^잔여|^(?:총|금회|신규|추가)?(?:공급|모집)$")
# 대상을 묶은 상위 구분과, 대상보다 먼저 나눈 입주자·예비자 구분
_APPLICANTS_BELOW = re.compile(r"(?:금회|특별|우선)공급")
_ENTRANTS_OR_RESERVES = re.compile(r"(?:(?P<reserve>예비(?:입주)?자)|입주자)(?:수|모집)?")
# 우선공급 아래에 적는 신청자. 분류(target_groups)에 없는 신청자(철거민·국가유공자)도 있다.
_PRIORITY_APPLICANT = re.compile(r"철거민|유공자|제대군인|북한이탈|다자녀|장애인|비주택|수급자|청년|대학생|신혼|한부모|고령자|주거약자|생애최초|노부모|신생아")
_NOT_APPLICANT = re.compile(r"순위|면적|㎡|보증금|임대료|금액|소득|자산")
_HOUSEHOLD_COUNTS = ("supplyHouseholdCount", "totalSupplyHouseholdCount", "reserveCount")
# 모집수를 읽는 원문 칸. 공급호수를 우선·일반 공급으로 나눈 표는 두 칸의 합이 모집수다.
COUNT_COLUMNS = ("totalSupplyHouseholdCount", "supplyHouseholdCount", "reserveCount", "priorityCount", "generalCount")
_COUNT_CELL = re.compile(r"(?P<count>\d[\d,]*)\s*(?:\([가-힣\s]+\))?")
_JOINED_AMOUNT_HEADER = re.compile(r"(?P<group>.*\S) 임대보증금 월\s?임대료(?P<rest>.*)")
_APPLICANT_TYPE_HEADER = re.compile(r"유형|공급구분")
# 신청자를 적는 열의 머리글. 값이 모르는 신청자 이름(예술인)이어도 그 표에 신청자 열이 있다는 것은 안다.
_APPLICANT_HEADER = re.compile(r"(?:공급|신청|청약|모집|입주)?(?:대상자?|자격|계층|구분|유형|자)")
# 쪽 번호와 기관 이름만 적은 쪽 꼬리말(20 | 서울주택도시개발공사)
_PAGE_FOOTER = re.compile(r"\d+\s*\|\s*[^\d|]+")
# 호수 왼쪽의 건물 열 머리글. 앞에 적은 것부터 찾는다. '구분' 열은 신청 대상이나 층을 적기도 해 칸이 모두 주소일 때만 건물 열이다.
_BUILDING_HEADERS = ("공급대상(호점)", "건물명", "주택명", "구분", "주소", "위치")
_ADDRESS = re.compile(r"[가-힣](?:로|길|동)\s*\d")
# 전환가능 보증금 한도액 칸은 증액(+)·감액(-) 한도를 한 칸에 함께 적거나("(+) 5,000,000 (-) 26,000,000") 위아래 줄로 나누고,
# 부호를 왼쪽 칸에 따로 적기도 한다("(+)" | "27,000,000", 괄호 없이 "+" | "27,000,000"). 부호 표시는 "( ) , (- )"처럼 쪼개져 나오기도 한다.
_SIGN_MARK = re.compile(r"\(\s*[+-]?\s*\)")
# 공고문마다 빼기표 글자가 다르다(- – − －). 감액을 세모로 적기도 한다.
MINUS = "-–−－△▲▽▼"
_PLAIN_SIGNS = str.maketrans({**dict.fromkeys(MINUS, "-"), "＋": "+"})
# 금액이나 부호 칸에 글자로 적은 감액('감액 19,000,000', '19,000,000(감액)'). '감액 불가' 같은 설명은 부호가 아니다.
_DECREASE_WORD = re.compile(r"감액(?=\D*\d)|(?<=\()감액(?=\))|^감액$")
_DECREASE_AMOUNT = re.compile(r"\s*-\D*\d")
_INCREASE_LIMIT = re.compile(r"\(\s*\+\s*\)\s*(\d[\d,]*)")
# 전환 조건 줄의 칸: 부호와 금액뿐이다.
_CONVERSION_CELL = re.compile(rf"[{MINUS}\s\d,()+]+")
# 쉼표가 줄바꿈 뒤로 밀린 금액("9000000\n, ,")도 금액 칸이다.
_AMOUNT = re.compile(r"\d{1,3}(?:,\d{3})+|\d{4,}")
# 오른쪽 하위 열까지 덮는 병합 머리글. 하위 열 이름만으로는 뜻이 모호하다(최소·최대 보증금, 계약면적·주거 아래 전용).
# '공급호수'만 적힌 칸은 우선·일반 하위 열 위에 병합된 상위 머리글이다(구리갈매 A-1BL).
_PARENT_HEADER = re.compile(r"최소|최대|전환|증액|계약면적|^주거$|^공급(?:호수|세대수)$")
_TABLE_HEADER_CELL = re.compile(
    r"단지명|공급형|주택형|주택구분|공급대상|공급계층|청약구분|모집(?:호수|세대수|인원|가구)|"
    r"일반공급|우선공급|예비자|당첨자|전용|공용|계약면적|건설(?:호수|세대수)|총세대수|"
    r"주차(?:장|대수|호수)|층수|난방|거주기간|합계|임대조건|임대보증금|월임대료"
)


@dataclass(frozen=True)
class TableSubtype:
    """주택형(신청형) 행이 가리키는 단지 주택타입 묶음 하나. 전용면적(소수 둘째 자리)마다 하나이고,
    이름은 그 면적의 주택타입을 표 순서대로 '·'로 잇는다(59A·59A1·59C)."""

    name: str
    exclusive_area: float
    # 묶음의 면적 행들이 같은 값을 적었을 때만 둔다.
    common_area: float | None
    supply_area: float | None


@dataclass(frozen=True)
class TableRow:
    """공급표의 행 하나. 행 ID는 원본 쪽·표·행에서 정한다."""

    id: str
    text: str
    # 머리글에서 바로 확인한 필드별 원문 셀
    values: dict[str, str]
    # 금액 열이 신청자 묶음(가군·나군) 머리글로 나뉜 표에서 묶음 이름별 금액 칸. 대상 이름이 묶음 이름이면 이 칸과 대조한다.
    # 대상 열 없이 모집호수를 대상별 열로 나눈 표에서는 대상 이름별 모집수 칸도 있다.
    target_values: dict[str, dict[str, str]] = field(default_factory=dict)
    # 주택타입 열이 있는 표에서 이 행이 주택형(신청형) 칸이 시작하는 행이면 그 신청형의 세부 타입
    subtypes: tuple[TableSubtype, ...] = ()


@dataclass(frozen=True)
class ApplicantGroup:
    """금액 열이나 모집호수 열을 나눈 신청자 묶음 머리글(가군·나군, 소득 구간, 일반·무장애 고령자) 하나와 그 아래 열."""

    label: str
    columns: dict[str, int]
    # 머리글에 적은 금액 단위(rentalDeposit → 천원). 이어진 표에는 머리글이 없어 함께 물려준다.
    units: dict[str, str]

    def values(self, row: list[str | None]) -> dict[str, str]:
        values = {name: row[column] for name, column in self.columns.items() if column < len(row) and row[column]}
        # 수량 칸에 대상을 덧붙이기도 한다(5 (고령)). 수만 쓴다.
        for name in _HOUSEHOLD_COUNTS:
            if name in values and (count := _COUNT_CELL.fullmatch(values[name].strip())):
                values[name] = count["count"]
        return {**values, **{f"{name}Unit": unit for name, unit in self.units.items() if name in values}}


@dataclass(frozen=True)
class SupplyTable:
    page: int
    number: int
    cells: list[list[str | None]]
    # 머리글이 없는 이어짐 표는 앞 공급표의 열 역할을 물려받는다.
    columns: dict[str, int]
    ambiguous: bool
    rows: list[TableRow]
    # 머리글 줄 다음 첫 데이터 행이 신청형 칸 없이 주택타입으로 시작한다. 열 구성이 같은 앞 표의 마지막 신청형이 이어진 것이다.
    continues_subtypes: bool = False
    # 머리글에서 열 역할을 찾았다. 아니면 columns는 앞 공급표에서 물려받은 것이다.
    header_found: bool = True
    # 표 바로 위에 적은 금액 단위((단위: 천원)). 머리글에 단위가 없는 금액 열의 단위다.
    money_unit: str | None = None
    # 같은 쪽에서 표 바로 위에 적힌 글(줄마다 한 줄). 단지명 열이 없는 표는 단지·블록 이름을 여기 제목에 적는다(■ 광주선운2 A-1블록).
    title: str = ""
    # 금액 열을 나눈 신청자 묶음. 머리글이 없는 이어짐 표는 앞 표의 것을 물려받는다.
    applicant_groups: tuple[ApplicantGroup, ...] = ()
    # 예비자 열의 머리글이 이번에 모집하는 수라고 적었다(금회 모집 예비자 수). 이어짐 표는 앞 표의 것을 물려받는다.
    recruits_reserve: bool = False

    @classmethod
    def of(cls, page: int, number: int, cells: list[list[str | None]], inherited_columns: dict[str, int] | None,
           ambiguous: bool, inherited_groups: tuple[ApplicantGroup, ...] = (), inherited_recruits_reserve: bool = False) -> "SupplyTable":
        """셀에서 열 역할과 행 값을 읽어 공급표를 만든다. 머리글에서 열 역할을 찾지 못하면 inherited_columns를 쓴다.
        inherited_groups와 inherited_recruits_reserve는 칸 수가 같은 앞 표의 신청자 묶음과 예비자 열 뜻이다."""
        own_columns = _table_field_columns(cells)
        inherited_groups = () if own_columns else inherited_groups
        columns = own_columns or inherited_columns or {}
        subtypes = _house_type_subtypes(cells, columns) or {
            index: found for index, row in enumerate(cells) if (found := _slash_subtypes(row, columns))}
        rows = [TableRow(source_row_id(page, number, index), "\t".join(cell or "" for cell in row),
                         _table_row_field_values(cells, index - 1, columns),
                         _row_target_group_values(cells, index - 1, inherited_groups, columns),
                         subtypes.get(index - 1, ()))
                for index, row in enumerate(cells, 1)]
        groups = inherited_groups or _applicant_groups(cells[:6], max(map(len, cells), default=0), columns)
        return cls(page, number, cells, columns, ambiguous, rows, _starts_with_house_types(cells, columns), bool(own_columns),
                   applicant_groups=groups,
                   recruits_reserve=_recruits_reserve(cells, columns) if own_columns else inherited_recruits_reserve)

    def with_money_unit(self, unit: str | None) -> "SupplyTable":
        """표 위에 적은 금액 단위를 머리글에 단위가 없는 금액 칸의 단위로 둔다(울산다운2 임대조건 (단위: 천원))."""
        if unit is None:
            return self
        for row in self.rows:
            for name in _MONEY_FIELDS:
                if name in row.values:
                    row.values.setdefault(f"{name}Unit", unit)
        return replace(self, money_unit=unit)

    def column_span(self, index: int, column: int) -> tuple[int, int]:
        """그 행의 칸과 세로 병합(None)으로 이어진 행 범위(처음, 끝). 표에 붙어 읽힌 쪽 꼬리말 줄의 None은 병합이 아니다."""
        def merged(at: int) -> bool:
            row = self.cells[at]
            return column < len(row) and row[column] is None and not _is_page_footer(row)
        start = index
        while start > 0 and merged(start):
            start -= 1
        end = index
        while end + 1 < len(self.cells) and merged(end + 1):
            end += 1
        return start, end

    def is_conversion_line(self, index: int) -> bool:
        """위 대상의 전환 조건만 이어 적은 줄인지((-)16,000 | 3,760 | 146,440). 읽은 값도 글자도 없어 다른 대상의 줄이 아니다."""
        row, written = self.rows[index], [cell for cell in self.cells[index] if (cell or "").strip()]
        return not row.values and not row.target_values and bool(written) and all(_CONVERSION_CELL.fullmatch(cell) for cell in written)

    def last_housing_type_row_id(self) -> str | None:
        """신청형(주택형) 칸이 시작하는 마지막 행. 다음 표로 이어질 수 있는 신청형이다."""
        column = self.columns.get("housingType")
        if column is None:
            return None
        return next((row.id for row, cells in zip(reversed(self.rows), reversed(self.cells))
                     if (_cell(cells, column) or "").strip()), None)


@dataclass(frozen=True)
class DetectedTable:
    cells: list[list[str | None]]
    bbox: tuple[float, float, float, float]
    supply: bool = False
    ambiguous: bool = False
    # 표 상자 안의 글자가 모두 칸에 들어 있는지. 표 인식기가 칸을 놓치면(병합으로 본 자리, 잡지 못한 열) 그 글자는 cells에 없다.
    complete: bool = True
    # 이번에 모집하지 않는 주택형까지 적은 단지 현황표. 공급표로 쓰지 않고 주택형의 면적만 읽는다(TypeArea).
    overview: bool = False
    # 주거급여 수급 여부로 나눈 상한 임대조건 표. 본문 단계에만 보낸다.
    rent_limit: bool = False


@dataclass(frozen=True)
class TypeArea:
    """단지 현황표가 적은 주택형 하나의 전용면적과 그 줄."""

    housing_type: str
    area: float
    page: int
    text: str
    # 현황표가 단지마다 나눠 적었으면 그 단지
    complex_name: str | None = None


def _recruit_column(headers: list[str]) -> dict[str, int]:
    """'모집자수' 열. 남아 있는 예비자 수 옆에 있으면 새로 뽑는 예비자 수다(건설호수 | 잔여예비자 | 모집자수)."""
    indexes = _matching_columns(headers, lambda header: bool(re.search(r"모집자수", header) and not re.search(r"예비|당첨|우선|일반", header)))
    if len(indexes) != 1:
        return {}
    return {"reserveCount" if _shows_waiting(headers) else "totalSupplyHouseholdCount": indexes[0]}


def _recruits_reserve(cells: list[list[str | None]], columns: dict[str, int]) -> bool:
    if "reserveCount" not in columns:
        return False
    return "모집" in table_column_headers(cells[:6], max(map(len, cells)))[columns["reserveCount"]]


def _shows_waiting(headers: list[str]) -> bool:
    return any(_WAITING_HEADER.search(header) for header in headers)


def _table_field_columns(rows: list[list[str | None]], row_index: int | None = None) -> dict[str, int]:
    """표 머리글 행을 열 위치로 바꾼다. 여러 열이 같은 뜻이면 그 필드는 일부러 매핑하지 않는다."""
    if not rows:
        return {}
    column_count = max((len(row) for row in rows), default=0)
    header_rows = rows[:min(row_index if row_index is not None else 6, 6)]
    fields = {
        # 리츠·통합공공임대 공급표는 단지명 대신 첫 열을 '블록'(동탄2 A40BL)이나 '단지'·'지구'로 둔다.
        # 영구임대 임대조건표는 '모집 단지'로 둔다(전주 평화). 이 열을 읽지 못하면 공급행의 단지명을 원문에서 확인하지 못한다.
        "complexName": lambda header: bool(re.search(r"단지명|^(?:모집\s*)?(?:블록|단지|지구)(?!.*(?:면적|형|호수|규모))", header)),
        "housingType": lambda header: bool(re.search(r"청약구분|주택형|공급유형", header)),
        # 공고의 주택형(신청형, 059.9000A)을 나눈 단지 주택타입(59A·59A1) 열
        "houseType": lambda header: bool(re.search(r"주택타입", header)),
        # 영구임대 임대조건표는 대상 열을 '적용구분'(「가」군·「나」군)으로 둔다.
        # '공급대상(호점)' 열의 값(4호점)은 신청자가 아니라 건물이다(충신동 연극인 두레주택). 아래 호수별 표가 단지명으로 읽는다.
        "target": lambda header: bool(re.search(r"공급대상(?!\(호점\))|공급계층|청약대상|적용\s*구분", header)),
        # 공급대상 칸의 '예비신혼부부'는 예비자 수가 아니다(울산다운2 A-9블록: 데이터 행도 머리글 후보로 읽힌다).
        # '(예비) 신혼부부'처럼 괄호로 적은 열도 같다(SH 신정도시마을: 금회 공급호수 > 일반공급 | (예비) 신혼부부·한부모가족 우선공급).
        "reserveCount": lambda header: bool(re.search(r"예비(?!\)?(?:신혼|부부))(?:입주자)?", header))
            # 일정표의 '예비입주자 당첨발표'는 날짜 열이다.
            and not re.search(r"잔여|기존|현재|대기|공고일기준|발표", header),
        # 모집호수를 입주자·예비자로 나눈 표의 입주자 열도 당첨자 수다(예비입주자는 아니다). 모집수는 이 당첨자 수다(source_check).
        # 예비당첨자 열은 예비자 수다(경주·영천 국민임대: 당첨자·예비당첨자 열이 나란히 있다).
        "supplyHouseholdCount": lambda header: bool(re.search(r"(?<!예비)당첨(?:자|인원|호수)|(?<!예비)입주자(?![가-힣])", header)
            # 일정표의 '당첨자 발표'는 날짜 열이다.
            and not re.search(r"발표", header)),
        # 공급호수를 우선·일반 공급으로 나눈 표(행복주택)의 두 하위 열. 모집수는 둘의 합이다(source_check.recruitment_count).
        # 임대조건을 우선·일반 신청자 묶음으로 나눈 금액 열이나 '예비자 > 일반공급'처럼 다른 수량 아래의 구분은 아니다.
        # '공급호수' 아래 하위 머리글을 '우선'·'일반'으로만 적은 표(구리갈매 A-1BL)도 같다.
        "priorityCount": lambda header: bool(re.search(r"우선\s*공급|공급\s*(?:호수|세대수?)\s*우선", header)
            and not re.search(r"보증금|임대료|면적|금액|소득|자산|예비|당첨|입주자|순위", header)),
        "generalCount": lambda header: bool(re.search(r"일반\s*공급|공급\s*(?:호수|세대수?)\s*일반", header)
            and not re.search(r"보증금|임대료|면적|금액|소득|자산|예비|당첨|입주자|순위", header)),
        "totalSupplyHouseholdCount": lambda header: bool(
            re.search(r"모집\s*(?:호수|인원|세대수)", header)
            # 모집호수 아래로 나뉜 입주자 하위 열("모집호수입주자")만 뺀다. 한 칸짜리 "입주자 모집호수"는 모집호수 열이다.
            and not re.search(r"예비|당첨|우선|일반|모집\s*(?:호수|인원|세대수).*입주자", header)
        ),
        # 계약면적·주거 아래의 "전용" 하위 머리글도 주거전용이다(사천벌리1: 세대별 계약면적 > 전용·주거 공용). 공용 열은 아니다.
        "exclusiveArea": lambda header: bool(
            re.search(r"주거전용|전용면적", header)
            or (re.search(r"(?:계약면적|주거).*전용", header) and not re.search(r"공용", header))
        ),
        "commonArea": lambda header: bool(re.search(r"주거공용", header)),
        # "공급면적 > 주거전용·주거공용"처럼 공급면적이 상위 병합 머리글이면 하위 열은 전용·공용이지 공급면적 합이 아니다.
        "supplyArea": lambda header: bool(re.search(r"공급면적", header) and not re.search(r"전용|공용", header)),
        "constructedHouseholdCount": lambda header: bool(re.search(r"건설(?:/매입)?(?:호수|세대수)|주택형별세대수", header)),
        "totalHouseholdCount": lambda header: bool(re.search(r"총세대수|전체세대수", header)),
        # 단지 소재지 열. 접수처·견본주택 위치는 단지 주소가 아니다.
        "address": lambda header: bool(re.search(r"소재지|건설위치|단지주소|단지위치|사업위치|공급위치|^위치$", header)
            and not re.search(r"접수|문의|견본|홍보|모델", header)),
        "parkingCount": lambda header: bool(re.search(r"주차대수|주차호수", header)),
        # 장기전세 공급표는 보증금을 '전세금액 > 계·계약금·잔금'으로 적는다(SH 제52차 장기전세). 상위 머리글과 같은 열인 '계'가 전체 금액이다.
        "rentalDeposit": lambda header: bool(
            re.search(r"임대보증금|^전세금", header) and not re.search(r"전환|증액|최소|최대|지원|한도", header)
        ),
        "monthlyRent": lambda header: bool(
            re.search(r"월임대료", header) and not re.search(r"전환|증액|최소|최대", header)
        ),
        "convertedDeposit": lambda header: bool(
            not re.search(r"월임대료", header)
            and (re.search(r"(?:전환|증액|최대).*보증금|보증금.*(?:전환|증액|최대)", header)
                 # 증액·감액 조건을 나눈 표는 "증액 > 한도액"처럼 보증금 없이 한도만 적는다. 감액 한도는 전환보증금이 아니다.
                 or (re.search(r"(?:전환|증액).*한도", header) and not re.search(r"감액", header)))
        ),
    }
    columns: dict[str, int] = {}
    normalized_headers = table_column_headers(header_rows, column_count)
    for name, matches in fields.items():
        indexes = _matching_columns(normalized_headers, matches)
        # 주택형 열을 "공급형별(㎡)"로만 적은 표가 있다. "공급형"은 다른 머리글에도 섞여 다른 주택형 열이 없을 때만 본다.
        if name == "housingType" and not indexes:
            indexes = _matching_columns(normalized_headers, lambda header: bool(_HOUSING_TYPE_FALLBACK.match(header)))
            indexes = indexes or _application_type_columns(rows, normalized_headers)
        if name == "exclusiveArea" and len(indexes) == 2:
            type_number = _type_number_column(rows, normalized_headers, indexes)
            if type_number is not None:
                columns.setdefault("housingType", type_number)
                indexes = [column for column in indexes if column != type_number]
        if name == "convertedDeposit" and len(indexes) > 1:
            indexes = _conversion_limit_columns(rows, normalized_headers, indexes)
        # 후보가 하나면 전세형 조건만 적은 표라도 그 열이 임대조건이라 거르지 않는다.
        if name in ("rentalDeposit", "monthlyRent") and len(indexes) > 1:
            indexes = _standard_rent_columns(normalized_headers, indexes)
        if len(indexes) == 1:
            columns[name] = indexes[0]
    # 면적 열 하나에 형 번호만 적은 표(SH 영구임대: 전용 면적 25·33)는 그 형 번호가 주택형이다.
    # 지난 공고의 당락점수를 참고로 적은 표는 이번 공급표가 아니다.
    if "housingType" not in columns and "exclusiveArea" in columns and not any("당락" in header for header in normalized_headers) \
            and _holds_type_numbers(rows, columns["exclusiveArea"], "전용"):
        columns["housingType"] = columns["exclusiveArea"]
    if "housingType" not in columns:
        columns.update(_unit_columns(rows, columns))
    if "target" not in columns:
        columns.update(_applicant_type_column(rows, normalized_headers, columns))
    # 모집호수를 대상별 열로 나눈 표에서 대상 하나의 열은 그 행 전체의 모집수가 아니다(ApplicantGroup이 대상별로 읽는다).
    applicants, applicant_columns = _count_split(header_rows, columns)
    for name in COUNT_COLUMNS:
        if columns.get(name) in applicant_columns:
            del columns[name]
    # 모집수를 읽을 다른 수량 열이 없을 때만 '공급 호수' 열이 이번 공고 모집수다. 건설호수·대기 중인 예비자수는 모집수가 아니다.
    if not columns.keys() & set(COUNT_COLUMNS):
        indexes = _matching_columns(normalized_headers, lambda header: bool(_SUPPLY_COUNT_HEADER.fullmatch(header)))
        if len(indexes) == 1:
            columns["totalSupplyHouseholdCount"] = indexes[0]
        else:
            columns.update(_recruit_column(normalized_headers))
    # 하위 열 없는 모집호수 옆에 예비자 열이 따로 있으면 모집호수는 입주자(당첨자) 수다. 당첨자 열로 두어 원문 대조·채움이
    # 모집수로 쓰게 한다. 모집호수 계·합계 열은 당첨자·예비자의 합이라 모집수가 아니다(source_check.recruitment_count).
    # 머리글 줄 뒤에 데이터 줄 글자가 이어 붙을 수 있어(모집호수계13) 끝이 아니라 포함으로 본다.
    total = columns.get("totalSupplyHouseholdCount")
    # 대기 중인 예비자 수 옆에 하나뿐인 모집호수는 새로 뽑는 예비자 수다(건설호수 | 대기 중인 예비자수 | 모집호수: 양산사송 행복주택).
    # '공급호수'는 이번에 공급하는 집 수라 옮기지 않는다.
    if total is not None and "모집" in normalized_headers[total] and not applicants and not {"reserveCount", "supplyHouseholdCount", "priorityCount", "generalCount"} & columns.keys() \
            and _shows_waiting(normalized_headers):
        columns["reserveCount"] = columns.pop("totalSupplyHouseholdCount")
        total = None
    if total is not None and ("reserveCount" in columns or any("reserveCount" in group.columns for group in applicants)) \
            and "supplyHouseholdCount" not in columns \
            and "계" not in normalized_headers[total]:
        columns["supplyHouseholdCount"] = columns.pop("totalSupplyHouseholdCount")
    # '공급형 | 주택형' 표(울산다운2 A-9블록: 55 | 55A·55B·55C, 55 (주거약자용) | 55AS)의 공급형 칸은 주택형을 묶는 표기다.
    # 주택형은 그대로 두고, 공급형 칸의 괄호 구분(주거약자용)만 그 행 공급대상의 구분으로 쓴다(supply_grouping).
    supply_types = [index for index, header in enumerate(normalized_headers)
                    if re.search(r"공급형", header) and not re.search(r"주택형", header)]
    if "housingType" in columns and len(supply_types) == 1 and supply_types[0] not in columns.values():
        columns["supplyType"] = supply_types[0]
    # 우선·일반 공급 열은 둘이 함께 있을 때만 모집수의 두 부분이다.
    if ("priorityCount" in columns) != ("generalCount" in columns):
        columns.pop("priorityCount", None)
        columns.pop("generalCount", None)
    # 단지명(소재지)처럼 한 열이 단지명이면서 위치이면 주소로 쓰지 않는다.
    if columns.get("address") is not None and columns.get("address") == columns.get("complexName"):
        del columns["address"]
    detail = _target_detail_column(header_rows, columns)
    if detail is not None:
        columns["targetDetail"] = detail
    house_type = _house_type_code_column(rows, columns)
    if house_type is not None:
        columns["houseType"] = house_type
    return columns


def _application_type_columns(rows: list[list[str | None]], headers: list[str]) -> list[int]:
    """주택형을 '신청 유형(㎡)' 열에 형 번호로 적은 표(SH 재개발임대·국민임대: 29·39)의 그 열. '신청 유형'은 신청자 구분에도 쓰는
    말이라 머리글 아래 값이 모두 형 번호일 때만 본다."""
    return [column for column in _matching_columns(headers, lambda header: header.startswith("신청유형"))
            if _holds_type_numbers(rows, column, "신청유형")]


def _applicant_type_column(rows: list[list[str | None]], headers: list[str], columns: dict[str, int]) -> dict[str, int]:
    """공급대상 열을 '유형'이나 '공급 구분'으로만 적은 표(SH 장기전세·국민임대: 일반·주거약자)의 그 열. 평면이나 공급방식에도 쓰는
    머리글이라 그 아래 값이 모두 신청자 이름이고, 신청자를 적은 다른 열(신청자격: 청년)이 없을 때만 본다.
    우선공급 | 일반공급은 한 대상의 모집수를 나눈 구분이다."""
    found = [column for column in _matching_columns(headers, lambda header: bool(_APPLICANT_TYPE_HEADER.match(header)))
             if _holds_applicants([cell for row in rows if (cell := _cell(row, column)) and cell.strip()])]
    return {"target": found[0]} if len(found) == 1 and unread_applicant_columns(rows, columns) == found else {}


def unread_applicant_columns(rows: list[list[str | None]], columns: dict[str, int]) -> list[int]:
    """역할을 읽지 못한 열 가운데 신청자를 적은 것으로 보이는 열. 칸에 신청자 이름이 적혀 있거나, 머리글이 신청자 구분이고 그 아래가
    연번 같은 숫자뿐이 아니다."""
    found = []
    for column in range(max(map(len, rows), default=0)):
        cells = [_compact(cell) for row in rows if (cell := _cell(row, column)) and cell.strip()]
        below = [cell for cell in cells if not _APPLICANT_HEADER.fullmatch(cell)]
        if column not in columns.values() and (any(map(target_groups.groups, cells)) or len(below) < len(cells) and not all(map(str.isdigit, below))):
            found.append(column)
    return found


def _holds_applicants(cells: list[str]) -> bool:
    names = [cell for cell in cells if not _APPLICANT_TYPE_HEADER.fullmatch(_compact(cell))]
    return bool(names) and all(target_groups.groups(name) for name in names)


def _unit_columns(rows: list[list[str | None]], columns: dict[str, int]) -> dict[str, int]:
    """집마다 한 줄인 표의 호수 열과 건물 열. 집 하나가 신청 단위라 호수가 주택형이고, 단지명 열이 없으면 호수 왼쪽의
    주소·구분 열이 단지명이다. unitNumber는 이 표가 호수별 표라는 표시다(호수 칸에 붙은 대상을 나누고 한 줄을 한 집으로 센다)."""
    found = []
    for column in range(max((len(row) for row in rows), default=0)):
        written = [cell.strip() for row in rows if (cell := _cell(row, column)) and cell.strip()]
        if len(written) > 1 and _UNIT_NUMBER_HEADER.fullmatch(_compact(written[0])) \
                and all(_UNIT_NUMBER.fullmatch(cell) for cell in written[1:]):
            found.append(column)
    # 단지명 열이 따로 있는 표의 '호수' 열은 세대 수일 수 있다.
    if len(found) != 1 or "complexName" in columns and any(_compact(_cell(row, found[0]) or "") == "호수" for row in rows):
        return {}
    unit = {"unitNumber": found[0], "housingType": found[0]}
    if "complexName" not in columns:
        written = {column: [cell for row in rows if (cell := _cell(row, column)) and cell.strip()] for column in range(found[0])}
        building = next((column for header in _BUILDING_HEADERS for column, cells in written.items()
                         if cells and _compact(cells[0]) == header
                         and (header != "구분" or all(_ADDRESS.search(cell) for cell in cells[1:]))), None)
        if building is not None:
            unit["complexName"] = building
    return unit


def _holds_type_numbers(rows: list[list[str | None]], column: int, header: str) -> bool:
    """header로 시작하는 머리글 칸을 뺀 그 열의 값이 모두 형 번호(29·59A)인지."""
    written = [cell.strip() for row in rows if (cell := _cell(row, column)) and cell.strip()]
    values = [cell for cell in written if not _compact(cell).startswith(header)]
    return bool(values) and all(_HOUSE_TYPE_CODE.fullmatch(cell) for cell in values)


def _type_number_column(rows: list[list[str | None]], headers: list[str], indexes: list[int]) -> int | None:
    """전용면적 후보 두 열 가운데 형 번호 열. SH 공급표는 주택형 열 없이 '전용 면적(㎡)' 열에 형 번호(49)를, '세대당 계약면적 >
    주거 전용' 열에 실제 면적(49.45)을 적는다. 머리글로는 둘 다 전용면적이라, 면적이 적힌 줄마다 앞 열이 형 번호일 때만 나눈다."""
    named = [column for column in indexes if not re.search(r"계약면적", headers[column])]
    if len(named) != 1:
        return None
    area = next(column for column in indexes if column != named[0])
    cells = [_cell(row, named[0]) for row in rows if _LONE_AREA.fullmatch((_cell(row, area) or "").strip())]
    # 형 번호 칸은 아래 줄까지 병합될 수 있다(일반·주거약자 두 줄이 84 한 칸을 함께 쓴다).
    written = [cell.strip() for cell in cells if cell is not None]
    return named[0] if written and all(_HOUSE_TYPE_CODE.fullmatch(cell) for cell in written) else None


def _house_type_code_column(rows: list[list[str | None]], columns: dict[str, int]) -> int | None:
    """주택타입 열을 '주택 유형'으로 적은 표(부천시 행복주택: 공급형별 16 | 주택유형 16A, 36 | 36A·36B)의 그 열. 이 열을 읽지
    못하면 주택타입 표기(16A)로 낸 주택형 이름이 주택형 열(16)과 달라 원문에서 확인되지 않는다. '주택 유형' 머리글은 임대유형
    (국민임대·행복주택)을 적는 열에도 쓰여, 머리글 아래 값이 모두 주택타입 표기(16A·44·84A1)이고 타입 글자가 붙은 값이 하나라도
    있을 때만 본다. 형 번호만 적은 열(주택형 26A·26B 옆의 26)은 주택타입이 아니고, 한 칸에 여러 표기를 쌓은 열(36A 36B)은
    칸 하나가 주택타입 하나가 아니라서 읽지 않는다."""
    if "housingType" not in columns or "houseType" in columns:
        return None
    found = []
    for column in range(max((len(row) for row in rows), default=0)):
        named = [cell.strip() for cell in ((_cell(row, column) or "") for row in rows) if cell.strip()]
        if column not in columns.values() and named and _compact(named[0]) == "주택유형" \
                and all(_HOUSE_TYPE_CODE.fullmatch(cell) for cell in named[1:]) \
                and any(not cell.isdigit() for cell in named[1:]):
            found.append(column)
    return found[0] if len(found) == 1 else None


# 전환보증금의 증액 한도를 적은 열 머리글. 10년 공공임대는 한도액을 "최대 추가납부 가능 임대보증금액"으로 적는다.
CONVERSION_LIMIT_HEADER = re.compile(r"한도|추가납부가능")


def _conversion_limit_columns(rows: list[list[str | None]], headers: list[str], indexes: list[int]) -> list[int]:
    """전환보증금 후보 열이 여럿이면 한도액 열만 남긴다. "최대전환 시 임대조건 > 보증금"은 전환 뒤 총액이라 한도가 아니다.
    한도액 머리글이 부호 칸((+)·(-))과 금액 칸을 함께 덮으면 금액이 적힌 칸이 한도액 열이다."""
    limits = [column for column in indexes if CONVERSION_LIMIT_HEADER.search(headers[column])]
    if len(limits) > 1:
        limits = [column for column in limits
                  if any(column < len(row) and _AMOUNT.search(row[column] or "") for row in rows)]
    return limits


def _standard_rent_columns(headers: list[str], indexes: list[int]) -> list[int]:
    """보증금·월임대료 후보 열이 여럿일 때 전세형 조건 열을 뺀 열. 일반형과 전세형(월임대료 없이 보증금만 내는 조건)을 나란히 둔
    임대조건표의 기본 임대조건은 일반형이다. 전세형 머리글 '②전세형(월임대료X)'은 월임대료 열 후보로도 읽힌다."""
    return [column for column in indexes if "전세형" not in headers[column]]


_SUPPLY_TYPE_QUALIFIER = re.compile(r"[(\[]\s*([^)\]]*[가-힣][^)\]]*?)\s*[)\]]")


def supply_type_qualifier(supply_type: str | None) -> str | None:
    """'공급형 | 주택형' 표의 공급형 칸 괄호 구분(55 (주거약자용) → 주거약자용). 그 행 공급대상의 구분이라 대상 이름에 붙는다
    (`신혼부부(주거약자용)`). 표 묶기·모델 답 조립·원문 대조가 이 규칙 하나를 쓴다."""
    found = _SUPPLY_TYPE_QUALIFIER.search(supply_type or "")
    return found.group(1) if found else None


def with_supply_type_qualifier(target: str, qualifier: str | None) -> str:
    """공급대상 이름에 공급형 칸의 괄호 구분을 붙인다. 공급대상 칸에 이미 적혀 있으면(`신혼부부(주거약자용)`) 다시 붙이지 않는다."""
    return f"{target}({qualifier})" if qualifier and qualifier not in target else target


def increase_limit(rows: list[list[str | None]], row_index: int, columns: dict[str, int]) -> str | None:
    """row_index 행의 전환보증금 열 칸에서 증액(+) 한도 금액 글자. 전환보증금은 증액 한도다. 부호 없이 금액만 적힌 칸은 그대로 두고,
    감액(-) 한도만 있거나 증액 한도가 '-'인 칸은 ''이다. 병합 칸은 None이다."""
    column = columns["convertedDeposit"]
    cell = _cell(rows[row_index], column)
    if cell is None:
        return None
    cell = _plain_signs(cell)
    sign = _plain_signs((_cell(rows[row_index], column - 1) or "").strip()) if column > 0 else ""
    if sign in ("+", "-") and _is_sign_column(rows, column - 1, columns):
        sign = f"({sign})"
    if sign and _SIGN_MARK.fullmatch(sign):
        cell = f"{sign} {cell}"
    if not _SIGN_MARK.search(cell):
        return "" if _DECREASE_AMOUNT.match(cell) else cell
    match = _INCREASE_LIMIT.search(cell)
    return match.group(1) if match else ""


def _plain_signs(text: str) -> str:
    return _DECREASE_WORD.sub("-", text.translate(_PLAIN_SIGNS))


def _is_sign_column(rows: list[list[str | None]], column: int, columns: dict[str, int]) -> bool:
    """한도액 왼쪽 열이 한도의 부호만 적는 열인지. 괄호 없는 '-'는 값이 없다는 뜻일 수도 있어(월임대료 '-') 다른 역할이 있는 열은 아니다.
    '+'가 있으면 머리글이 무엇이든(구분·부호) 부호 열이다. 다음 쪽으로 이어진 표에는 '+'도 머리글도 없을 수 있어, '+'가 없으면 다른
    머리글이 없는지로 정한다."""
    written = [_plain_signs(_compact(cell)).replace("증액", "+") for row in rows if (cell := _cell(row, column))]
    if column in columns.values():
        return False
    return "+" in written or not any(_HANGUL.search(text) and not CONVERSION_LIMIT_HEADER.search(text) for text in written)


def _house_type_subtypes(cells: list[list[str | None]], columns: dict[str, int]) -> dict[int, tuple[TableSubtype, ...]]:
    """주택타입 열이 있는 표에서 주택형(신청형) 칸이 시작하는 행마다 세부 타입을 읽는다. 신청형 칸이 아래 행에 걸쳐
    병합(None)되면 그 행들의 주택타입도 같은 신청형이고, 주택타입 행의 면적 칸이 병합(None)이면 위 행의 면적을 이어받는다.
    면적 행과 이름 행이 어긋나 이름 없이 면적만 있는 행도 아래 주택타입들의 면적이다.
    주택타입 하나라도 면적을 숫자로 읽지 못하면(머리글 줄, 빈칸) 그 신청형은 세부 타입을 내지 않는다."""
    housing, house, area = columns.get("housingType"), columns.get("houseType"), columns.get("exclusiveArea")
    if housing is None or house is None or area is None:
        return {}
    # 신청형 칸이 시작하는 행 → (주택타입, 면적을 읽은 행) 목록. 면적을 모르는 주택타입이 있으면 None이다.
    blocks: dict[int, list[tuple[str, list[str | None]]] | None] = {}
    start, area_row = None, None
    for index, row in enumerate(cells):
        head = _cell(row, housing)
        if head is not None:  # 병합 칸만 None이다. 값이나 실제 빈칸이 있으면 앞 신청형 칸이 끝난다.
            start, area_row = (index if head.strip() else None), None
            if start is not None:
                blocks[start] = []
        members = blocks.get(start) if start is not None else None
        if members is None:
            continue
        cell = _cell(row, area)
        if cell is not None:
            area_row = row if _AREA_NUMBER.fullmatch(cell.strip()) else None
        name = _cell(row, house)
        if name and name.strip():
            if area_row is None:
                blocks[start] = None
            else:
                members.append((_WHITESPACE.sub(" ", name).strip(), area_row))
    return {start: _area_subtypes(members, columns) for start, members in blocks.items() if members}


def _slash_subtypes(row: list[str | None], columns: dict[str, int]) -> tuple[TableSubtype, ...]:
    """주택타입 열 없이 주택형 칸 하나에 세부 타입을 묶고(수원당수 2단지 26B/C, 26B/26C) 면적 칸마다 그 순서대로
    값을 적은 행(26.70/ 26.71)의 세부 타입. 이름 수와 전용면적 값 수가 같을 때만 읽는다. 공용·공급면적 칸은 값 수가 같을 때만 둔다.
    숫자 없이 적은 뒤 이름(C)은 앞 이름의 형 번호를 붙인다(26C)."""
    housing, area = columns.get("housingType"), columns.get("exclusiveArea")
    if housing is None or area is None or "houseType" in columns:
        return ()
    names = _SLASH.split((_cell(row, housing) or "").strip())
    areas = _slash_values(row, area, len(names))
    base = re.match(r"\d+", names[0])
    if len(names) < 2 or areas is None or base is None or not all(names):
        return ()
    names = [name if name[0].isdigit() else base.group() + name for name in names]
    common = _slash_values(row, columns.get("commonArea"), len(names)) or [None] * len(names)
    supply = _slash_values(row, columns.get("supplyArea"), len(names)) or [None] * len(names)
    return unique_subtypes(TableSubtype(name, *values) for name, *values in zip(names, areas, common, supply))


def _slash_values(row: list[str | None], column: int | None, count: int) -> list[float] | None:
    values = _SLASH.split((_cell(row, column) or "").strip()) if column is not None else []
    if len(values) != count or not all(_AREA_NUMBER.fullmatch(value) for value in values):
        return None
    return [float(value) for value in values]


def type_area_cell(cell: str, field: str) -> str:
    """주택형 면적으로 대조할 칸 글. 세부 타입마다 '26.70/ 26.71'로 적은 면적 칸(_slash_subtypes)의 주택형 면적은 첫 값이다.
    면적 열(전용·공용·공급)만 그렇다. 건설호수 '100/ 42'처럼 다른 열의 슬래시 칸은 그대로 두어 어떤 수로도 확인되지 않는다."""
    if field not in _AREA_FIELDS:
        return cell
    return _SLASH.split(cell.strip())[0]


def _starts_with_house_types(cells: list[list[str | None]], columns: dict[str, int]) -> bool:
    housing, house = columns.get("housingType"), columns.get("houseType")
    if housing is None or house is None:
        return False
    for row in cells:
        head, name = _cell(row, housing), _cell(row, house)
        # 머리글 줄(주택형·주택타입 머리글, 병합된 머리글 아래 줄)은 쪽마다 다시 적힐 수 있어 건너뛴다.
        if (head is None and name is None) or _HOUSE_TYPE_HEADER.search(_compact(head) + _compact(name)):
            continue
        return not (head or "").strip() and bool((name or "").strip())
    return False


def _area_subtypes(members: list[tuple[str, list[str | None]]], columns: dict[str, int]) -> tuple[TableSubtype, ...]:
    area, common, supply = columns["exclusiveArea"], columns.get("commonArea"), columns.get("supplyArea")
    return unique_subtypes(TableSubtype(name, float(row[area]), _area_cell(row, common), _area_cell(row, supply))
                           for name, row in members)


def unique_subtypes(subtypes: Iterable[TableSubtype]) -> tuple[TableSubtype, ...]:
    """세부 타입(단지 주택타입)은 공고문 표기 이름마다 하나다. 면적이 같아도 이름이 다르면 다른 주택타입이라 묶지 않는다
    (울산다운2 55A·55C는 둘 다 55.93㎡). 같은 이름이 여러 번 읽히면(신청형을 행마다 다시 적은 표, 두 표) 처음 것을 쓴다."""
    first: dict[str, TableSubtype] = {}
    for subtype in subtypes:
        first.setdefault(subtype.name, subtype)
    return tuple(first.values())


def _area_cell(row: list[str | None], column: int | None) -> float | None:
    """면적 행의 공용·공급면적 칸. 병합·빈칸이면 정하지 않는다."""
    value = (_cell(row, column) or "").strip() if column is not None else ""
    return float(value) if _AREA_NUMBER.fullmatch(value) else None


def _is_page_footer(row: list[str | None]) -> bool:
    written = [cell.strip() for cell in row if cell]
    return len(written) == 1 and bool(_PAGE_FOOTER.fullmatch(written[0]))


def _cell(row: list[str | None], column: int) -> str | None:
    return row[column] if column < len(row) else ""


def _matching_columns(headers: list[str], matches) -> list[int]:
    return [column for column, header in enumerate(headers) if header and matches(header)]


def _target_detail_column(header_rows: list[list[str | None]], columns: dict[str, int]) -> int | None:
    """공급대상 머리글이 오른쪽 칸까지 병합돼 있으면 그 칸은 대상의 세부 구분(소득 있음·없음)이다."""
    target = columns.get("target")
    if target is None or target + 1 in columns.values():
        return None
    for row in header_rows:
        if target + 1 < len(row) and row[target] and re.search(r"공급대상|공급계층|청약대상", _compact(row[target])):
            return target + 1 if row[target + 1] is None else None
    return None


def table_column_headers(rows: list[list[str | None]], column_count: int) -> list[str]:
    """표 머리글의 병합된 상위 셀을 오른쪽 하위 열에 이어 붙인다."""
    contexts = [""] * column_count
    parts = [[] for _ in range(column_count)]
    for row in rows:
        cells = [(cell or "").strip() for cell in row]
        for column, cell in enumerate(cells[:column_count]):
            if cell and _PARENT_HEADER.search(_compact(cell)):
                contexts[column] = cell
                following = column + 1
                while following < column_count and (following >= len(cells) or not cells[following]):
                    contexts[following] = cell
                    following += 1
        for column in range(column_count):
            if contexts[column]:
                parts[column].append(contexts[column])
            if column < len(cells) and cells[column]:
                parts[column].append(cells[column])
    return [re.sub(r"\s+", "", "".join(header)) for header in parts]


def _table_row_field_values(rows: list[list[str | None]], row_index: int,
                           inherited_columns: dict[str, int] | None = None) -> dict[str, str]:
    """표 머리글 행을 열 위치로 연결해, 모델이 낸 수치가 같은 의미의 원문 칸에 있는지 검증한다."""
    if not rows or row_index < 0 or row_index >= len(rows):
        return {}
    row = rows[row_index]
    if _is_header_row(row):
        return {}
    columns = _table_field_columns(rows, row_index)
    for name, column in (inherited_columns or {}).items():
        columns.setdefault(name, column)
    values = {name: row[column] for name, column in columns.items() if column < len(row) and row[column]}
    unit = _UNIT_NUMBER.fullmatch(values.get("unitNumber", "").strip())
    if unit:
        values["housingType"] = unit["number"]
        if unit["target"]:
            values.setdefault("target", unit["target"])
    if "convertedDeposit" in values:
        limit = increase_limit(rows, row_index, columns)
        if limit:
            values["convertedDeposit"] = limit
        else:
            del values["convertedDeposit"]
    # 단지명 칸이 세로로 병합되면 아래 행 칸은 None이다(실제 빈칸은 ''). 병합 칸은 위 행 값과 같은 칸이라 이어받는다.
    # 자기 주택형 칸이 있는 행은 공급대상·임대조건 칸도 이어받는다(광주선운2: 55A-1·55B-1이 대상·보증금·월세 칸 하나를
    # 함께 쓴다). 주택형 칸이 없는 행은 위 행의 이어지는 줄(전환 감액 줄 등)이라 대상·금액을 이어받지 않는다. 수량 칸은
    # 이어받지 않는다. 세로로 병합된 수량은 여러 행이 함께 쓰는 공통 수량이라 행마다 같은 수를 두면 중복으로 센다
    # (supply_assembly._merged_count_rows).
    # 면적 칸도 같다(인천논현4 25B/B1 (주거약자용)이 25A/A1의 면적 칸을 함께 쓴다). 다만 병합이 시작된 행부터 이 행까지 단지명
    # 칸이 병합으로 이어지지 않으면(새 단지명 칸) 다른 단지의 면적이라 이어받지 않는다. 코드 경로(supply_grouping._share_merged_areas)는
    # 이어받은 단지명 값이 같은지로 보고 쪽을 넘은 빈 면적 칸도 이어받는다. 여기서는 한 표 안의 세로 병합(None)만 본다.
    own_type = bool(values.get("housingType"))
    for name in ("complexName", *(("target", "rentalDeposit", "monthlyRent", *_AREA_FIELDS) if own_type else ())):
        column = columns.get(name)
        if column is not None and name not in values and column < len(row) and row[column] is None:
            origin = _merged_origin_above(rows, row_index, column)
            if origin is not None and (name not in _AREA_FIELDS or _same_complex(rows, origin, row_index, columns)):
                values[name] = rows[origin][column]
    # 보증금 칸이 병합된 형 행은 위 행의 임대조건을 함께 쓴다. 전환 한도의 증액(+) 줄이 병합을 시작한 행에만 있으면(아래 행은
    # 감액(-) 줄) 그 증액 한도가 이 행의 한도다.
    deposit, converted = columns.get("rentalDeposit"), columns.get("convertedDeposit")
    if (own_type and converted is not None and "convertedDeposit" not in values and deposit is not None
            and deposit < len(row) and row[deposit] is None):
        origin = _merged_origin_above(rows, row_index, deposit)
        limit = increase_limit(rows, origin, columns) if origin is not None else None
        if limit:
            values["convertedDeposit"] = limit
    _add_money_units(values, columns, table_column_headers(rows[:min(row_index, 6)], max(map(len, rows))))
    return values


def _same_complex(rows: list[list[str | None]], origin: int, row_index: int, columns: dict[str, int]) -> bool:
    """origin 행부터 row_index 행까지 단지명 칸이 세로 병합으로 이어져 같은 단지인가. 단지명 열이 없는 표는 한 단지다."""
    column = columns.get("complexName")
    return column is None or all(_cell(rows[at], column) is None for at in range(origin + 1, row_index + 1))


def _merged_origin_above(rows: list[list[str | None]], row_index: int, column: int) -> int | None:
    """세로 병합 칸이 시작하는 행. 위로 올라가며 None이 아닌 첫 칸을 찾고, 머리글 줄이나 실제 빈칸을 만나면 없다."""
    for above in range(row_index - 1, -1, -1):
        cell = rows[above][column] if column < len(rows[above]) else ""
        if cell is None:
            continue
        if _is_header_row(rows[above]) or not cell.strip():
            return None
        return above
    return None


def _is_header_row(row: list[str | None]) -> bool:
    nonempty = [cell for cell in row if cell and cell.strip()]
    return bool(nonempty) and all(_TABLE_HEADER_CELL.search(_compact(cell)) for cell in nonempty)


def _add_money_units(values: dict[str, str], columns: dict[str, int], headers: list[str]) -> None:
    for name in _MONEY_FIELDS:
        column = columns.get(name)
        if column is not None and name in values:
            unit = _MONEY_UNIT.search(headers[column])
            if unit:
                values[f"{name}Unit"] = unit.group()


def _amount_groups(header_rows: list[list[str | None]], column_count: int) -> tuple[ApplicantGroup, ...]:
    """금액 열을 신청자 묶음(가군·나군, 우선·일반)으로 나눈 병합 머리글이 있으면 그 묶음들.
    같은 머리글 줄의 병합 칸 둘 이상이 저마다 같은 금액 필드를 한 열씩 덮을 때만 묶음으로 본다.
    보증금은 묶음 안에서도 계 열만 임대보증금으로 읽힌다(계약금·잔금 열은 임대보증금 머리글이 아니다)."""
    for cells in header_rows:
        groups = []
        for start, label in enumerate(cells[:column_count]):
            end = start + 1
            while end < min(len(cells), column_count) and cells[end] is None:
                end += 1
            # 묶음과 하위 머리글이 한 칸으로 읽힌 표(강북구 매입임대: '소득 50% 이하 임대보증금 월임대료')는 두 열이 차례로 보증금·월임대료다.
            joined = _JOINED_AMOUNT_HEADER.fullmatch(_WHITESPACE.sub(" ", label or "").strip())
            if joined and end - start == 2:
                unit = _MONEY_UNIT.search(joined["rest"])
                columns = {"rentalDeposit": start, "monthlyRent": start + 1}
                groups.append(ApplicantGroup(joined["group"], columns, dict.fromkeys(columns, unit.group()) if unit else {}))
                continue
            # 금액 머리글 자체가 병합된 칸(임대보증금 > 계·계약금·잔금)과 기본·최대 전환 같은 조건 구분은 신청자 묶음이 아니다.
            if (not label or not label.strip() or end - start < 2
                    or re.search(r"보증금|임대료", _compact(label)) or _PARENT_HEADER.search(_compact(label))):
                continue
            # 묶음이 덮는 열의 머리글만으로 묶음 안의 열 역할을 정한다.
            sub_rows = [header[start:end] for header in header_rows]
            columns = {name: start + column for name, column in _table_field_columns(sub_rows).items()
                       if name in _MONEY_FIELDS}
            if columns:
                headers = [""] * start + table_column_headers(sub_rows, end - start)
                units = {name: unit.group() for name, column in columns.items()
                         if (unit := _MONEY_UNIT.search(headers[column]))}
                groups.append(ApplicantGroup(_WHITESPACE.sub(" ", label).strip(), columns, units))
        if len(groups) >= 2 and all(group.columns.keys() == groups[0].columns.keys() for group in groups):
            return tuple(groups)
    return ()


def _row_target_group_values(rows: list[list[str | None]], row_index: int,
                             inherited_groups: tuple[ApplicantGroup, ...] = (),
                             columns: dict[str, int] | None = None) -> dict[str, dict[str, str]]:
    """행의 신청자 묶음별 금액·수량 칸. 머리글 없이 앞 표에서 이어진 표는 앞 표의 묶음(inherited_groups)으로 읽는다."""
    if row_index < 0 or row_index >= len(rows) or _is_header_row(rows[row_index]):
        return {}
    groups = inherited_groups or _applicant_groups(rows[:min(row_index, 6)], max(map(len, rows)), columns or {})
    return {group.label: values for group in groups if (values := group.values(rows[row_index]))}


def _applicant_groups(header_rows: list[list[str | None]], column_count: int, columns: dict[str, int]) -> tuple[ApplicantGroup, ...]:
    """금액 열과 모집호수 열을 나눈 신청자 묶음. 한 표가 둘 다 같은 이름(가군·나군)으로 나누면 한 묶음이다. 한쪽에만 괄호 설명을 붙인
    이름(가군 | 가군(생계·의료급여 수급자))도, 설명을 뺀 이름이 양쪽에 하나씩이면 같은 묶음이고 설명이 있는 이름을 쓴다."""
    amounts, counts = _amount_groups(header_rows, column_count), _count_split(header_rows, columns)[0]
    amount_names, count_names = {group.label for group in amounts}, {group.label for group in counts}
    shared: dict[str, str] = {}
    for name in amount_names - count_names:
        same = [other for other in amount_names | count_names if _plain_name(other) == _plain_name(name)]
        if len(same) == 2 and (count_names - amount_names) & set(same) and any(_compact(other) == _plain_name(other) for other in same):
            shared.update(dict.fromkeys(same, max(same, key=len)))
    merged: dict[str, ApplicantGroup] = {}
    for group in (*amounts, *counts):
        label = shared.get(group.label, group.label)
        known = merged.get(label, group)
        merged[label] = ApplicantGroup(label, {**known.columns, **group.columns}, {**known.units, **group.units})
    return tuple(merged.values())


def _plain_name(label: str) -> str:
    return _compact(re.sub(r"\([^()]*\)", "", label))


def _count_split(header_rows: list[list[str | None]], columns: dict[str, int]) -> tuple[list[ApplicantGroup], set[int]]:
    """대상 열 없이 모집호수 아래 열을 공급대상으로 나눈 표(SH 신정도시마을: 금회 공급호수 > 일반공급 | (예비) 신혼부부·한부모가족
    우선공급, SH 영구임대: 예비입주자 모집호수 > 계 | 일반 | 무장애 고령자)의 대상별 모집수·예비자 수 열과, 대상들이 차지한 열
    번호. 대상 열이 따로 있는 표의 하위 열이나, 우선·일반 두 열(합이 모집수인 표)은 한 대상의 모집수를 나눈 것이다."""
    groups: list[ApplicantGroup] = []
    taken: set[int] = set()
    if "target" in columns:
        return groups, taken
    for at, above in enumerate(header_rows):
        for start, label in enumerate(above):
            if not label or start in taken:
                continue
            if header := _TARGET_COUNT_HEADER.fullmatch(_compact(label)):
                found = _applicant_columns(header_rows, at, start, _merged_end(above, start),
                                           "reserveCount" if header["reserve"] else "supplyHouseholdCount", "priorityCount" in columns)
            elif _APPLICANTS_BELOW.fullmatch(_compact(label)):
                found = _priority_applicant_columns(header_rows, at, start)
            else:
                continue
            if not found or len({name for name, _, _ in found}) < 2:
                continue
            taken.update(column for _, _, span in found for column in span)
            # 대상 아래가 우선·일반이나 입주자·예비자로 또 나뉘면 어느 열이 그 대상의 모집수인지 정하지 않는다.
            if all(len(span) == 1 for _, _, span in found):
                groups += [ApplicantGroup(name, {field_name: span[0]}, {}) for name, field_name, span in found]
    return groups, taken


# 우선·일반 두 열로 나눈 표의 우선공급 열. 괄호에 대상 설명을 붙이기도 한다(우선공급(신혼부부)).
_PRIORITY_COUNT = re.compile(r"우선(?:공급)?(?:\(.*\))?")


def _applicant_columns(header_rows: list[list[str | None]], at: int, start: int, end: int, field_name: str,
                       priority_read: bool) -> list[tuple[str, str, range]] | None:
    """start~end 열에 걸친 수량 머리글 칸(header_rows[at][start]) 아래 대상마다 (이름, 수량 필드, 차지한 열). 금회공급·특별공급·우선공급이나 입주자·예비자로
    먼저 나누고 그 아래에 대상을 적은 표(익산부송 분양전환, 전주동서학 일자리연계형)는 그 아래까지 본다. 대상으로 나눈 것이 아니면 None이다."""
    # 다른 열의 하위 머리글만 적은 줄이 사이에 낄 수 있어, 이 열들에 글자가 있는 첫 줄이 하위 머리글이다.
    below = next((row for row in range(at + 1, len(header_rows))
                  if any((cell or "").strip() for cell in header_rows[row][start:end])), None)
    if below is None:
        return None
    written = {column: _WHITESPACE.sub(" ", cell).strip() for column, cell in enumerate(header_rows[below][start:end], start)
               if cell and cell.strip()}
    found: list[tuple[str, str, range]] = []
    for column, name in written.items():
        compact, span = _compact(name), range(column, min((other for other in written if other > column), default=end))
        if _COUNT_SUM.fullmatch(compact):
            continue
        entrants = _ENTRANTS_OR_RESERVES.fullmatch(compact)
        if len(span) > 1 and (entrants or _APPLICANTS_BELOW.fullmatch(compact)):
            deeper = _applicant_columns(header_rows, below, column, span.stop, "reserveCount" if entrants and entrants["reserve"] else field_name,
                                        priority_read)
            if deeper is None:
                return None
            found += deeper
        # 하위 열 하나라도 수의 종류(공가 입주자 | 예비 입주자, 건설 호수 | 예비자 모집 호수)이면 대상으로 나눈 표가 아니다.
        # 하위 머리글이 없는 표는 첫 줄이 수를 적은 데이터 줄이다.
        elif _COUNT_KIND.search(compact) or re.match(r"[\d\-–]", name) or priority_read and _PRIORITY_COUNT.fullmatch(compact):
            return None
        else:
            found.append((name, field_name, span))
    return found


def _priority_applicant_columns(header_rows: list[list[str | None]], at: int, start: int) -> list[tuple[str, str, range]] | None:
    """수량 머리글 없이 '우선공급 > 철거민 등 | 국가유공자 등 | …'과 그 옆 '일반공급'·'주거약자'로 나눈 행복주택 대상별 모집호수 표의 대상별 열.
    순위·면적·금액으로 나눈 우선공급은 대상으로 나눈 것이 아니라, 아래 이름이 신청자인 것이 둘 이상일 때만 본다."""
    above, column = header_rows[at], _merged_end(header_rows[at], start)
    found = _applicant_columns(header_rows, at, start, column, "supplyHouseholdCount", False)
    if not found or sum(bool(_PRIORITY_APPLICANT.search(_compact(name))) for name, _, _ in found) < 2 \
            or any(_NOT_APPLICANT.search(name) for name, _, _ in found):
        return None
    while column < len(above) and (name := _WHITESPACE.sub(" ", above[column] or "").strip()) \
            and (_compact(name) == "일반공급" or _PRIORITY_APPLICANT.search(_compact(name))):
        end = _merged_end(above, column)
        found.append((name, "supplyHouseholdCount", range(column, end)))
        column = end
    return found


def _merged_end(cells: list[str | None], start: int) -> int:
    """start 칸에서 오른쪽으로 병합된 칸들의 다음 열 번호"""
    return next((column for column in range(start + 1, len(cells)) if cells[column] is not None), len(cells))


@dataclass(frozen=True)
class SupplyContinuation:
    """바로 앞 쪽에 공급표가 있었다는 기록. 다음 쪽의 머리글 없는 표가 이어짐인지 보고 열 역할을 물려받는다."""

    page: int
    # 그 쪽 공급표 첫 행의 칸 수 가운데 가장 큰 값. 이어짐 표는 칸 수가 같아야 한다.
    column_count: int
    # 그 쪽 마지막 공급표의 열 역할
    columns: dict[str, int]
    # 그 쪽 마지막 공급표의 신청자 묶음(금액·모집호수 열을 나눈 머리글)과 칸 수. 칸 수가 같은 표만 물려받는다.
    applicant_groups: tuple[ApplicantGroup, ...] = ()
    group_width: int = 0
    # 그 쪽 마지막 공급표의 예비자 열이 이번에 모집하는 수인지(SupplyTable.recruits_reserve). 칸 수가 같은 표만 물려받는다.
    recruits_reserve: bool = False
    # 그 쪽의 맨 아래 표가 확실한 공급표가 아니다. 다음 쪽의 표는 그 공급표가 아니라 아래에 있던 다른 표에서 이어졌을 수 있다.
    ambiguous: bool = False


@dataclass(frozen=True)
class NoticeTable:
    """공급표가 아니거나 공급표인지 불확실해 본문과 함께 읽히는 표. text는 탭으로 칸을 나눈 글이다."""

    bbox: tuple[float, float, float, float]
    text: str
    # DetectedTable.complete와 같다. False면 text에 표 안 글자가 일부 빠져 있다.
    complete: bool = True


@dataclass(frozen=True)
class PageEnd:
    """쪽의 마지막 표 아래 글과, 그 표가 상한 임대조건 표일 때 그 칸 수. 다음 쪽 첫 표의 제목이나 앞부분이 여기에 있을 수 있다.
    lines는 그 쪽의 줄과 세로 자리다. 다음 쪽에도 같은 자리에 있는 줄은 머리말·꼬리말이다."""

    page: int
    text: str
    rent_limit_width: int | None = None
    lines: frozenset[tuple[str, int]] = frozenset()


@dataclass(frozen=True)
class PageTables:
    # 칸을 하나라도 읽지 못해 쪽 전체를 구조화하지 못했다. 이때 표는 하나도 없다.
    failed: bool
    # 쪽에서 찾은 표마다의 경계. 본문 단계 글에서 표 안 글자를 뺄 때 쓴다.
    table_boxes: list[tuple[float, float, float, float]]
    # 본문·신청자격 단계에 함께 보낼 표(공급표가 아니거나 공급표인지 불확실한 표)
    notice_tables: list[NoticeTable]
    supply_tables: list[SupplyTable]
    complex_candidates: list[str]
    rental_keys: set[tuple[str, str]]
    # 다음 쪽에 넘길 이어짐 상태. 이 쪽에 공급표가 없으면 None이다.
    continuation: SupplyContinuation | None
    type_areas: list[TypeArea] = field(default_factory=list)
    end: PageEnd | None = None
    # 공급표까지 든 쪽의 모든 표
    all_tables: list[NoticeTable] = field(default_factory=list)

    def without_supply(self) -> "PageTables":
        """공급 단계가 없는 공고의 쪽. 공급표로 본 표도 읽을 단계가 있게 본문·신청자격 단계로 보낸다."""
        return replace(self, notice_tables=self.all_tables, supply_tables=[], complex_candidates=[], rental_keys=set(),
                       continuation=None)


def page_tables(page: pymupdf.Page, page_number: int, previous: SupplyContinuation | None, earlier: PageEnd | None = None) -> PageTables:
    """쪽의 표를 찾아 공급표를 가리고 열 역할과 행 값을 읽는다. previous는 바로 앞에 처리한 쪽의 이어짐 상태, earlier는 그 쪽의 끝이다."""
    found, failed = detected_tables(page)
    detected = [table for table in found if not table.overview]
    if not failed:
        detected = _leave_out_rent_limits(page, _mark_supply_tables(detected, page_number, previous),
                                          earlier if earlier and earlier.page + 1 == page_number else None)
    page_supply_tables = [table for table in detected if table.supply]
    supply_tables, candidates, continuation = [], [], None
    if page_supply_tables:
        adjacent = previous if previous and previous.page + 1 == page_number else None
        last_columns = adjacent.columns if adjacent else {}
        groups, group_width, recruits_reserve = (
            (adjacent.applicant_groups, adjacent.group_width, adjacent.recruits_reserve) if adjacent else ((), 0, False))
        for table_index, table in enumerate(detected, 1):
            if not table.supply:
                continue
            width = max(map(len, table.cells), default=0)
            supply_table = SupplyTable.of(page_number, table_index, table.cells, last_columns, table.ambiguous,
                                          groups if width == group_width else (), recruits_reserve and width == group_width)
            last_columns, groups, group_width = supply_table.columns, supply_table.applicant_groups, width
            recruits_reserve = supply_table.recruits_reserve
            supply_tables.append(supply_table)
            candidates.extend(_complex_name_candidates(table.cells, supply_table.columns))
        lowest = max(detected, key=lambda table: table.bbox[3])
        continuation = SupplyContinuation(
            page_number, max(len(table.cells[0]) if table.cells else 0 for table in page_supply_tables), last_columns,
            groups, group_width, recruits_reserve, not lowest.supply or lowest.ambiguous)
    rental: set[tuple[str, str]] = set()
    for table in detected:
        if not table.rent_limit:
            rental |= _rental_keys(table.cells)
    all_tables = [NoticeTable(table.bbox, _render_table(table.cells, index), table.complete) for index, table in enumerate(detected, 1)]
    return PageTables(
        failed=failed,
        table_boxes=[table.bbox for table in detected],
        notice_tables=[text for text, table in zip(all_tables, detected) if not table.supply or table.ambiguous],
        supply_tables=supply_tables,
        complex_candidates=candidates,
        rental_keys=rental,
        continuation=continuation,
        type_areas=[area for table in found if table.overview for area in _type_areas(table.cells, page_number)],
        end=None if failed else _page_end(page, page_number, [*detected, *(table for table in found if table.overview)]),
        all_tables=all_tables,
    )


def _type_areas(cells: list[list[str | None]], page_number: int) -> list[TypeArea]:
    columns = _table_field_columns(cells)
    areas = []
    for index, row in enumerate(cells):
        values = _table_row_field_values(cells, index, columns)
        if values.get("housingType") and _LONE_AREA.fullmatch((values.get("exclusiveArea") or "").strip()):
            areas.append(TypeArea(values["housingType"], float(values["exclusiveArea"]), page_number,
                                  "\t".join(cell or "" for cell in row), values.get("complexName")))
    return areas


def detected_tables(page: pymupdf.Page) -> tuple[list[DetectedTable], bool]:
    """표 원문·좌표를 한 번만 읽는다. 하나라도 칸을 읽지 못하면 페이지 전체를 구조화 실패로 되돌린다."""
    try:
        # 레이아웃 분석이 선으로 그린 공급표를 그림으로 보면 표를 하나도 돌려주지 않거나(울산다운2 A-9블록), 다른 표만 돌려준다
        # (양산시 행복주택 물금2). 선 기준으로 다시 찾되 공급표 모양만 받는다.
        # 자산 기준·제출서류 표까지 받으면 셀 문장 속 '임대보증금' 때문에 공급표로 분류된다.
        tables = [_detected(page, table) for table in page.find_tables().tables]
        if not tables:
            lined = [_detected(page, table) for table in page.find_tables(use_layout=False).tables]
            tables = [table for table in lined if _looks_like_supply_grid(table.cells)]
        elif _holds_housing_types(_words_outside(page, [table.bbox for table in tables])):
            tables = _with_missed_supply_tables(page, tables)
    except Exception:
        log.warning("%d쪽 표 인식에 실패해 텍스트만 보냅니다.", page.number + 1, exc_info=True)
        return [], True
    return tables, False


def _detected(page: pymupdf.Page, table) -> DetectedTable:
    bbox = tuple(getattr(table, "bbox", page.rect))
    return DetectedTable(_table_cells(page, table), bbox, complete=_holds_all_text(page, table, bbox))


def _holds_all_text(page: pymupdf.Page, table, bbox: tuple[float, float, float, float]) -> bool:
    """표 상자 안의 낱말이 모두 어느 칸 안에 있는지."""
    box = pymupdf.Rect(bbox)
    cells = [pymupdf.Rect(rect) for row in table.rows for rect in row.cells if rect is not None]
    for word in page.get_text("words"):
        center = pymupdf.Point((word[0] + word[2]) / 2, (word[1] + word[3]) / 2)
        if box.contains(center) and not any(cell.contains(center) for cell in cells):
            return False
    return True


def _with_missed_supply_tables(page: pymupdf.Page, found: list[DetectedTable]) -> list[DetectedTable]:
    """레이아웃 분석이 찾은 표에, 선으로만 찾히는 공급·임대조건표와 단지 현황표(overview)를 더해 위에서 아래 순서로 돌려준다. 이미 찾은
    표와 겹치는 것은 더하지 않는다. 작은 표부터 봐서, 쪽 테두리를 표로 읽은 것(안의 공급표와 겹친다)은 빠진다.
    다시 찾다 실패해도 이미 찾은 표는 그대로 쓴다."""
    tables = list(found)
    try:
        lined = [_detected(page, table) for table in page.find_tables(use_layout=False).tables]
    except Exception:
        log.warning("%d쪽에서 놓친 공급표를 다시 찾지 못했습니다.", page.number + 1, exc_info=True)
        return found
    for table in sorted(lined, key=lambda table: pymupdf.Rect(table.bbox).get_area()):
        head = " ".join(_compact(cell) for row in table.cells[:4] for cell in row)
        values = " ".join(cell or "" for row in table.cells for cell in row)
        overlaps = any(pymupdf.Rect(table.bbox).intersects(pymupdf.Rect(other.bbox)) for other in tables)
        if not overlaps and _HOUSING_TYPE_HEAD.search(head) and _holds_housing_types(values):
            tables.append(replace(table, overview=_describes_complex_only(table.cells)))
    return tables if len(tables) == len(found) else sorted(tables, key=lambda table: (table.bbox[1], table.bbox[0]))


def _holds_housing_types(text: str) -> bool:
    """주택형 머리글과 그 주택형의 면적이나 금액이 함께 있는 글. 신청 일정표는 주택형을 적어도 면적·금액이 없다. 일정표를 공급표로
    더하면 본문에서 빠져 접수·발표 날짜를 읽지 못한다."""
    return bool(_HOUSING_TYPE_HEAD.search(_WHITESPACE.sub("", text)) and (_areas(text) or _MONEY_CELL.search(text)))


def lists_housing_types(text: str) -> bool:
    """표로 찾지 못한 글이 주택형마다의 면적을 늘어놓았는지. 주택형을 한 번 말하기만 한 문장과 가린다."""
    return bool(_HOUSING_TYPE_HEAD.search(_WHITESPACE.sub("", text))) and len(_areas(text)) >= 2


def _areas(text: str) -> list[str]:
    """글에 적힌 면적. 날짜(2026.11.10, 10.14)는 면적처럼 보이지만 세지 않는다."""
    return _LONE_AREA.findall(_MONTH_DAY.sub("", text))


def _describes_complex_only(cells: list[list[str | None]]) -> bool:
    """건설호수만 있고 모집수·금액 열이 없는 단지 현황표인지. 이번에 모집하지 않는 주택형도 적는다(익산 행복주택: 16형만 모집, 26·36형도 적음).
    모집수를 우선·일반공급이나 신청자별 열로만 나눠 적은 표는 공급표다."""
    columns = _table_field_columns(cells)
    if "constructedHouseholdCount" not in columns \
            or columns.keys() & {*COUNT_COLUMNS, "rentalDeposit", "monthlyRent"}:
        return False
    header = takewhile(lambda row: not any(_LONE_AREA.search(cell or "") for cell in row), cells)
    return not any(target_groups.groups(cell) for row in header for cell in row)


def _words_outside(page: pymupdf.Page, boxes: list[tuple[float, float, float, float]]) -> str:
    rectangles = [pymupdf.Rect(box) for box in boxes]
    return " ".join(word[4] for word in page.get_text("words") if not any(
        rectangle.contains(pymupdf.Point((word[0] + word[2]) / 2, (word[1] + word[3]) / 2)) for rectangle in rectangles))


def _looks_like_supply_grid(cells: list[list[str | None]]) -> bool:
    head = " ".join(_compact(cell) for row in cells[:4] for cell in row)
    areas = sum(len(_LONE_AREA.findall(cell or "")) for row in cells for cell in row)
    return bool(_HOUSING_TYPE_HEAD.search(head)) or areas >= 2


def _is_schedule(cells: list[list[str | None]]) -> bool:
    """단지·주택형마다 신청·접수일이나 발표일을 적은 일정표인지(제천장락1, 충주 매입임대). 공급표와 머리글이 겹치지만 모집수·면적·금액 열이 없다.
    공급표로 보면 본문 단계가 이 표를 받지 못해 접수·발표 날짜를 모두 비운다."""
    head = " ".join(_compact(cell) for row in cells[:2] for cell in row)
    columns = _table_field_columns(cells)
    # '모집가구'나 남·여로 나뉜 모집호수 열은 필드로 읽지 못해도 공급표의 열이다.
    counted = re.search(r"모집(?:호수|세대수|인원|가구)|공급(?:호수|세대)", head)
    return bool(re.search(r"접수|발표|신청(?:일시|기간)", head)) and not counted and not columns.keys() & {
        *COUNT_COLUMNS, "exclusiveArea", "commonArea", "supplyArea", "constructedHouseholdCount", "rentalDeposit", "monthlyRent", "convertedDeposit"}


def _mark_supply_tables(tables: list[DetectedTable], page_number: int,
                        previous_supply: SupplyContinuation | None) -> list[DetectedTable]:
    """표 머리글을 우선 보고, 바로 앞 공급표와 열 수가 같은 머리글 없는 이어짐도 공급표로 분류한다.
    이어짐으로 본 표에 면적이 없으면 열 수만 같은 소득·자산 기준표일 수 있다. 금액 없는 머리글이나 가구원 수·순위로 시작하거나 앞 쪽이
    공급표로 끝나지 않았으면 불확실한 표로 두어 신청자격 단계에도 보낸다. 공급표로만 보면 소득·자산 상한이 경고 없이 사라진다."""
    marked = []
    for table in tables:
        columns = max((len(row) for row in table.cells), default=0)
        head = " ".join(_compact(cell) for row in table.cells[:4] for cell in row)
        explicit = bool(_SUPPLY_TABLE_HEADER.search(head)) and columns >= 3 and not _is_schedule(table.cells)
        # 공용면적은 날짜처럼 보이기도 한다(12.10). 그 줄에 날짜일 수 없는 면적이 있으면 함께 센다.
        area_values = sum(len(_LONE_AREA.findall(text)) for text in (" ".join(cell or "" for cell in row) for row in table.cells) if _areas(text))
        money_values = sum(len(_MONEY_CELL.findall(cell or "")) for row in table.cells for cell in row)
        continued = (
            previous_supply is not None
            and previous_supply.page + 1 == page_number
            and previous_supply.column_count == columns
            and (area_values >= 2 or money_values >= 3)
        )
        wide_data = columns >= 5 and (area_values >= 2 or money_values >= 3)
        supply = explicit or continued or wide_data
        if continued:
            first = [_compact(cell) for cell in table.cells[0]]
            uncertain = area_values < 2 and (previous_supply.ambiguous or not any(map(_MONEY_CELL.search, first))
                                             or bool(_CRITERIA_ROW.match(next(filter(None, first), ""))))
        else:
            uncertain = wide_data
        marked.append(replace(table, supply=supply, ambiguous=uncertain and not explicit))
    return marked


def _leave_out_rent_limits(page: pymupdf.Page, tables: list[DetectedTable], earlier: PageEnd | None) -> list[DetectedTable]:
    """주거급여 수급 여부로 나눠 적는 상한 임대조건 표(통합공공임대)를 공급표에서 뺀다. 기본 임대조건표와 열이 같아 모델이 그 상한을 또
    다른 공급대상의 금액으로 옮기기도 한다. 표만으로는 가릴 수 없어 표 위 제목을 보고, 제목이 앞 쪽 끝에 있거나(earlier) 상한표가 글 없이
    이어지면(칸 수가 같은 바로 다음 표) 그것도 뺀다."""
    limits: dict[int, DetectedTable] = {}
    for index, table in sorted(enumerate(tables), key=lambda item: item[1].bbox[1]):
        if not table.supply:
            continue
        left, top, right, _ = table.bbox
        above = max(((other.bbox[3], at) for at, other in enumerate(tables)
                     if other.bbox[3] <= top and other.bbox[0] < right and other.bbox[2] > left), default=None)
        # 제목은 표보다 왼쪽에서 시작하기도 해 옆 표가 있는 데까지 넓혀 읽는다.
        beside = [other.bbox for other in tables if other.bbox[1] < top and other.bbox[3] > (above[0] if above else page.rect.y0)]
        text = page_text.text(page, pymupdf.Rect(max([page.rect.x0, *(box[2] for box in beside if box[2] <= left)]), above[0] if above else page.rect.y0,
                                                 min([page.rect.x1, *(box[0] for box in beside if box[0] >= right)]), top))
        limit_width, running = _width(limits[above[1]]) if above and above[1] in limits else None, set()
        if above is None and earlier is not None:
            text, limit_width = f"{earlier.text}\n{text}", earlier.rent_limit_width
            running = {line for line, _ in earlier.lines & _placed_lines(page)}
        lines = [compact for line in text.splitlines() if (compact := _compact(_UNIT_NOTE.sub("", line)))]
        titles = [line for line in lines if _NEW_TITLE.match(line) and not _SENTENCE.search(line)]
        untitled = not titles and not any(_WORD.search(line) for line in lines if _DIGITS.sub("", line) not in running)
        if titles and _RENT_LIMIT_TITLE.fullmatch(_TITLE_MARK.sub("", titles[-1], count=1)) or untitled and limit_width == _width(table):
            limits[index] = replace(table, supply=False, ambiguous=False, rent_limit=True)
    return [limits.get(index, table) for index, table in enumerate(tables)]


def _placed_lines(page: pymupdf.Page) -> frozenset[tuple[str, int]]:
    """쪽의 줄마다 쪽 번호가 달라도 같게 보도록 숫자를 뺀 글과 세로 자리."""
    return frozenset((_DIGITS.sub("", _compact(text)), round(y0)) for _, y0, _, _, block, *_ in page.get_text("blocks") for text in block.splitlines())


def _page_end(page: pymupdf.Page, page_number: int, tables: list[DetectedTable]) -> PageEnd:
    last = max(tables, key=lambda table: table.bbox[3], default=None)
    text = page_text.text(page, pymupdf.Rect(page.rect.x0, last.bbox[3] if last else page.rect.y0, page.rect.x1, page.rect.y1))
    limit = last is not None and last.rent_limit
    return PageEnd(page_number, text, _width(last) if limit else None, _placed_lines(page) if limit else frozenset())


def _width(table: DetectedTable) -> int:
    return max(map(len, table.cells), default=0)


def _render_table(cells: list[list[str | None]], index: int) -> str:
    return f"[표 {index}]\n" + "\n".join("\t".join(cell or "" for cell in row) for row in cells)


def source_row_id(page_number: int, table_number: int, row_number: int) -> str:
    return f"P{page_number}:T{table_number}:R{row_number}"


def _complex_name_candidates(cells: list[list[str | None]], columns: dict[str, int]) -> list[str]:
    """단지명 열의 값. 단지명 열 역할을 읽지 못한 표는 첫 열을 본다('모집 단지'처럼 역할 규칙에 없는 머리글도 있다). 다만 첫 열이
    다른 역할(주택형 등)이거나 머리글이 주택유형·신청자격이면 단지명 열이 아니다(블록 제목형 표는 단지명이 표 위 제목에, 단지 한 곳 공고
    학익 SK VIEW는 표 밖 건설위치에 있고 첫 열이 주택유형이다). 첫 열 머리글이 단지를 가리키지 않는 표도 아니다. 공급표로 잡힌
    소득 기준표·일정표·구간별 임대조건표의 첫 열(구분·가구원수·구간)을 후보로 넘기면 본문 단계가 단지 개요를 만들지 않는다."""
    column = columns.get("complexName")
    if column is None:
        header = next((cell for row in cells for cell in row[:1] if cell and cell.strip()), "")
        if 0 in columns.values() or _NOT_COMPLEX_HEADER.search(_compact(header)) \
                or not _FIRST_COLUMN_COMPLEX_HEADER.search(_compact(header)):
            return []
        column = 0
    candidates = []
    for row in cells:
        name = (row[column] or "").strip() if len(row) > column else ""
        if (not name or (columns and "complexName" not in columns and name == header) or _TABLE_HEADER.search(_compact(name))
                or _COMPLEX_HEADER.fullmatch(_compact(name)) or _compact(name).isdigit() or _AREA_CELL.search(name)):
            continue
        if not any(_compact(name) == _compact(candidate) for candidate in candidates):
            candidates.append(name)
    return candidates


def _table_cells(page: pymupdf.Page, table) -> list[list[str | None]]:
    """표 인식기의 글자 순서에서 소수점·쉼표가 뒤로 밀려 각 셀의 원문을 좌표로 읽는다.
    병합 셀의 None은 유지한다. 좌표 읽기가 누락되면 호출자가 원본 본문만 보내도록 되돌린다."""
    original = table.extract()
    torn = page_text.torn(page)
    cells = []
    for index, row in enumerate(table.rows):
        values = []
        for column, rect in enumerate(row.cells):
            value = None if rect is None else _WHITESPACE.sub(" ", _cell_text(page, pymupdf.Rect(rect), torn)).strip()
            if not value and original[index][column]:
                raise ValueError("표 셀의 원문을 좌표에서 읽지 못했습니다.")
            values.append(value)
        cells.append(values)
    return cells


def _cell_text(page: pymupdf.Page, box: pymupdf.Rect, torn: bool) -> str:
    return page_text.text(page, box) if torn else page.get_text("text", clip=box, sort=True)


def _rental_keys(cells: list[list[str | None]]) -> set[tuple[str, str]]:
    """임대조건표에서 금액이 있는 줄의 (첫 칸, 둘째 칸)을 모은다. 병합 칸은 None이라 위 줄 값을 이어 쓴다.
    표마다 칸 구성이 달라 정확한 대상 수가 아니라 하한이다. 한 대상이 전환 조건으로 두 줄이어도 하나로 센다."""
    if not any(_RENT_HEADER.search(_compact(cell)) for row in cells[:3] for cell in row):
        return set()
    keys, last = set(), ["", ""]
    for row in cells:
        # 머리글 줄은 금액이 없어 건너뛰므로 주택형 자리에 머리글 낱말이 들어가지 않는다.
        if len(row) < 3 or not any(cell and _AMOUNT_CELL.fullmatch(cell) and len(_DIGIT.findall(cell)) >= 5 for cell in row):
            continue
        for column in (0, 1):
            if row[column]:
                last[column] = _compact(row[column])
        # 쪽을 넘어 이어진 표는 첫 줄의 주택형 칸이 비어 나올 수 있다. 하한이 넘치지 않게 주택형을 모르는 줄은 세지 않는다.
        if last[0]:
            keys.add((last[0], last[1]))
    return keys


def _compact(cell: str | None) -> str:
    return _WHITESPACE.sub("", cell or "")
