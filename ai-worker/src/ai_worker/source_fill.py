"""모델이 비워 둔 보증금·월임대료와 전환보증금 한도를 원문 표 칸에서 채운다.

모델은 공급표의 단지·주택형·공급대상은 옮기고 다른 쪽 임대조건표의 금액은 통째로 빠뜨리기도 한다. 그 금액은 표에 단지·주택형·대상 이름과
함께 적혀 있다. 이름이 모두 그 대상의 것인 줄이 말하는 금액이 하나일 때만 채우고, 그 줄을 근거로 더해 원문 대조(source_check)를 거치게 한다.
채우지 못한 금액은 비어 있다고 알리는 데 그친다.
"""

import re

from ai_worker.source_check import NamedRows, applicants, canonical_target, classified, listed_targets, target_cells
from ai_worker.supply_sheet import Entry, Unit

_PRICE = ("rentalDeposit", "monthlyRent")
# 금액이 적혀 있지만 하나로 읽지 못한 줄(30,890~32,820). 이 줄이 있으면 다른 줄의 금액도 이 대상의 것이라고 하지 못한다.
_UNREAD = ()
_UNIT_SCALE = {"원": 1, "천원": 1000, "만원": 10000}
# 단위를 적지 않은 표에서 원 단위로 볼 수 있는 가장 작은 금액. 이보다 큰 수가 천원 단위면 보증금 10억, 월세 1천만 원을 넘는다.
_LEAST_WON = {"rentalDeposit": 1_000_000, "monthlyRent": 10_000, "convertedDeposit": 1_000_000}


def fill_amounts(units: list[Unit], cited: dict[Unit | Entry, set[str]], named_rows: NamedRows, unconfirmed: set[Unit]) -> None:
    """unconfirmed는 단지나 주택형 이름을 원문에서 확인하지 못한 단위다. 그 이름으로는 다른 줄을 찾지 않고 모델이 가리킨 줄만 읽는다."""
    rows = [row.id for table in named_rows.selected.supply_tables if "rentalDeposit" in table.columns or table.applicant_groups for row in table.rows
            if not named_rows.is_header(row.id) and not named_rows.is_total(row.id)]
    for unit in units:
        homes = [part.name for part in unit.parts] or [unit.name]
        # 단지 이름이 없는 줄에 같은 주택형이 여러 단지에 있으면 어느 단지의 줄인지 모른다.
        own = {row_id: [home for home in homes if unit not in unconfirmed and named_rows.is_home(row_id, unit, home)] for row_id in rows}
        shared = {row_id for row_id in rows if own[row_id] and not named_rows.names_complex(row_id)
                  and any(other is not unit and named_rows.is_home(row_id, other, other.name) for other in units)}
        for entry in unit.entries:
            blank = [name for name in _PRICE if entry.values.get(name) is None]
            if not blank and entry.values.get("convertedDeposit") is not None:
                continue
            # 이름이 표마다 달라도(가동 202 | 202) 모델이 가리킨 줄 가운데 원문 대조가 이 대상의 줄로 보는 것은 읽는다.
            pointed = named_rows.of(entry, unit, cited[entry], "rentalDeposit")
            found: dict[tuple, set[str]] = {}
            for row_id in rows:
                if row_id not in pointed and (not own[row_id] or row_id in shared) or not _is_for(entry, unit, row_id, named_rows, row_id in pointed):
                    continue
                price = _price(entry, row_id, named_rows)
                if price is not None and all(name in blank or entry.values[name] == value for name, value in zip(_PRICE, price)):
                    found.setdefault(price, set()).add(row_id)
            # 함께 모집하는 주택형들은 모두 그 금액이라야 한다. 한 주택형의 금액만 읽혔으면 다른 주택형의 금액은 모른다.
            if len(found) != 1 or _UNREAD in found:
                continue
            [(price, row_ids)] = found.items()
            if len(homes) > 1 and not all(any(home in own[row_id] for row_id in row_ids) for home in homes):
                continue
            limits = {_amount_of(entry, row_id, "convertedDeposit", named_rows) for row_id in row_ids if named_rows.limits_conversion(row_id)} - {None}
            if entry.values.get("convertedDeposit") is None and len(limits) == 1:
                [entry.values["convertedDeposit"]] = limits
            elif not blank:
                continue
            entry.values.update(zip(_PRICE, price))
            cited[entry] |= row_ids


def _is_for(entry: Entry, unit: Unit, row_id: str, named_rows: NamedRows, pointed: bool) -> bool:
    """그 줄의 금액이 이 대상의 금액인지. 대상을 적지 않은 줄은 모든 대상의 줄이다. 신청자 여럿을 묶은 대상(대학생, 청년)은 그 신청자가
    모두 적힌 줄이라야 한다. 한 신청자만의 줄이면 나머지의 금액은 다를 수 있다. 줄에만 있는 구분(신혼부부(맞벌이))도 같다."""
    label = f"{entry.label or ''}({entry.values.get('applicationCondition') or ''})"
    if "전세형" in label:
        return False  # 표의 전세형 열은 읽지 않아(tables) 그 줄의 금액은 일반형의 것이다.
    target = named_rows.target(row_id)
    if not target or named_rows.selected.supply_row_target_values.get(row_id):
        return True
    own, written = _applicants(entry.label, entry.values.get("applicationCondition")), _applicants(target, None)
    if own or written:
        vulnerable = {any(group == "HOUSING_VULNERABLE" for group, _ in applicants_) for applicants_ in (own, written)}
        return bool(own) and own <= written and len(vulnerable) == 1 and _divisions(target) <= _divisions(label)
    # 분류를 모르는 이름(청년 창업인)은 적힌 그대로 견준다. 그런 이름이 섞인 여럿을 묶은 대상은 어느 줄도 모두의 줄로 보지 않는다.
    return len(listed_targets(str(entry.label))) == 1 and (pointed or named_rows.names(row_id, entry, unit))


def _divisions(label: str) -> set[str]:
    """괄호로 붙인 구분(맞벌이). 신청자 분류나 소득 유무로 읽는 구분은 _applicants가 견준다."""
    texts = {re.sub(r"\s+", "", text) for text in re.findall(r"\(([^()]*)\)", canonical_target(label))}
    return {text for text in texts if text and not classified(text) and text not in ("소득있음", "소득없음")}


def _applicants(label: object, condition: object) -> set[tuple]:
    """표기에 적힌 신청자들의 (분류, 소득 구분). 분류하지 못하는 이름이 섞이면 비운다."""
    if not isinstance(label, str):
        return set()
    if isinstance(condition, str) and canonical_target(condition).startswith("소득 "):
        label = f"{label}({condition})"
    names = [(classified(name), re.search(r"소득 (?:있음|없음)", name)) for name in applicants(label)]
    return {(group, income and income[0]) for groups, income in names for group in groups} if all(groups for groups, _ in names) else set()


def _price(entry: Entry, row_id: str, named_rows: NamedRows) -> tuple | None:
    """그 줄이 말하는 이 대상의 (보증금, 월임대료). 월임대료 칸이 없는 표(장기전세)는 보증금만 있다. 금액이 없는 줄은 None, 하나로 읽지
    못하는 금액이 적힌 줄은 _UNREAD다."""
    cells = _cells(entry, row_id, named_rows)
    if not any(re.search(r"\d", cells.get(name) or "") for name in _PRICE):
        return None
    deposit, rent = (_amount_of(entry, row_id, name, named_rows) for name in _PRICE)
    return _UNREAD if deposit is None or rent is None and named_rows.has_column(row_id, "monthlyRent") else (deposit, rent)


def _amount_of(entry: Entry, row_id: str, name: str, named_rows: NamedRows) -> int | None:
    cells = _cells(entry, row_id, named_rows)
    return _amount(cells.get(name), cells.get(f"{name}Unit"), _LEAST_WON[name])


def _cells(entry: Entry, row_id: str, named_rows: NamedRows) -> dict[str, str]:
    return target_cells(entry.label, row_id, {row_id: named_rows.cells(row_id)}, named_rows.selected.supply_row_target_values,
                        entry.values.get("applicationCondition"))


def _amount(cell: str | None, unit: str | None, least_won: int) -> int | None:
    """원 단위 금액. 단위를 적지 않은 표의 작은 수(40,000)는 원인지 천원인지 몰라 읽지 않는다."""
    text = re.sub(r"\s|원$", "", cell or "")
    if not re.fullmatch(r"\d{1,3}(?:,\d{3})+|\d+", text):
        return None
    number = int(text.replace(",", ""))
    if unit is None:
        return number if number >= least_won else None
    return number * _UNIT_SCALE[unit]
