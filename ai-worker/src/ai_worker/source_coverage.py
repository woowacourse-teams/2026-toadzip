"""원문 표에는 모집 줄이나 신청자 열이 있는데 추출 결과에는 없는 것을 찾아 관리자에게 알린다.

원문 대조(source_check)는 결과에 실린 값만 보므로, 모델이 단지의 주택형이나 공급대상을 통째로 빠뜨리면 아무 표시가 남지 않는다.
다른 단지에 같은 주택형이 있으면 주택형 누락 경고(checks.missing_housing_types)에도 걸리지 않는다. 값은 채우지 않고 경고만 낸다.
"""

import re
from collections.abc import Iterable

from ai_worker import pages, tables
from ai_worker.checks import PdfDefect
from ai_worker.source_check import NamedRows, applicant_groups_of, applicants, classified, count_cell, recruits, source_cell_matches
from ai_worker.supply_sheet import AMOUNT_FIELDS, TOTAL, Entry, Finding, Unit

_COUNTS = ("supplyHouseholdCount", "reserveCount")
# 경고 하나에 적는 줄 수. 한 쪽이 통째로 빠지면 수십 줄이라 앞의 것만 적는다.
_SHOWN = 10


def unread_rows(units: list[Unit], cited: dict[Unit | Entry, set[str]], findings: Iterable[Finding], named_rows: NamedRows) -> list[str]:
    """결과에 없는 원문 줄의 경고. 쪽마다 하나다. cited는 단위·대상이 가리킨 원문 행, findings는 이미 미확인으로 알린 값이다.
    단위가 하나도 가리키지 않은 표는 모집수와 보증금이 함께 적힌 표와, 가리킨 표와 열 구성이 같은 표만 본다. 지난 모집의 당락점수나
    같은 금액을 다시 적은 표에도 모집호수·보증금 열 가운데 하나가 있다."""
    selected = named_rows.selected
    owners = [(unit, owner) for unit in units for owner in unit.entries or [unit]]
    pointed = set().union(*cited.values())
    told = {(finding.owner, finding.field) for finding in findings}
    missing: dict[int, list[str]] = {}
    for table in selected.supply_tables:
        values = {row.id: _own_values(row.id, named_rows) for row in table.rows
                  if not named_rows.is_header(row.id) and not named_rows.is_total(row.id)}
        if pointed.isdisjoint(values) and not any(counted and priced for counted, priced in values.values()) and not _repeats(table, selected, pointed):
            continue
        for row_id, (counted, priced) in values.items():
            if not counted and not priced:
                continue
            readers = [(unit, owner) for unit, owner in owners if named_rows.names(row_id, owner, unit)] \
                or [(unit, owner) for unit, owner in owners if _reads(row_id, unit, owner, cited, named_rows, counted)]
            groups = selected.supply_row_target_values.get(row_id, {})
            if not readers:
                unread = [named_rows.title(row_id)]
            elif groups:
                unread = [f"{named_rows.title(row_id)} {group}" for group in _unread_groups(groups, [owner for _, owner in readers])]
            else:
                left = _left_out(row_id, list(dict.fromkeys(unit for unit, _ in readers)), told, named_rows)
                unread = [named_rows.title(row_id, applicant) for applicant in left]
            missing.setdefault(table.page, []).extend(unread)
    return [PdfDefect(_warning(page, list(dict.fromkeys(titles)))) for page, titles in missing.items() if titles]


def _repeats(table: tables.SupplyTable, selected: pages.PromptPages, pointed: set[str]) -> bool:
    """단위가 가리킨 표와 열 구성이 같은 표인지. 단지마다 모집수 표와 임대조건표를 따로 적는 공고(LH 7번)에서 단지 하나를 통째로 빠뜨리면
    그 단지의 표를 아무도 가리키지 않는다. 앞 표의 열을 물려받은 표(자격 표)는 스스로 공급표라고 말하지 않는다."""
    return table.header_found and any(other.columns.keys() == table.columns.keys() and not pointed.isdisjoint(row.id for row in other.rows)
                                      for other in selected.supply_tables)


def _own_values(row_id: str, named_rows: NamedRows) -> tuple[bool, bool]:
    """그 행에서 시작하는 칸(위에서 병합돼 내려온 칸이 아닌)에 모집수·예비자 수나 보증금이 있는지"""
    cells = _own_cells(row_id, named_rows)
    groups = named_rows.selected.supply_row_target_values.get(row_id, {}).values()
    counted = recruits(cells) or bool(count_cell(cells.get("reserveCount"))) or any(count_cell(group.get(name)) for group in groups for name in _COUNTS)
    return counted, any(re.search(r"\d", group.get("rentalDeposit") or "") for group in (cells, *groups))


def _own_cells(row_id: str, named_rows: NamedRows) -> dict[str, str]:
    return {name: value for name, value in named_rows.selected.supply_row_values.get(row_id, {}).items()
            if name.endswith("Unit") or named_rows.starts(row_id, name)}


def _reads(row_id: str, unit: Unit, owner: Unit | Entry, cited: dict[Unit | Entry, set[str]], named_rows: NamedRows, counted: bool) -> bool:
    """이름이 다르게 적힌 행이어도 이 단위·대상이 가리켜 값을 읽었는지. 모집수가 있는 행은 모집수를 읽었어야 한다(대상들이 함께 쓰는
    금액만 읽으면 그 줄의 대상이 빠진 것이다). 금액만 있는 행(임대조건표)은 이 대상의 것일 수 있으면 읽은 행이다."""
    rows = cited[unit] | cited[owner]
    return row_id in rows and row_id in named_rows.of(owner, unit, rows, "supplyHouseholdCount" if counted else "rentalDeposit") \
        or not counted and named_rows.names(row_id, owner, unit, loosely=True)


def _left_out(row_id: str, units: list[Unit], told: set[tuple[Unit | Entry, str]], named_rows: NamedRows) -> list[str]:
    """읽은 행에서 결과에 값이 남지 않은 신청자. 소득 유무로 나눈 두 줄(청년(소득無) | 청년(소득有))을 대상 하나로 합치거나 여러 신청자를
    적은 줄(대학생·청년)에서 하나만 옮기면 나머지 값이 사라진다."""
    cells = _own_cells(row_id, named_rows)
    for name, written in (("supplyHouseholdCount", recruits(cells)), ("rentalDeposit", re.search(r"\d", cells.get("rentalDeposit") or ""))):
        if written:
            left = [_without_value(named_rows.target(row_id), unit, name, cells, told) for unit in units]
            if all(left):
                return left[0]
    return []


def _without_value(target: str, unit: Unit, name: str, cells: dict[str, str], told: set[tuple[Unit | Entry, str]]) -> list[str]:
    """target 줄의 수치 name을 가진 대상이 이 단위에 없는 신청자. 비어 있거나 미확인으로 알린 값은 관리자가 그 칸에서 보므로 가진 것으로 본다.
    이름이 비었거나 분류할 수 없는 대상은 누구인지 알 수 없어, 이 줄의 값과 같을 때만 이 줄의 대상으로 본다."""
    def has(owner: Unit | Entry) -> bool:
        return source_cell_matches(owner.values.get(_field(owner, name)), cells, name)

    def seen(owner: Unit | Entry) -> bool:
        field = _field(owner, name)
        return owner.values.get(field) is None or (owner, field) in told or has(owner)

    names = applicants(target)
    if not unit.entries or not any(map(_groups, names)):
        # 분류할 수 없는 신청자(청년 창업인)의 줄이면, 분류가 있는 대상(신혼부부)은 값이 같아도 그 신청자가 아니다.
        others = [entry for entry in unit.entries if target and _groups(entry.label)]
        return [] if any(seen(owner) for owner in unit.entries or [unit] if owner not in others) else [target]
    if any(has(entry) for entry in unit.entries if not _groups(entry.label)):
        return []
    left = [text for text in names if (groups := _groups(text))
            and not any(seen(entry) for entry in unit.entries if groups & _groups(entry.label))]
    return left if len(left) < len(names) else [target]


def _field(owner: Unit | Entry, name: str) -> str:
    return TOTAL if isinstance(owner, Unit) and name in _COUNTS else name


def _groups(label: object) -> set[str]:
    """신청자 분류. 주거약자는 다른 분류에 붙는 구분이라 혼자일 때만 센다."""
    groups = {group for text in applicants(label) for group in classified(text)} if isinstance(label, str) else set()
    return groups - {"HOUSING_VULNERABLE"} or groups


def _unread_groups(groups: dict[str, dict[str, str]], owners: list[Unit | Entry]) -> list[str]:
    """대상별 열이나 신청자 묶음 열로 나눈 행에서 값이 있는데 어느 대상도 쓰지 않은 열의 이름. 모집수는 대상별 열로, 금액은 신청 조건별
    열로 나눈 표(SH 영구임대)는 둘을 짝지은 것이 대상이다. 열 이름을 쓴 대상이 하나도 없으면 이름을 다르게 적은 것이라 정하지 않는다."""
    counted = [label for label, cells in groups.items() if any(count_cell(cells.get(name)) for name in _COUNTS)]
    priced = [label for label, cells in groups.items() if any(re.search(r"\d", cells.get(name) or "") for name in AMOUNT_FIELDS)]
    taken = [applicant_groups_of(owner.label, owner.values.get("applicationCondition"), groups) for owner in owners if isinstance(owner, Entry)]
    if counted and priced and not set(counted) & set(priced):
        pairs = [(count, price) for count in counted for price in priced]
        return [f"{count}({price})" for count, price in pairs if (count, price) not in taken] if set(pairs) & set(taken) else []
    labels = list(dict.fromkeys([*counted, *priced]))
    used = {label for pair in taken for label in pair}
    return [label for label in labels if label not in used] if used & set(labels) else []


def _warning(page: int, titles: list[str]) -> str:
    rest = f" 외 {len(titles) - _SHOWN}줄" if len(titles) > _SHOWN else ""
    return f"원본 {page}쪽 표의 모집 줄이 추출 결과에 없을 수 있음: {' / '.join(titles[:_SHOWN])}{rest}"
