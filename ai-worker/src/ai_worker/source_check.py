"""공급표 모델의 모집 단위·공급대상 값을 원문 표 칸과 대조한다(원문 대조 검산).

단위·대상의 근거(원문 행 ID·인용·쪽)가 원문 표 행에서 확인되면 단지명·주택형·공급대상 표기는 같은 의미의 원문 칸과,
수치는 같은 의미의 머리글 열과 비교한다. 확인되지 않은 값은 지우지 않고 추출한 그대로 두며 그 단위·대상의 미확인(Finding)으로
남긴다(사용자 결정: 모델이 읽은 값을 그대로 쓴다). 머리글을 읽지 못한 표(SH 공고)에서는 맞는 값도 확인되지 않아, 지우면 관리자가 모두 다시 적어야 한다.
다른 뜻의 값으로 드러난 전환보증금(_CLEARED)과 예비자를 더한 모집수(adds_reserve)만 비운다.
"""

import re
from collections.abc import Iterator
from dataclasses import dataclass, field
from decimal import Decimal, InvalidOperation

from ai_worker import pages, tables, target_groups
from ai_worker.checks import is_summary
from ai_worker.supply_sheet import AMOUNT_FIELDS, AREA_FIELDS, TOTAL, Cite, Entry, Finding, Unit

_UNIT_NUMBERS = (TOTAL, *AREA_FIELDS)
MISSING_AMOUNT = "원문 표에는 금액이 있지만 추출 값이 비어 있음"
MISSING_COUNT = "원문 표에는 모집수가 있지만 추출 값이 비어 있음"
MISSING_AREA = "원문 표에는 전용면적이 있지만 추출 값이 비어 있음"
_TARGET_COUNTS = ("supplyHouseholdCount", "reserveCount")
# 단지·주택형·대상의 이름을 적은 원문 칸
_COMPLEX_COLUMNS = ("complexName",)
_TYPE_COLUMNS = ("housingType", "houseType")
_TARGET_COLUMNS = ("target",)
_NAME_COLUMNS = (*_COMPLEX_COLUMNS, *_TYPE_COLUMNS, *_TARGET_COLUMNS)
# 이름 표기를 이루는 칸(source_texts)
_NAMING_CELLS = (*_NAME_COLUMNS, "targetDetail", "supplyType")
# 쪽을 넘어 이어받는 칸과 그 바깥 이름(_carries)
_CARRIED_WITHIN = {"complexName": (), **{name: _COMPLEX_COLUMNS for name in (*_TYPE_COLUMNS, *AREA_FIELDS)}, "target": (*_COMPLEX_COLUMNS, "housingType")}
# 여러 형을 한 칸에 적은 이름(26A1 26B)과 타입 글자가 하나인 이름(26A, 26.97A형, 26B(주거약자))
_LISTED_TYPES = re.compile(r"\d[\dA-Za-z-]*(?:[\s,/]+\d[\dA-Za-z-]*)+")
_ONE_TYPE = re.compile(r"\s*\d+(?:\.\d+)?\s*([A-Za-z]\d*)\s*(?:형|타입)?\s*(?:\(.*\))?\s*")
_SUMMARY_NAMES = {"합계", "소계", "계", "총계"}
# 모집수를 읽는 원문 칸들(recruitment_count)
_RECRUITED_CELLS = (TOTAL, "supplyHouseholdCount", "priorityCount", "generalCount")
_ENTRY_NUMBERS = (*_TARGET_COUNTS, *AMOUNT_FIELDS)
# 확인하지 못하면 비우는 값. 전환보증금은 증액 한도인데 "최대전환 시 보증금"(전환 뒤 총액)만 적은 표가 많아, 그 총액을 한도로
# 보이지 않게 비운다(사용자 결정).
_CLEARED = ("convertedDeposit",)
# 대조하는 표기: (속성, 같은 의미의 원문 칸, 미확인 필드)
_UNIT_TEXTS = (("name", "housingType", "name"), ("complex_name", "complexName", "complexName"))
_ENTRY_TEXTS = (("label", "target", "label"),)


def check_source(owner: Unit | Entry, unit: Unit, row_ids: set[str], cite: Cite | None, named_rows: "NamedRows",
                 confirmed: dict) -> tuple[list[Finding], str | None]:
    """모집 단위나 그 단위(unit)의 공급대상 하나를 원문과 대조한다. row_ids는 그 값들이 적힌 원문 표 행, cite는 그 전체의 첫 근거다.
    근거(행 ID·인용·쪽)를 원문 표 행에서 확인하면 값을 같은 의미의 원문 칸과 대조하고, 확인하지 못하면 모든 값이 미확인이다.
    confirmed는 원문 칸 하나에는 없지만 코드가 원문 칸들에서 정한 값(주택타입 행 수량의 합, 병합 모집 단위의 공통 형명)이다.
    그 필드는 원문 칸 대신 이 값과 대조하고, None이면 어떤 값도 확인하지 못한다.
    확인하지 못한 값은 그대로 두고 미확인으로 돌려준다. 근거를 확인하지 못하면 그 사유도 돌려준다(조립이 경고로 알린다)."""
    selected = named_rows.selected
    findings: list[Finding] = []
    reason = _unsupported(row_ids, cite, selected.supply_row_text)
    if reason is None:
        _check_texts(owner, row_ids, selected, named_rows.headings, confirmed, findings)
        _check_numbers(owner, unit, row_ids, named_rows, confirmed, findings)
        return findings, None
    findings.append(Finding(owner, "", reason))
    for attribute, _, name in _texts(owner):
        value = getattr(owner, attribute)
        if isinstance(value, str) and value:
            findings.append(Finding(owner, name, f"{reason}; 문자열 원문을 확인하지 못함"))
    for name in _numbers(owner):
        if owner.values.get(name) is not None:
            findings.append(_unconfirmed(owner, name, f"{reason}; 수치 원문을 확인하지 못함"))
    return findings, reason


def _unconfirmed(owner: Unit | Entry, name: str, reason: str) -> Finding:
    if name in _CLEARED:
        owner.values[name] = None
    return Finding(owner, name, reason)


def _unsupported(row_ids: set[str], cite: Cite | None, row_text: dict[str, str]) -> str | None:
    """근거를 원문 표 행에서 확인하지 못한 사유. 확인하면 None이다."""
    unknown = row_ids - row_text.keys()
    quote = cite.quote if cite is not None else None
    quote_text = re.sub(r"\s+", "", quote) if isinstance(quote, str) else ""
    cited_text = re.sub(r"\s+", "", "".join(row_text[row_id] for row_id in sorted(row_ids) if row_id in row_text))
    quoted = bool(quote_text) and all(token in cited_text for token in re.split(r"\s+", quote) if token)
    source_pages = {int(match.group(1)) for row_id in row_ids if (match := re.match(r"P(\d+):T\d+:R\d+", row_id))}
    if row_ids and not unknown and quoted and (not source_pages or cite.page in source_pages):
        return None
    if not row_ids:
        return "원문 표 행 ID를 확인하지 못함"
    if unknown:
        return "응답의 원문 표 행 ID가 입력 표와 일치하지 않음"
    if not quoted:
        return "근거 인용을 지정한 원문 표 행에서 확인하지 못함"
    return "근거 쪽과 원문 표 행 ID의 쪽이 일치하지 않음"


def _texts(owner: Unit | Entry) -> tuple[tuple[str, str, str], ...]:
    return _UNIT_TEXTS if isinstance(owner, Unit) else _ENTRY_TEXTS


def _numbers(owner: Unit | Entry) -> tuple[str, ...]:
    return _UNIT_NUMBERS if isinstance(owner, Unit) else _ENTRY_NUMBERS


def _check_texts(owner: Unit | Entry, row_ids: set[str], selected: pages.PromptPages, headings: "Headings",
                 confirmed: dict, findings: list[Finding]) -> None:
    """단지명·주택형·공급대상은 해당 의미의 원문 셀과 비교한다. 단지명 칸이 없는 행의 단지명은 표 위 가장 가까운 제목과 비교한다."""
    values = selected.supply_row_values
    for attribute, source_field, name in _texts(owner):
        value = getattr(owner, attribute)
        if not isinstance(value, str) or not value or confirmed.get(name) == value:
            continue
        condition = owner.values.get("applicationCondition") if isinstance(owner, Entry) else None
        if matching_text(value, source_texts(source_field, row_ids, values, selected.supply_row_target_values),
                         source_field, condition) is not None:
            continue
        if source_field == "complexName" and headings.confirms(value, row_ids, values):
            continue
        findings.append(Finding(owner, name, "추출한 값이 같은 의미의 원문 표 열에서 확인되지 않음"))


def _check_numbers(owner: Unit | Entry, unit: Unit, row_ids: set[str], named_rows: "NamedRows", confirmed: dict,
                   findings: list[Finding]) -> None:
    """수치는 같은 의미의 머리글 열 칸과 같아야 한다. 대상은 그 대상의 신청자 묶음 열 칸과 대조한다(target_cells)."""
    selected = named_rows.selected
    label = owner.label if isinstance(owner, Entry) else None
    condition = owner.values.get("applicationCondition") if isinstance(owner, Entry) else None
    for name in _numbers(owner):
        value = owner.values.get(name)
        # 모집 칸을 함께 쓰는 주택형들(101호·103호)을 묶은 단위의 금액은 주택형마다 적혀 있어 저마다 맞아야 한다.
        homes = [part.name for part in unit.parts] if name in AMOUNT_FIELDS and unit.parts else [unit.name]
        rows = [named_rows.of(owner, unit, row_ids, name, home) for home in homes]
        cells = [[target_cells(label, row_id, selected.supply_row_values, selected.supply_row_target_values, condition) for row_id in found]
                 for found in rows]
        if value is None:
            reason = _left_blank(name, sum(cells, []), set().union(*rows), owner, unit, named_rows)
            if reason is not None and (name not in confirmed or name in HOUSEHOLD_COUNTS):
                findings.append(Finding(owner, name, reason))
            continue
        if name in confirmed:
            if confirmed[name] is not None and value == confirmed[name]:
                continue
        elif all(any(source_cell_matches(value, row, name) for row in found) for found in cells):
            continue
        if name in HOUSEHOLD_COUNTS and any(adds_reserve(value, selected.supply_row_values.get(row_id, {})) for row_id in row_ids):
            owner.values[name] = None
        unconfirmed = "추출한 수치가 같은 의미의 원문 표 열에서 확인되지 않음"
        deposit, converted = owner.values.get("rentalDeposit"), name == "convertedDeposit"
        if all(any(_is_among(value, row, name, deposit) and not (converted and not named_rows.limits_conversion(row_id))
                   for row_id, row in zip(ids, found)) for ids, found in zip(rows, cells)):
            if not converted or not all(any(named_rows.adds_up_to_full_conversion(row_id, deposit, value, row)
                                            for row_id, row in zip(ids, found)) for ids, found in zip(rows, cells)):
                findings.append(Finding(owner, name, unconfirmed))
        else:
            findings.append(_unconfirmed(owner, name, unconfirmed))


def _left_blank(name: str, cells: list[dict[str, str]], row_ids: set[str], owner: Unit | Entry, unit: Unit, rows: "NamedRows") -> str | None:
    """원문 표에 있는 값을 비워 두었으면 그 사유. 모집수는 공급대상마다 보고, 대상이 없는 단위만 단위 모집수를 본다. 그 수를 공통 수량이나
    단위 모집수가 대신하는지는 조립이 안다."""
    if name in ("rentalDeposit", "monthlyRent"):
        return MISSING_AMOUNT if _amount_left_blank(name, cells, row_ids, unit, rows) else None
    if name in HOUSEHOLD_COUNTS and (owner is not unit or not unit.entries):
        return MISSING_COUNT if any(recruits(row) for row in cells) or any(map(recruits, rows.written_counts(owner, unit))) else None
    if name == "exclusiveArea" and not unit.house_types and not unit.parts:
        return MISSING_AREA if any(re.search(r"\d", row.get(name) or "") for row in cells) else None
    return None


def recruits(cells: dict[str, str]) -> bool:
    """원문 행에 이번 공고의 모집수가 있는지. 수로 읽지 못한 칸(3호)도 있는 것이고, 수량 열이 없는 호수별 표는 집 한 줄이 모집 1호다."""
    count = recruitment_count(cells)
    if count is not None:
        return count > 0
    if "unitNumber" in cells and not any(name in cells for name in tables.COUNT_COLUMNS):
        return True
    # 예비자 칸이 있는 행의 모집호수 '계'는 예비자를 더한 수다.
    return any(re.match(r"\s*[1-9]", cells.get(name) or "") for name in _RECRUITED_CELLS if name != TOTAL or not cells.get("reserveCount"))


def _amount_left_blank(name: str, cells: list[dict[str, str]], row_ids: set[str], unit: Unit, rows: "NamedRows") -> bool:
    """원문 표에 금액이 있는데 비워 두었는지. 범위로 적은 칸(30,890~32,820)이나 모델이 빠뜨린 칸이다. 소득 구간마다 금액이 나뉜 행은 어느
    구간에라도 금액이 있으면, 금액 열 없는 표의 행만 가리켰으면 다른 표에 이 주택형의 금액이 있으면 비워 둔 것이다."""
    written = [row.get(name) or "" for row in cells]
    if any(text.strip() for text in written):
        return any(re.search(r"\d", text) for text in written)
    groups = rows.selected.supply_row_target_values
    amounts = [table for table in rows.selected.supply_tables
               if name in table.columns or any(name in group for row in table.rows for group in groups.get(row.id, {}).values())]
    cited = [table for table in amounts if any(row.id in row_ids for row in table.rows)]
    if any(name in table.columns for table in cited):
        return False
    places = row_ids if cited else rows.of(unit, unit, row_ids | {row.id for table in amounts for row in table.rows}, name)
    return any(re.search(r"\d", row.get(name) or "") for row_id in places
               for row in (rows.selected.supply_row_values.get(row_id, {}), *groups.get(row_id, {}).values()))


class NamedRows:
    """원문 표 행과 그 행에 적힌 단지·주택형·대상 이름(_cell_origins). 단지명 열이 없는 표는 표 위 가장 가까운 제목이 단지 이름이다. 값이 어느 행의 칸으로 확인될 수 있는지(of)를 정한다. units는 이름을 정한 공급표의 모든 단위다."""

    def __init__(self, selected: pages.PromptPages, headings: "Headings", units: list[Unit]):
        self.selected = selected
        self.headings = headings
        self._tables = {row.id: table for table in selected.supply_tables for row in table.rows}
        self._names: dict[tuple[str, str], list[str]] = {}
        self._matched: dict[tuple, bool] = {}
        # 이 공고의 단지 이름과 단지마다의 주택형 이름. 표에 적힌 이름이 다른 단지·주택형의 것인지 안다.
        self._types: dict[str, set[str]] = {}
        for unit in units:
            self._types.setdefault(_name_key(unit.complex_name), set()).update(_own_types(unit))
        self._origins = _cell_origins(selected, set(self._types))

    def of(self, owner: Unit | Entry, unit: Unit, row_ids: set[str], name: str, home: object = None) -> set[str]:
        """가리킨 행 가운데 단위(unit)나 그 공급대상의 수치 name이 적힐 수 있는 행. 단지, 주택형, 대상 이름으로 차례로 좁힌다.
        home은 여러 주택형을 묶은 단위에서 볼 주택형 하나다."""
        if name in AMOUNT_FIELDS:
            row_ids = row_ids | self._sharing_cell(row_ids, home or unit.name, name)
        rows = self._naming(unit.complex_name, _COMPLEX_COLUMNS, None, set(self._types), row_ids, row_ids, name)
        others = self._types.get(_name_key(unit.complex_name), set()) - _own_types(unit)
        rows = self._naming(home or unit.name, _TYPE_COLUMNS, None, others, rows, row_ids, name)
        if isinstance(owner, Entry):
            labels = {key for entry in unit.entries for key in _target_keys(entry.label, entry.values.get("applicationCondition"))}
            rows = self._naming(owner.label, _TARGET_COLUMNS, owner.values.get("applicationCondition"), labels, rows, row_ids, name)
        return rows

    def _sharing_cell(self, row_ids: set[str], home: object, name: str) -> set[str]:
        """가리킨 행과 금액 칸 하나를 세로로 함께 쓰는 이 주택형의 행. 모델은 59A·59B의 금액이 한 칸이면 그 칸이 시작하는 59A의 행만
        가리키기도 한다. 이름이 정확히 이 주택형인 행만 보고, 병합되지 않은 옆 주택형의 금액은 보지 않는다."""
        found = set()
        for row_id in row_ids & self._tables.keys():
            table = self._tables[row_id]
            if not home or name not in table.columns:
                continue
            # 전환 한도 칸은 보증금 칸 하나를 함께 쓰는 주택형들 사이에서도 증액(59A 줄)과 감액(59B 줄)으로 나뉜다.
            shared = table.columns.get("rentalDeposit", table.columns[name]) if name == "convertedDeposit" else table.columns[name]
            start, end = table.column_span(next(at for at, row in enumerate(table.rows) if row.id == row_id), shared)
            if start >= _first_data_row(table):
                found |= {row.id for row in table.rows[start:end + 1] if self._is_named(row.id, home, _TYPE_COLUMNS, None)}
        return found

    def _naming(self, wanted: object, columns: tuple[str, ...], condition: object, known: set[str], row_ids: set[str], cited: set[str],
                name: str) -> set[str]:
        """이름이 wanted인 단지·주택형·대상의 수치 name을 대조할 행. 모델은 병합된 단지명을 이어받으려고 윗집의 행도 함께 가리키고,
        대상마다 다른 행에 나눠 적은 표(84: 일반 30 | 주거약자 5)에서 다른 대상의 행도 가리킨다. 그래서 그 이름의 행만 본다.
        그 행의 칸이 비어 위 행과 병합돼 있으면 그 칸이 적힌 행도 본다. 이름을 표마다 다르게 적기도 해, 그 이름의 행이 없는
        표에서는 다른 이름이 적힌 행도 그 이름일 수 있으면(known: 이 공고의 이름들) 본다. 다른 표의 그 이름 행에 이미 자기 칸이 있으면 보지
        않는다. 이름 열이 있는데 이름을 알 수 없는 행은 그 표에 자기 행이 있으면 보지 않는다. 가리킨 행(cited) 가운데 그 이름의 행이 앞
        단계에서 모두 빠졌으면(다른 주택형의 주거약자 행) 남은 행은 그 이름일 수 있을 때만 본다."""
        if not isinstance(wanted, str) or not wanted.strip():
            return row_ids
        named = {row_id: self._is_named(row_id, wanted, columns, condition) for row_id in row_ids}
        own = {row_id for row_id in row_ids if named[row_id]}
        if not own and any(self._is_named(row_id, wanted, columns, condition) for row_id in cited - row_ids):
            return {row_id for row_id in row_ids if self._may_name(row_id, wanted, columns, condition, known)}
        if own == row_ids:
            return row_ids
        values = self.selected.supply_row_values
        # 모집수는 여러 칸에서 읽으므로(recruitment_count) 그 가운데 하나라도 자기 행에 적혀 있으면 병합된 칸을 따라가지 않는다.
        fields = _RECRUITED_CELLS if name in HOUSEHOLD_COUNTS else (name,)
        written = {row_id for row_id in row_ids if any((values.get(row_id, {}).get(field) or "").strip() for field in fields)}

        def with_merged(rows: set[str]) -> set[str]:
            return rows | {self._origins.get((row_id, field)) for row_id in rows - written for field in fields} & row_ids
        if not own:
            # 표마다 이름을 다르게 적어(29B (주거약자) | 29 (A,B)) 이름의 행이 없으면 그 이름일 수 있는 행만 본다. 가리킨 행 가운데 그런 행에
            # 칸이 없어도, 칸이 적힌 표에 그런 행이 따로 있으면 다른 이름의 행을 잘못 가리킨 것이다.
            near = {row_id for row_id in row_ids if self._may_name(row_id, wanted, columns, condition, known)}
            beside = (row.id for table in self.selected.supply_tables if any(row.id in written for row in table.rows) for row in table.rows)
            return with_merged(near) if near & written or any(
                any((values.get(row_id, {}).get(field) or "").strip() for field in fields) and not self.is_header(row_id)
                and self._may_name(row_id, wanted, columns, condition, known) for row_id in beside) else row_ids
        allowed = own | {row_id for row_id in row_ids if named[row_id] is None and not self._has_column(row_id, columns)}
        for table in self.selected.supply_tables:
            at = {row.id for row in table.rows if row.id in row_ids}
            if at and own.isdisjoint(at) and not own & written and not self._named_elsewhere(table, at, wanted, columns, condition):
                allowed |= {row_id for row_id in at if self._may_name(row_id, wanted, columns, condition, known)}
        return with_merged(allowed)

    def names(self, row_id: str, owner: Unit | Entry, unit: Unit, loosely: bool = False) -> bool:
        """그 행에 적힌 단지·주택형·대상 이름이 모두 이 단위와 공급대상의 이름인지. 적히지 않은 이름은 묻지 않는다. loosely면 단지와 대상은
        그 이름을 다르게 적은 것일 수 있어도 된다."""
        condition = owner.values.get("applicationCondition") if isinstance(owner, Entry) else None
        homes = [part.name for part in unit.parts] or [unit.name]
        if all(self._is_named(row_id, home or "", _TYPE_COLUMNS, None) is False for home in homes):
            return False
        wanted = [(unit.complex_name, _COMPLEX_COLUMNS, None, set(self._types))]
        if isinstance(owner, Entry):
            labels = {key for entry in unit.entries for key in _target_keys(entry.label, entry.values.get("applicationCondition"))}
            wanted.append((owner.label, _TARGET_COLUMNS, condition, labels))

        def is_other(name: str, columns: tuple[str, ...], condition: object, known: set[str]) -> bool:
            if self._is_named(row_id, name, columns, condition) is not False:
                return False
            # 그 표에 이 단지의 줄이 따로 있으면 이름이 비슷한 줄(산북부향1차 | 경암부향)은 다르게 적은 것이 아니라 다른 단지다.
            return not loosely or not self._may_name(row_id, name, columns, condition, known) \
                or columns == _COMPLEX_COLUMNS and self._named_elsewhere(self._tables[row_id], {row_id}, name, columns, condition)
        return not any(is_other(name or "", columns, condition, known) for name, columns, condition, known in wanted)

    def adds_up_to_full_conversion(self, row_id: str, deposit: object, limit: object, cells: dict[str, str]) -> bool:
        """그 행에 '보증금 + 한도 = 최대전환 시 보증금'인 총액이 다른 칸에 적혀 있는지. 증액 줄과 감액 줄이 한 칸으로 합쳐 읽혀
        (13,000,000 19,000,000) 어느 쪽 한도인지 모를 때, 더해서 총액이 되는 쪽이 증액 한도다. 감액 한도는 빼야 총액이 된다."""
        if row_id not in self._tables or not source_cell_matches(deposit, cells, "rentalDeposit"):
            return False
        table, unit = self._tables[row_id], cells.get("convertedDepositUnit")
        row = next(cells for source, cells in zip(table.rows, table.cells) if source.id == row_id)
        own = {table.columns.get("rentalDeposit"), table.columns.get("convertedDeposit")}
        return any(numeric_cell_matches(deposit + limit, amount, "convertedDeposit", unit)
                   for column, text in enumerate(row) if column not in own
                   for amount in re.findall(r"(?<![\d,])\d{1,3}(?:,\d{3})+(?![\d,])", text or ""))

    def has_amount_under_condition(self, row_id: str, entry: Entry, name: str) -> bool:
        """그 행에 이 대상의 금액 name이 있고, 그 행의 칸(위 행에서 병합돼 내려온 칸 포함)이나 그 금액 열의 머리글이 이 대상의 신청 조건을
        적었는지"""
        value, condition = entry.values.get(name), entry.values.get("applicationCondition")
        row_values, groups = self.selected.supply_row_values, self.selected.supply_row_target_values
        if value is None or not condition or row_id not in self._tables \
                or not source_cell_matches(value, target_cells(entry.label, row_id, row_values, groups, condition), name):
            return False
        by_name, heading = applicant_groups_of(entry.label, condition, groups.get(row_id, {}))
        # 이름과 조건을 한 머리글에 적기도 한다(가군(생계·의료급여수급자 등)).
        if by_name and normalize_source_text(by_name) == normalize_source_text(f"{entry.label}({condition})"):
            heading = by_name
        # 금액 열은 조건의 한 조각만 같아도 찾지만, 근거는 머리글이 조건 전체를 적었을 때만 된다.
        elif heading and not (names_condition(heading, condition) or _names_income_range(heading, condition)):
            heading = None
        if heading and name in groups[row_id][heading]:
            return True
        table = self._tables[row_id]
        at, first = next(index for index, row in enumerate(table.rows) if row.id == row_id), _first_data_row(table)
        starts = ((table.column_span(at, column)[0], column) for column in range(len(table.cells[at])))
        return any(start >= first and names_condition(table.cells[start][column], condition) for start, column in starts)

    def written_counts(self, owner: Unit | Entry, unit: Unit) -> Iterator[dict[str, str]]:
        """이 단위나 공급대상의 주택형이 적힌 원문 줄마다의 수량 칸. 가리키지 않은 줄도 보고, 위 줄과 병합된 칸은 그 칸의 수를 읽는다."""
        for table in self.selected.supply_tables:
            for row in table.rows:
                if any(self._is_named(row.id, home, _TYPE_COLUMNS, None) for home in (unit.name, *(part.name for part in unit.parts)) if home) \
                        and self.names(row.id, owner, unit) and not self.is_header(row.id) and not self.is_total(row.id):
                    yield {name: self.selected.supply_row_values[origin][name] for name in (*_RECRUITED_CELLS, "reserveCount", "unitNumber")
                           if (origin := self._origins.get((row.id, name))) is not None}

    def is_home(self, row_id: str, unit: Unit, home: object) -> bool:
        """그 행에 이 단위의 주택형 home이 적혀 있고, 단지 이름도 적혀 있으면 이 단위의 단지인지"""
        return bool(home and self._is_named(row_id, home, _TYPE_COLUMNS, None)) \
            and self._is_named(row_id, unit.complex_name or "", _COMPLEX_COLUMNS, None) is not False

    def has_column(self, row_id: str, column: str) -> bool:
        """그 행의 표가 이 열을 읽었는지. 신청자 묶음마다 나눈 열도 본다."""
        table = self._tables[row_id]
        return column in table.columns or any(column in group.columns for group in table.applicant_groups)

    def limits_conversion(self, row_id: str) -> bool:
        """그 행의 전환보증금 열이 증액 한도인지. 한도가 아니면 전환한 뒤의 보증금 총액이다. 머리글이 없는 이어짐 표는 앞 표의 머리글을 본다."""
        table = self._tables[row_id]
        before = self.selected.supply_tables[:self.selected.supply_tables.index(table) + 1]
        titled = next((other for other in reversed(before) if other.header_found and other.columns == table.columns), None)
        if titled is None or "convertedDeposit" not in table.columns:
            return False
        headers = tables.table_column_headers(titled.cells[:_first_data_row(titled)], max(map(len, titled.cells)))
        header = headers[table.columns["convertedDeposit"]]
        return bool(tables.CONVERSION_LIMIT_HEADER.search(header) or "증액" in header)

    def names_complex(self, row_id: str) -> bool:
        return any(self._texts(row_id, column) for column in _COMPLEX_COLUMNS)

    def cells(self, row_id: str) -> dict[str, str]:
        """그 행의 칸. 위 줄과 병합된 칸은 그 칸이 적힌 줄의 값이다."""
        values = self.selected.supply_row_values
        origins = {name: self._origins.get((row_id, name)) for name in self._tables[row_id].columns}
        return {name: values[origin][name] for name, origin in origins.items() if origin is not None} \
            | {f"{name}Unit": unit for name, origin in origins.items() if origin is not None and (unit := values[origin].get(f"{name}Unit"))}

    def starts(self, row_id: str, column: str) -> bool:
        """그 칸이 위 행과 병합돼 내려온 것이 아니라 그 행에 적힌 칸인지"""
        return self._origins.get((row_id, column)) == row_id

    def is_header(self, row_id: str) -> bool:
        table = self._tables[row_id]
        return row_id in {row.id for row in table.rows[:_first_data_row(table)]}

    def is_total(self, row_id: str) -> bool:
        """합계 줄이거나 합계 아래 대상별로 나눈 줄인지"""
        cells = self.selected.supply_row_text.get(row_id, "").split("\t")
        return any(is_summary(_name_key(text)) for text in (*cells, *(text for column in _NAME_COLUMNS for text in self._texts(row_id, column))))

    def title(self, row_id: str, applicant: str | None = None) -> str:
        """그 행을 부르는 이름: 단지·주택형·대상. 아무 이름도 없으면 행 글의 앞부분이다. applicant는 여러 신청자를 적은 행에서 부를 하나다."""
        # 신청자 묶음 열의 이름(가군)도 대상 표기지만 그 줄의 대상은 아니다. 대상은 소득 구분까지 붙은 이름이라야 다른 줄과 가려진다.
        texts = [applicant or self.target(row_id) if column == "target" else found[0] for column in _NAME_COLUMNS
                 if (column != "target" or (row_id, column) in self._origins) and (found := self._texts(row_id, column))]
        return re.sub(r"\s+", " ", " ".join(dict.fromkeys(texts)) or self.selected.supply_row_text.get(row_id, "")[:40]).strip()

    def target(self, row_id: str) -> str:
        """그 행의 공급대상 이름. 소득 구분 칸이 따로 있으면 붙인 이름(청년(소득 있음))이고, 없으면 빈 문자열이다."""
        return max(self._texts(row_id, "target"), key=len, default="")

    def _has_column(self, row_id: str, columns: tuple[str, ...]) -> bool:
        table = self._tables.get(row_id)
        return table is not None and any(column in table.columns for column in columns)

    def _may_name(self, row_id: str, wanted: str, columns: tuple[str, ...], condition: object, known: set[str]) -> bool:
        """이름이 다르게 적혔거나 없는 행이 wanted의 행일 수 있는지. 합계 줄, 이 공고의 다른 단지·주택형·대상 이름이 적힌 행, 형 번호나 타입
        글자가 다른 행(26A | 36, 26A | 26.85B), 신청자 분류가 겹치지 않는 행(청년 | 고령자계층)은 아니다."""
        texts = [text for column in columns for text in self._texts(row_id, column)]
        if any(_name_key(text) in _SUMMARY_NAMES for text in texts) or _is_summary(self.selected.supply_row_text.get(row_id, "").split("\t")):
            return False
        if not texts:
            return True
        key, own = (_text_key, _target_keys(wanted, condition)) if columns == _TARGET_COLUMNS else (_name_key, [_name_key(wanted)])
        if all(key(text) in known.difference(own) for text in texts):
            return columns == _TYPE_COLUMNS and self._repeats(row_id, wanted)
        if columns == _TARGET_COLUMNS:
            groups, other = ({group for text in found for group in target_groups.groups(text.replace("계층", " "))} for found in ([wanted], texts))
            return not groups or not other or bool(groups & other)
        return columns != _TYPE_COLUMNS or any(_may_be_type(wanted, text) for text in texts)

    def _repeats(self, row_id: str, wanted: str) -> bool:
        """공급표가 26A와 26A (주거약자)로 나눈 형을 임대조건표가 구분 없이 26A | 26A로 되풀이해 적은 줄인지. 어느 줄이 어느 형인지는 적혀 있지
        않으므로, 되풀이한 줄들의 금액이 모두 같아 어느 줄로 봐도 같을 때만 그렇다."""
        plain = re.sub(r"\s*\([^)]*\)\s*$", "", wanted)
        columns, table = (*_COMPLEX_COLUMNS, *_TYPE_COLUMNS), self._tables.get(row_id)
        if plain == wanted or table is None or not self._is_named(row_id, plain, _TYPE_COLUMNS, None):
            return False
        place, values = self._place(row_id, columns), self.selected.supply_row_values
        repeated = [tuple(values[row.id].get(field) for field in AMOUNT_FIELDS) for row in table.rows
                    if any(self.starts(row.id, column) for column in _TYPE_COLUMNS) and self._place(row.id, columns) == place]
        return len(repeated) > 1 and len(set(repeated)) == 1

    def _named_elsewhere(self, table: tables.SupplyTable, row_ids: set[str], wanted: str, columns: tuple[str, ...], condition: object) -> bool:
        """가리킨 행(row_ids)이 있는 표에 그 이름의 행이 따로 있는지. 주택형은 같은 단지, 대상은 같은 단지·주택형의 행에서만 찾는다."""
        outer = {_COMPLEX_COLUMNS: (), _TYPE_COLUMNS: _COMPLEX_COLUMNS, _TARGET_COLUMNS: (*_COMPLEX_COLUMNS, *_TYPE_COLUMNS)}[columns]
        places = {self._place(row_id, outer) for row_id in row_ids}
        return any(self._place(row.id, outer) in places and self._is_named(row.id, wanted, columns, condition) for row in table.rows)

    def _place(self, row_id: str, columns: tuple[str, ...]) -> tuple[str, ...]:
        return tuple(_name_key(text) for column in columns for text in self._texts(row_id, column))

    def _is_named(self, row_id: str, wanted: str, columns: tuple[str, ...], condition: object) -> bool | None:
        """그 행에 적힌 이름이 wanted인지. 행에 이름이 없으면 None이다."""
        texts = {column: self._texts(row_id, column) for column in columns}
        if not any(texts.values()):
            return None
        key = (wanted, condition if isinstance(condition, str) else None, columns, *map(tuple, texts.values()))
        if key not in self._matched:
            self._matched[key] = any(matching_text(wanted, found, column, condition) is not None for column, found in texts.items())
        return self._matched[key]

    def _texts(self, row_id: str, column: str) -> list[str]:
        """그 행의 이름 표기들. 칸마다 그 칸이 적힌 행에서 읽는다. 대상 칸(청년)이 병합돼도 소득 구분 칸은 행마다 다르다."""
        if (row_id, column) not in self._names:
            values = self.selected.supply_row_values
            cells = {name: values[origin][name] for name in _NAMING_CELLS if (origin := self._origins.get((row_id, name))) is not None}
            if column == "target" and self._is_above(self._origins.get((row_id, "targetDetail")), self._origins.get((row_id, "target"))):
                del cells["targetDetail"]  # 윗줄 대상의 소득 구분이 병합된 칸으로 읽혀 내려온 것이다.
            texts = source_texts(column, [row_id], {row_id: cells}, self.selected.supply_row_target_values)
            if column in _TYPE_COLUMNS:  # 여러 형을 한 칸에 적은 행(26A1 26B)은 그 형들의 행이다.
                texts += [name for text in texts if _LISTED_TYPES.fullmatch(text.strip()) for name in re.split(r"[\s,/]+", text.strip())]
            if column in _COMPLEX_COLUMNS and not self._has_column(row_id, _COMPLEX_COLUMNS):
                # 주택형 열에 단지명을 적은 표(전주 평화 1단지)는 그 칸이 단지 이름이다.
                texts = texts or [text for text in self._texts(row_id, "housingType") if _name_key(text) in self._types] \
                    or self._under_heading(row_id)
            self._names[row_id, column] = texts
        return self._names[row_id, column]

    def _is_above(self, row_id: str | None, other: str | None) -> bool:
        """같은 표에서 row_id가 other보다 위의 행인지"""
        table = self._tables.get(row_id)
        if table is None or table is not self._tables.get(other):
            return False
        order = [row.id for row in table.rows]
        return order.index(row_id) < order.index(other)

    def _under_heading(self, row_id: str) -> list[str]:
        """단지명 열이 없는 표의 행에 표 위 제목이 말하는 단지 이름. 여러 블록이 함께 쓰는 임대조건표가 마지막 블록 아래 있기도 해, 그 단지에
        이 행의 주택형이 없으면 제목이 말하는 단지가 아니다."""
        types = [text for column in _TYPE_COLUMNS for text in self._texts(row_id, column)]
        return [name for name in self.headings.nearest(row_id)
                if not types or not (known := self._types.get(name)) or any(_may_be_type(own, text) for own in known for text in types)]


def _cell_origins(selected: pages.PromptPages, complexes: set[str]) -> dict[tuple[str, str], str]:
    """행·열마다 그 행의 이름이나 수치가 적힌 행. 세로로 병합된 칸은 병합이 시작된 행이다. 열이 같은 앞쪽 표에서 이어진 표의 첫 행들은 빈 이름 칸이
    앞 표의 마지막 이름을 잇고(_carries), 그 밖의 빈 칸과 합계 줄은 무엇인지 알 수 없어 넣지 않는다. complexes는 이 공고의 단지 이름이다."""
    origins = {(row_id, column): row_id for row_id, cells in selected.supply_row_values.items()
               for column, cell in cells.items() if (cell or "").strip()}
    previous = None
    for table in selected.supply_tables:
        first = _first_data_row(table)
        continued = previous is not None and previous.columns == table.columns and previous.page + 1 == table.page
        columns = recruitment_cells(table, table.columns)
        # 이어받을지는 바깥 이름부터 정한다.
        for column in sorted(columns, key=lambda name: _NAME_COLUMNS.index(name) if name in _NAME_COLUMNS else len(_NAME_COLUMNS)):
            carried = next((origins[row.id, column] for row in reversed(previous.rows) if (row.id, column) in origins), None) \
                if continued and column in _CARRIED_WITHIN else None
            for index, row in enumerate(table.rows[first:], first):
                start = table.column_span(index, columns[column])[0]
                if start < first:  # 머리글 칸과 병합된 것으로 읽힌 칸에는 머리글 글자(단지명)가 채워져 있다.
                    origins.pop((row.id, column), None)
                origin = origins.get((row.id, column)) or (origins.get((table.rows[start].id, column)) if start >= first else None)
                if origin is not None:
                    carried = None
                elif carried is not None and not _is_summary(table.cells[index]) \
                        and _carries(row.id, column, carried, origins, selected.supply_row_values, complexes):
                    origin = carried
                if origin is not None:
                    origins[row.id, column] = origin
        previous = table
    return origins


def _carries(row_id: str, column: str, carried: str, origins: dict[tuple[str, str], str], values: dict[str, dict[str, str]],
             complexes: set[str]) -> bool:
    """쪽을 넘어 이어진 표의 빈 칸이 앞 표의 마지막 칸(carried 행)을 잇는지. 바깥 이름(단지, 주택형)이 다르면 다른 집이라 잇지 않는다.
    단지명이 쪽을 넘어 갈라지기도 한다(용인 | 영덕). 면적은 비슷한 형(26A1 다음의 26A1-1)만 잇는다."""
    def written(row: str, name: str) -> str:
        return values[origins[row, name]][name] if (row, name) in origins else ""
    for name in _CARRIED_WITHIN[column]:
        before, own = _name_key(written(carried, name)), _name_key(written(row_id, name))
        if before != own and before + own not in complexes:
            return False
    return column not in AREA_FIELDS or _may_be_type(written(row_id, "housingType"), written(carried, "housingType"))


def _first_data_row(table: tables.SupplyTable) -> int:
    """머리글 다음 첫 행. 수량·면적·금액 칸이 숫자나 줄표로 시작하는 첫 행이다(범위로 적은 금액, 3호도 데이터다). 없으면 가리지 못해 처음부터다."""
    columns = [table.columns[name] for name in {*_RECRUITED_CELLS, *_ENTRY_NUMBERS, *_UNIT_NUMBERS} & table.columns.keys()]
    return next((index for index, row in enumerate(table.cells)
                 if any(column < len(row) and re.match(r"\s*[\d-]", row[column] or "") for column in columns)), 0)


def _is_summary(cells) -> bool:
    return any(_name_key(cell) in _SUMMARY_NAMES for cell in cells)


def _name_key(name: object) -> str:
    return normalize_source_text(name) if isinstance(name, str) else ""


def _own_types(unit: Unit) -> set[str]:
    return {_name_key(unit.name), *(_name_key(part.name) for part in unit.parts)}


def _may_be_type(wanted: str, text: str) -> bool:
    """표마다 다르게 적은 같은 주택형(26A | 26, 26A | 26.97A)일 수 있는지. 여러 형을 묶어 적은 칸(29 (A,B))은 형 번호만 본다."""
    numbers = [re.match(r"\s*(\d+)", name) for name in (wanted, text)]
    if not all(numbers):
        return True
    if abs(int(numbers[0][1]) - int(numbers[1][1])) > 1:
        return False
    letters = [found[1].upper() if (found := _ONE_TYPE.fullmatch(name)) else "" for name in (wanted, text)]
    return letters[0].startswith(letters[1]) or letters[1].startswith(letters[0])


@dataclass(frozen=True)
class Headings:
    """단지명 열 없이 블록 제목(■ 광주선운2 A-1블록) 아래 표를 둔 공고의 단지명 대조. above는 행 ID → 같은 쪽에서 그 표 위에
    있는 글, names는 대조할 단지명 후보(초안의 단지명)다."""

    above: dict[str, str]
    names: tuple[str, ...]
    # 표 위 글들에서 찾히는 서로 다른 후보가 둘 이상인지. 후보가 하나뿐이면(모든 행에 한 블록 이름을 붙인 초안) 가장
    # 가까운지 가릴 수 없어 대조하지 않는다. 같은 블록의 두 표기
    # (A-1블록 ⊂ 광주선운2 A-1블록)는 하나로 센다.
    usable: bool = field(init=False, default=False)

    def __post_init__(self):
        texts = {normalize_source_text(text) for text in self.above.values()}
        found = {candidate for candidate in {normalize_source_text(item) for item in self.names} - {""}
                 if any(candidate in text for text in texts)}
        distinct = {candidate for candidate in found if not any(candidate != other and candidate in other for other in found)}
        object.__setattr__(self, "usable", len(distinct) > 1)

    def confirms(self, name: object, row_ids, row_values: dict[str, dict[str, str]]) -> bool:
        """단지명 칸이 없는 행의 단지명이 행 ID 표 위의 가장 가까운 단지명인지. 단지명 칸이 있는 행은 칸과 대조하므로 아니다."""
        if not self.usable or not isinstance(name, str) or not name.strip() \
                or source_texts("complexName", row_ids, row_values):
            return False
        return any(nearest_heading(name, self.above.get(row_id, ""), self.names) for row_id in row_ids)

    def nearest(self, row_id: str) -> list[str]:
        """그 행의 표에 가장 가까운 제목의 단지명 후보. 같은 블록의 두 표기(A-1블록 | 광주선운2 A-1블록)는 함께 돌려준다."""
        ends = _heading_ends(self.above.get(row_id, ""), self.names) if self.usable else {}
        return [name for name, end in ends.items() if end == max(ends.values())]


def nearest_heading(name: str, heading: str, names) -> bool:
    """표 위 글(heading)에서 name이 후보 단지명 가운데 표에 가장 가깝게(가장 늦게) 끝나는지. 끝이 같으면 긴 이름이다.
    A-3블록 표의 행에 위쪽 A-1블록 이름을 붙인 값, 블록 제목 안에 들어 있는 지구명(광주선운2)만 낸 값은 받지 않는다."""
    ends = _heading_ends(heading, (*names, name))
    own = normalize_source_text(name)
    return own in ends and max(ends, key=lambda candidate: (ends[candidate], len(candidate))) == own


def _heading_ends(heading: str, names) -> dict[str, int]:
    """표 위 글에서 후보 단지명마다 마지막으로 끝나는 자리"""
    text = normalize_source_text(heading)
    candidates = {normalize_source_text(item) for item in names if isinstance(item, str)} - {""}
    return {candidate: at + len(candidate) for candidate in candidates if (at := text.rfind(candidate)) >= 0}


def normalize_source_text(value: str) -> str:
    value = value.replace("「", "").replace("」", "")
    return re.sub(r"[\s,，、․·‧ㆍ]+", "", value)


def matching_text(candidate: str, cells: list[str], field: str, condition: object = None) -> str | None:
    """표기(candidate)와 같은 원문 칸 표기. 공백·쉼표·가운뎃점 차이는 무시한다. 공급대상은 소득 유무 표기(소득無·소득 없음)도
    하나로 맞춰 비교하고(canonical_target), 쉼표로 여러 대상을 나열한 칸(대학생, 청년(소득無))이면 괄호 밖 쉼표로 나눈 이름 하나와도
    맞댄다. 없으면 None이다.
    소득 유무로 보증금이 나뉘면 대상이 둘이다(사용자 결정). 그래서 가리킨 칸에 소득 구분을 붙여 적은 이름은, 나열 칸을 나눈 조각에
    소득 구분 없이 적혔으면(공급표 '대학생, 청년, 주거급여 수급자'의 청년) 근거로 쓰지 않는다. 소득으로 나뉘지 않는 이름(대학생)은 쓴다.
    공급 단계는 소득 구간을 이름 대신 신청 조건(condition: 소득無)에 적는다. 이름에 소득 구분이 없고 조건이 소득 구분이면
    이름과 조건을 합친 이름(청년(소득有))으로도 맞대고, 그때는 원문 칸의 이름을 돌려준다."""
    if field != "target":
        wanted = normalize_source_text(candidate)
        return next((cell for cell in cells if normalize_source_text(cell) == wanted), None)
    listed = [part for cell in cells for part in listed_targets(cell)[1:]]
    split = {_text_key(_INCOME.match(name)["base"]) for cell in cells for name in applicants(cell) if _has_income(name)}
    parts = [*cells, *(part for part in listed if _has_income(part) or _text_key(part) not in split)]
    for key in _target_keys(candidate, condition):
        found = next((part for part in parts if part.strip() and _text_key(part) == key), None)
        if found is not None:
            return found
    return None


def _target_keys(label: str, condition: object) -> list[str]:
    """대상 이름을 대조할 열쇠. 소득 구간을 신청 조건에 적은 대상은 소득 구분이 붙은 이름이 먼저다. 통째 칸 '청년'이 함께 있어도 그 대상은
    청년(소득有)이다."""
    mark = _INCOME.match(condition.strip()) if isinstance(condition, str) and not _has_income(label) else None
    return [*([_text_key(f"{label}(소득{mark['mark']})")] if mark else []), _text_key(label)]


def listed_targets(cell: str) -> list[str]:
    """괄호 밖 쉼표로 나눈 대상 이름들(첫 값은 칸 전체). 괄호 안 쉼표(가군(생계·의료급여 수급자, 국가유공자 등))는 나누지 않는다."""
    parts, depth, current = [], 0, ""
    for char in cell:
        if char in "([":
            depth += 1
        elif char in ")]":
            depth = max(depth - 1, 0)
        if char in ",，、" and depth == 0:
            parts.append(current.strip())
            current = ""
        else:
            current += char
    parts.append(current.strip())
    return [cell, *parts] if len(parts) > 1 else [cell]


def applicants(label: str) -> list[str]:
    """한 칸에 함께 적은 신청자들(대학생·청년(소득無)). 소득 구분은 바로 앞 이름에만 붙는다. 가운뎃점은 나눈 이름이 저마다 신청자일 때만
    나눈다(생계·의료급여 수급자)."""
    found = []
    for part in listed_targets(canonical_target(label))[1:] or [canonical_target(label)]:
        names = part.split("·")
        found += names if all(map(classified, names)) else [part]
    return found


def classified(name: str) -> list[str]:
    """신청자 이름 하나의 분류. 칸이 좁아 글자 사이를 띄운 이름(청 년)도 읽는다."""
    return target_groups.groups(name) or target_groups.groups(re.sub(r"\s+", "", name))


def _has_income(name: str) -> bool:
    return bool(_INCOME.match(canonical_target(name)))


def _text_key(value: str) -> str:
    return normalize_source_text(canonical_target(value))


def _is_among(value: object, cells: dict[str, str], field: str, deposit: object) -> bool:
    """여러 금액이 한 칸으로 읽힌 칸에 그 금액이 그대로 적혀 있는지. 증액 줄과 감액 줄의 한도가 한 칸으로 합쳐 읽히면(13,000,000 19,000,000)
    어느 줄의 금액인지 몰라 확인된 값은 아니지만, 그 칸에 적힌 한도라 비우지 않는다. 감액으로 적힌 금액과, 그 칸의 다른 금액에
    보증금(deposit)을 더한 전환 뒤의 총액은 한도가 아니다."""
    cell, unit, amount = cells.get(field, ""), cells.get(f"{field}Unit"), r"(?<![\d,])\d{1,3}(?:,\d{3})+(?![\d,])"
    if field == "convertedDeposit" and isinstance(deposit, (int, float)) and isinstance(value, (int, float)) \
            and any(numeric_cell_matches(value - deposit, limit, field, unit) for limit in re.findall(amount, cell)):
        return False
    increases = re.sub(rf"(?:[{tables.MINUS}]\s*\)?\s*|감액\D*)\d[\d,]*", " ", cell)
    return any(numeric_cell_matches(value, written, field, unit) for written in re.findall(amount, increases))


def numeric_cell_matches(value: object, cell: str, field: str, unit: str | None = None) -> bool:
    if not isinstance(cell, str) or not isinstance(value, (int, float)) or isinstance(value, bool):
        return False
    try:
        expected = Decimal(str(value))
    except InvalidOperation:
        return False
    cell = tables.type_area_cell(cell, field)
    try:
        actual = Decimal(re.sub(r"[^\d.-]", "", cell).replace(",", ""))
    except InvalidOperation:
        return False
    scale = 1
    if field in ("rentalDeposit", "monthlyRent", "convertedDeposit"):
        unit = unit or ("만원" if "만원" in cell else "천원" if "천원" in cell else "원")
        scale = {"천원": 1000, "만원": 10000}.get(unit, 1)
    return actual * scale == expected


HOUSEHOLD_COUNTS = ("totalSupplyHouseholdCount", "supplyHouseholdCount")


def source_cell_matches(value: object, cells: dict[str, str], field: str) -> bool:
    """수치가 한 원문 행의 같은 의미 칸과 같은지 본다. 모집수(공급행 totalSupplyHouseholdCount, 대상 supplyHouseholdCount)는
    이번 공고의 입주자(당첨자) 수이고 예비자는 넣지 않는다(사용자 결정). 표의 모집호수 칸이나 그 행의 모집수(recruitment_count)와
    같으면 확인된 값이다. 예비자 칸이 있는 행의 모집호수 칸은 당첨자·예비자를 합한 '계'라 모집수가 아니다. 예비자 수는 reserveCount다."""
    if field not in HOUSEHOLD_COUNTS:
        return numeric_cell_matches(value, cells.get(field, ""), field, cells.get(f"{field}Unit"))
    candidates = [] if cells.get("reserveCount") else [cells.get("totalSupplyHouseholdCount", "")]
    recruited = recruitment_count(cells)
    if recruited is not None:
        candidates.append(str(recruited))
    return any(numeric_cell_matches(value, cell, field) for cell in candidates)


def adds_reserve(value: object, cells: dict[str, str]) -> bool:
    """모집수로 낸 수가 그 행의 모집수에 예비자를 더한 '계'인지. 모집수에 예비자를 넣지 않는다는 사용자 결정과 어긋나는 것이
    원문 칸으로 드러나는 값이라, 확인하지 못한 다른 값과 달리 남기지 않는다."""
    recruited, reserve = recruitment_count(cells), count_cell(cells.get("reserveCount"))
    if recruited is None and count_or_dash(cells.get("supplyHouseholdCount")) == 0:
        recruited = 0  # 모집호수 칸이 '-'이면 예비자만 뽑는 줄이다(SH 제52차 장기전세: 계 4 | 모집 호수 - | 예비 4).
    return recruited is not None and bool(reserve) and value == recruited + reserve


def reserve_only_table(table: "tables.SupplyTable") -> bool:
    """예비자만 모집하는 표인지. 입주자 열 없이 '금회 모집 예비자'만 적은 표와, 입주자 열이 있지만 모든 행이 0이나 '-'인 표
    (다산진건 데시앙: 모집호수 계 13 = 입주자 0 + 예비자 13)다. 모집 열을 읽지 못한 표(공급호수 등)에서 예비자 수만 모집수로
    잡지 않게, 입주자 열이 없으면 다른 수량 열이 없고 예비자 열 머리글에 '모집'이 있을 때만 그렇게 본다."""
    if "reserveCount" not in table.columns:
        # 예비자 수를 대상별 열로만 나눈 표(예비입주자 모집호수 > 일반 | 고령자)
        split = {field for row in table.rows for cells in row.target_values.values() for field in _TARGET_COUNTS if field in cells}
        return split == {"reserveCount"} and not any(field in table.columns for field in tables.COUNT_COLUMNS)
    rows = [row.values for row in table.rows]
    if "supplyHouseholdCount" in table.columns:
        # 머리글 행('입주자')은 수가 아니라 세지 않는다.
        winners = [count for cells in rows if (count := count_or_dash(cells.get("supplyHouseholdCount"))) is not None]
        return bool(winners) and all(count == 0 for count in winners) \
            and any((count_cell(cells.get("reserveCount")) or 0) > 0 for cells in rows)
    if any(field in table.columns for field in tables.COUNT_COLUMNS if field != "reserveCount"):
        return False
    return table.recruits_reserve


def recruitment_cells[T](table: "tables.SupplyTable", by_field: dict[str, T]) -> dict[str, T]:
    """칸 이름별 값(행의 칸이나 열 번호)에서 모집수를 읽을 칸을 바로잡는다. 예비자만 모집하는 표는 이번에 뽑는 예비자 수가 모집수라
    (사용자 결정), 입주자 칸(0)과 계를 빼고 예비자 칸을 모집수 칸으로도 둔다. 다른 표는 그대로다."""
    if not reserve_only_table(table):
        return by_field
    others = {name: value for name, value in by_field.items() if name not in _RECRUITED_CELLS}
    return {**others, "supplyHouseholdCount": by_field["reserveCount"]} if "reserveCount" in by_field else others


def recruitment_count(cells: dict[str, str]) -> int | None:
    """한 원문 행의 이번 공고 모집수: 입주자(당첨자) 수다. 예비자는 넣지 않는다(사용자 결정, source_cell_matches와 같은 규칙).
    같은 행에 예비자 칸이 없으면 모집호수 칸이 먼저다(주택형 줄의 계가 대상별 당첨자 칸의 합인 표). 예비자 칸이 있으면 그 모집호수
    칸은 당첨자·예비자를 합한 '계'라(하위 열 없는 모집호수는 tables가 당첨자 열로 둔다) 당첨자 칸을 쓰고, 당첨자 칸이 없으면 계에서
    예비자 수를 뺀다. 공급호수를 우선·일반 공급으로 나눈 표는 두 칸의 합이다. 한 칸이라도 비었거나 병합으로 위 행에서 내려왔으면 정하지 않는다.
    예비자만 모집하는 표는 recruitment_cells로 바로잡은 칸을 넘긴다."""
    total = count_cell(cells.get("totalSupplyHouseholdCount"))
    winners = count_cell(cells.get("supplyHouseholdCount"))
    reserve = count_cell(cells.get("reserveCount"))
    if total is not None and reserve is None:
        return total
    if winners is not None:
        return winners
    if total is not None:
        return total - reserve if total >= reserve else None
    priority, general = count_or_dash(cells.get("priorityCount")), count_or_dash(cells.get("generalCount"))
    return None if priority is None or general is None else priority + general


def count_or_dash(value: object) -> int | None:
    """수량 칸의 정수. '-'만 적힌 칸은 0이다(그 묶음에 배정한 호수가 없음)."""
    if isinstance(value, str) and re.fullmatch(r"\s*[-－–]\s*", value):
        return 0
    return count_cell(value)


def count_cell(value: object) -> int | None:
    """수량 칸의 정수. 숫자만(쉼표 허용) 적힌 칸이 아니면 None이다."""
    if not isinstance(value, str) or not re.fullmatch(r"\s*\d[\d,]*\s*", value):
        return None
    return int(value.replace(",", "").strip())


def source_texts(field: str, row_ids, row_values: dict[str, dict[str, str]],
                 target_values: dict[str, dict[str, dict[str, str]]] | None = None) -> list[str]:
    """행 ID들의 같은 의미 원문 칸. 공급대상 머리글 아래 세부 구분 칸(소득 있음·없음)이 따로 있으면
    공급대상은 둘을 합친 이름(청년(소득 없음))이다. 금액 열을 나눈 신청자 묶음 머리글(가군(생계·의료급여수급자 등))도
    공급대상 이름이고, 괄호 설명을 뺀 이름(가군)으로도 쓴다.
    주택형(신청형)과 주택타입 열이 따로 있는 표에서 행 ID들이 주택타입 하나만 가리키면 그 주택타입(84B)도 주택형 표기다.
    공급행을 주택타입마다 나눠 뽑은 경우다(supply_assembly가 행 단위에 맞는 열을 고른다)."""
    values = [row_values.get(row_id, {}).get(field) for row_id in row_ids]
    texts = [value for value in values if isinstance(value, str) and value.strip()]
    if field == "housingType":
        house_types = {row_values.get(row_id, {}).get("houseType") for row_id in row_ids} - {None}
        house_types = {value for value in house_types if value.strip()}
        if len({normalize_source_text(value) for value in house_types}) == 1:
            texts += sorted(house_types)
    if field == "target":
        details = [row_values.get(row_id, {}).get("targetDetail") for row_id in row_ids]
        # '공급형 | 주택형' 표의 공급형 칸 괄호 구분(55 (주거약자용))은 그 행 공급대상의 구분이다(supply_grouping).
        details += [tables.supply_type_qualifier(row_values.get(row_id, {}).get("supplyType")) for row_id in row_ids]
        texts += [f"{text}({detail})" for text in list(texts) for detail in details if detail]
        # 모집호수를 대상별 열로 나눈 행에서 '-'나 0인 대상은 그 행이 모집하는 대상이 아니다.
        texts += [name for row_id in row_ids for label, cells in (target_values or {}).get(row_id, {}).items()
                  if not cells or any(key not in _TARGET_COUNTS or count_or_dash(cell) != 0 for key, cell in cells.items())
                  for name in _group_names(label)]
    return list(dict.fromkeys(texts))


def target_cells(target: object, row_id: str, row_values: dict[str, dict[str, str]],
                 target_values: dict[str, dict[str, dict[str, str]]] | None, condition: object = None) -> dict[str, str]:
    """대상과 대조할 행의 원문 칸. 대상 이름이 그 행의 신청자 묶음 이름이면 묶음 열의 금액 칸을 행 칸 위에 둔다.
    대상을 다른 열로 나누고 금액 묶음은 신청 조건에 적은 대상(SH 영구임대: 일반·무장애 고령자 × '생계·의료급여 수급자 등')은
    조건으로 찾는다. 조건은 쉼표로 여럿 적기도 한다(고령, 일반 등). 조건이 묶음을 더 좁히므로 이름보다 먼저 본다."""
    cells = row_values.get(row_id, {})
    row_groups = (target_values or {}).get(row_id, {})
    by_name, by_condition = applicant_groups_of(target, condition, row_groups)
    # 이름으로 찾은 칸(열 머리글로 나눈 대상의 모집수) 위에 조건으로 찾은 칸(그 대상의 금액)을 둔다.
    # 모집호수를 대상별 열로 나눈 행의 모집호수 칸은 대상들의 합이라, 자기 열을 찾지 못한 대상의 수로도 보지 않는다.
    split = {name for group in row_groups.values() for name in _TARGET_COUNTS if name in group}
    if isinstance(target, str) and normalize_source_text(target) not in ("", "전체"):
        split |= {TOTAL} if "supplyHouseholdCount" in split else set()
        cells = {name: value for name, value in cells.items() if name not in split}
    return {**cells, **row_groups.get(by_name, {}), **row_groups.get(by_condition, {})}


def applicant_groups_of(target: object, condition: object, row_groups: dict[str, dict[str, str]]) -> tuple[str | None, str | None]:
    """신청자 묶음들 가운데 대상 이름이 가리키는 것과 신청 조건이 가리키는 것"""
    conditions = [condition, *condition.split(",")] if isinstance(condition, str) else []
    by_name = named_group(target, row_groups)
    by_condition = next((label for name in conditions if (label := named_group(name, row_groups))), None)
    if by_condition is None and not row_groups.get(by_name, {}).keys() & set(AMOUNT_FIELDS) and isinstance(condition, str) \
            and (wanted := _bounds(condition)):
        own = ("", normalize_source_text(target) if isinstance(target, str) else "")
        same = [label for label in row_groups if _bounds(label) == wanted and _INCOME_WORDS.sub("", normalize_source_text(label)) in own]
        by_condition = same[0] if len(same) == 1 else None
    return by_name, by_condition


# 소득 구간 머리글에 쓰는 말. 이 말을 빼고 남는 글자(청년)가 있으면 그 신청자만의 금액 묶음이다.
_INCOME_WORDS = re.compile(r"도시근로자|가구원수별|가구당|월평균|소득|자산|자동차|기준|금액|충족|세대|가구|및|이하|초과|미만|이상|[\d%~∼\-·,.()\[\]]")


def _bounds(text: str) -> list[tuple[str, str]]:
    """소득 구간 표기의 경계(50% 초과, 100% 이하). 모델은 머리글 '소득 50% 초과 ~ 소득 100% 이하'를 '50% 초과 ~ 100% 이하'로 줄여
    적기도 해, 글자가 달라도 경계가 모두 같으면 같은 구간이다."""
    return re.findall(r"(\d+)%?(이하|초과|미만|이상)", normalize_source_text(text))


def named_group(name: object, labels) -> str | None:
    """신청자 묶음 표기들 가운데 이 이름이 가리키는 것. 표기가 같은 묶음이 먼저고, 괄호 설명을 뺀 이름(가군)은 그런 묶음이 하나뿐일
    때만 쓴다(일반 | 일반(주거약자)의 '일반'은 앞 묶음이다)."""
    if not isinstance(name, str) or not (wanted := normalize_source_text(name)):
        return None
    found = [label for label in labels if normalize_source_text(label) == wanted] \
        or [label for label in labels if wanted in map(normalize_source_text, _group_names(label))]
    return found[0] if len(found) == 1 else None


def _group_names(label: str) -> list[str]:
    short = "일반" if normalize_source_text(label) == "일반공급" else re.sub(r"\s*\(.*\)\s*$", "", label)
    return [label, short] if short else [label]


_INCOME = re.compile(r"^(?P<base>.*?)[\s(]*소득\s*\(?\s*(?P<mark>無|有|없음|있음|무|유|×|✕|[xX]|○|◯|[oO])\s*\)?\s*\)?$")
_INCOME_NONE = {"無", "없음", "무", "×", "✕", "x", "X"}


def names_condition(text: str | None, condition: str) -> bool:
    """원문 칸이 이 신청 조건을 적은 칸인지. 소득 유무는 표기(소득無·소득(×))가 달라도 같은 말이고, 모델은 소득 구간 칸(1구간)을
    '소득 1구간'으로 적기도 한다. 그 밖에는 띄어쓰기만 달라야 한다."""
    if not text or not text.strip():
        return False
    written, wanted = _INCOME.match(text.strip()), _INCOME.match(condition.strip())
    if written or wanted:
        return bool(written and wanted) and (written["mark"] in _INCOME_NONE) == (wanted["mark"] in _INCOME_NONE)
    return normalize_source_text(text).removeprefix("소득") == normalize_source_text(condition).removeprefix("소득")


def _names_income_range(text: str, condition: str) -> bool:
    """머리글(소득 50% 초과 ~ 소득 100% 이하)을 줄여 적은 소득 구간 조건(50% 초과 ~ 100% 이하)인지. 조건에 자산이나 나이처럼 머리글에 없는
    말이 더 있으면 아니다."""
    added = re.search(r"자산|자동차|금액", condition) or _INCOME_WORDS.sub("", normalize_source_text(condition))
    return not added and bool(_bounds(condition)) and _bounds(condition) == _bounds(text)


def canonical_target(name: str) -> str:
    """소득 유무로 나눈 공급대상 이름을 `청년(소득 없음)`·`청년(소득 있음)`으로 맞춘다(사용자 결정: 소득 유무로 나뉘면 대상이 둘).
    공고마다 소득無·소득(×)·소득 X처럼 달라 단지에 쌓이는 대상 이름이 갈리기 때문이다. 다른 이름은 그대로 둔다."""
    # 가운뎃점은 공고마다 다른 문자(·․‧・･ㆍ)와 띄어쓰기로 적어(신혼부부․ 한부모가족) 붙여 쓴 ·로 맞춘다.
    name = re.sub(r"\s*[·․‧・･ㆍ]\s*", "·", name.strip())
    # 영구임대 대상 표기도 공고마다 「가」군·가군으로 달라 낫표를 뗀다.
    name = re.sub(r"[「」『』]", "", name)
    match = _INCOME.match(name)
    if not match:
        return name
    label = "소득 없음" if match["mark"] in _INCOME_NONE else "소득 있음"
    base = match["base"].strip()
    return f"{base}({label})" if base else label
