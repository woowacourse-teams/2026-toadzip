"""칸 초안(Draft: 모델 공급 단계 답을 supply_answer가 옮긴 칸이나 코드가 표에서 읽은 칸)을 공급표 모델과 단지로 조립한다.

같은 단지·주택형 칸은 한 모집 단위(supply_sheet.Unit)의 공급대상(Entry)으로 모으고, 단위·대상마다 그 칸이 있는 원문 표 행을
근거로 둔다. 문자열·수치는 source_check로 같은 의미의 원문 칸과 대조해 확인되지 않으면 값은 그대로 두고 그 단위·대상의
미확인으로 남긴다.
여러 주택형 행이 병합된 모집수 칸 하나를 함께 쓰면 그 주택형들은 주택형 여럿(parts)인 모집 단위 하나다.
"""

import re
from collections.abc import Iterable
from dataclasses import dataclass, field as data_field, replace

from ai_worker import checks, pages, tables
from ai_worker.checks import deduplicate
from ai_worker.source_check import (
    HOUSEHOLD_COUNTS, MISSING_AMOUNT, MISSING_AREA, MISSING_COUNT,
    Headings, NamedRows, adds_reserve, canonical_target, check_source, count_cell, count_or_dash, matching_text, named_group, normalize_source_text, reserve_only_table,
    numeric_cell_matches, recruitment_cells, recruitment_count, source_cell_matches, source_texts, target_cells,
)
from ai_worker.source_coverage import unread_rows
from ai_worker.source_fill import fill_amounts
from ai_worker.supply_sheet import (
    AMOUNT_FIELDS, AREA_FIELDS, COUNT_KINDS, TOTAL, Cite, Entry, Finding, HousingType, Shared, SupplySheet, Unit,
)

_ROW_FIELDS = (TOTAL, *AREA_FIELDS)
_TARGET_COUNTS = ("supplyHouseholdCount", "reserveCount")
_TARGET_VALUE_FIELDS = ("supplyHouseholdCount", "reserveCount", *AMOUNT_FIELDS)
# 표에 예비자 수가 없다. 공개 판정(publication)은 입주자를 뽑는 신규 모집 공고에서 이 미확인을 보류 사유로 세지 않는다.
RESERVE_MISSING = "이번 공고의 예비자 모집수를 표에서 확인하지 못함"
# 대상 구분이 없는 표에 모델이 쓰는 대상 이름(공급 단계 지시문)
_NO_TARGET_NAMES = ("일반", "전체")
_GENERAL_AND_PRIORITY = {"일반": "generalCount", "우선": "priorityCount"}


@dataclass(eq=False)
class DraftCell:
    """칸 초안 하나: 공급표의 주택형 하나 × 공급대상 하나(대상 구분이 없는 표는 대상 없이 주택형 하나)와 그 칸에만 적힌 값.
    모델 답(supply_answer)과 코드가 표에서 읽은 행(supply_grouping)이 같은 초안을 만들고, 조립이 원문 칸과 대조한다.
    values는 주택형 값(모집수 totalSupplyHouseholdCount·면적·건설호수·입주 연월)과 칸 값(대상 모집수 supplyHouseholdCount·
    예비자 수 reserveCount·금액·신청 조건)이다. row_ids는 그 값들이 적힌 원문 표 행, unresolved는 읽었지만 하나로 정하지 못한
    값의 (필드, 사유)다. targeted는 대상 칸인지다(표기를 읽지 못해 target이 비어도 대상 칸이다)."""

    row_ids: list[str]
    complex_name: object
    housing_type: object
    target: object = None
    targeted: bool = False
    values: dict = data_field(default_factory=dict)
    house_types: list[dict] = data_field(default_factory=list)
    unresolved: list[tuple[str, str]] = data_field(default_factory=list)


@dataclass(eq=False)
class SharedCount:
    """여러 칸이 함께 쓰는 수량 칸 하나(병합 칸). field가 totalSupplyHouseholdCount면 cells의 주택형들이 모집수를 함께 쓴다
    (주택형마다 칸 하나를 가리킨다). row_ids는 그 수가 적힌 원문 행이다."""

    field: str
    count: object
    cells: list[DraftCell]
    row_ids: list[str]


@dataclass(frozen=True)
class Draft:
    cells: list[DraftCell]
    shared: list[SharedCount]


def assemble(draft: Draft, selected: pages.PromptPages) -> tuple[dict, SupplySheet, list[str]]:
    """칸 초안을 표 셀 근거에 맞춰 공급표 모델로 조립한다. 단지와 그 미확인·근거는 관리자 계약 tree로, 원문 대조 검산의 경고를
    함께 돌려준다."""
    return _Assembly(draft, selected).build()


class _Assembly:
    """조립 중인 공급표. 단위·대상마다 원문 행과 원문 칸에서 정한 값을 곁에 두고, 미확인·근거는 그 단위·대상에 바로 단다."""

    def __init__(self, draft: Draft, selected: pages.PromptPages):
        self.draft = draft
        self.selected = _general_and_priority_view(draft, _reserve_only_view(selected))
        selected = self.selected
        self.per_house_type_tables = _per_house_type_tables(draft.cells, selected)
        self.headings = Headings(selected.supply_row_headings, tuple(
            item.complex_name for item in draft.cells if isinstance(item.complex_name, str)))
        # 호수별 표에서 호수 앞에 붙은 동(가동 501). 동은 표 칸이 아니라 표 위 글에 있다.
        # 모델이 쓰지 않은 동도 후보에 넣어야 표에 더 가까운 다른 동이 있는지 안다.
        self.wings = Headings(selected.supply_row_headings, tuple(
            wing for item in draft.cells if (wing := _wing(item.housing_type, item.row_ids, selected)))
            + tuple({wing for text in selected.supply_row_headings.values() for wing in _WING.findall(text)}))
        self.merged_target_lines = _merged_target_lines(draft, selected)
        self.units: list[Unit] = []
        # 단위·대상의 값이 적힌 원문 표 행
        self.rows: dict[Unit | Entry, set[str]] = {}
        # 가리킨 행의 면적 칸에서 확인한 단위의 전용면적
        self.areas: dict[Unit, float] = {}
        # 원문 칸 하나와 같지 않지만 코드가 원문 칸들에서 정한 값(합·예비자 수·공통 형명). 원문 대조가 확인된 값으로 본다.
        # None은 그 필드의 어떤 값도 확인된 값으로 보지 않게 한다.
        self.confirmed: dict[Unit | Entry, dict] = {}
        # 주택타입 여럿을 묶은 주택형 단위의 주택타입 행 수량 합(_fill_block_counts)
        self.block_counts: dict[Unit, dict] = {}
        # 단위가 가리키는 주택형 행에서 표의 주택타입 열로 읽은 세부 타입. 모델이 낸 세부 타입(Unit.house_types) 대신 쓴다.
        self.table_subtypes: dict[Unit, list[tables.TableSubtype]] = {}
        # 원문에서 확인하지 못한 채 추출한 그대로 둔 단위의 단지명(complexName)·주택형(name)
        self.unconfirmed_texts: set[tuple[Unit, str]] = set()
        # 묶은 주택형의 면적·건설호수 가운데 원문 칸에서 확인하지 못해 모델 값을 그대로 둔 것
        self.part_findings: list[Finding] = []
        self.unit_of: dict[DraftCell, Unit] = {}
        self.entry_of: dict[DraftCell, Entry | None] = {}
        # 모집 칸 하나를 함께 쓰는 주택형들을 묶은 단위
        self.joined: set[Unit] = set()
        # 원문 칸에서 코드가 정한 여러 대상의 공통 수량: (필드, 수, 대상들, 원문 행)
        self.code_shared: list[tuple[str, int, list[Entry], list[str]]] = []
        self.findings: list[Finding] = []
        self.cites: list[Cite] = []
        self.shared: list[Shared] = []

    def build(self) -> tuple[dict, SupplySheet, list[str]]:
        keys: dict[tuple, Unit] = {}
        identities: dict[Unit, list[tuple[tuple, Entry]]] = {}
        for index, item in enumerate(self.draft.cells):
            self._place(index, item, keys, identities)
        self._join_units_sharing_counts()
        for unit in self.units:
            self._area_from_source_cells(unit)
            if unit in self.joined:
                self._joined_counts(unit)
            else:
                self._counts_from_source_cells(unit)
            self._leave_merged_cells_unconfirmed(unit)
        named_rows = NamedRows(self.selected, self.headings, self.units)
        fill_amounts(self.units, self.rows, named_rows, {unit for unit, _ in self.unconfirmed_texts})
        for unit in self.units:
            self._finish(unit)
        tree = self._complexes()
        self._shared_counts(named_rows)
        self._confirm_homes_by_declared_total()
        failures = self._check_source(named_rows)
        unread = unread_rows(self.units, self.rows, self.findings, named_rows)
        self.findings += self.part_findings
        self._settle_unconfirmed_shared()
        for unit in self.units:
            self._settle_unconfirmed_counts(unit)
            self._blank_wrong_name_of_another_target(unit)
            self._tell_lost_amounts(unit)
            self._all_applicants_when_no_target_column(unit)
        self._tell_apart_same_names()
        self._cite_conditions(named_rows)
        sheet = SupplySheet(self.units, self.shared, list(dict.fromkeys(self.findings)), self.cites)
        warnings = [f"{sheet.label(owner)}: {reason}" for owner, reason in failures] + unread
        return tree, sheet, warnings

    # ---------- 미확인 ----------

    def _find(self, owner: object, name: str, reason: str | None) -> None:
        if reason is not None:
            self.findings.append(Finding(owner, name, reason))

    def _confirmed_text(self, unit: Unit, name: str) -> str:
        """원문 칸에서 확인한 단지명(complexName)·주택형(name). 확인하지 못한 표기는 다른 원문 행을 고르는 근거로 쓰지 않아 빈 문자열이다."""
        value = unit.name if name == "name" else unit.complex_name
        return "" if (unit, name) in self.unconfirmed_texts else value or ""

    def _drop(self, owner: object, name: str, reason: str | None = None) -> None:
        """원문 칸에서 값을 정해 그 값의 미확인을 지운다. reason이 있으면 그 사유의 미확인만 지운다."""
        self.findings = [finding for finding in self.findings if not (
            finding.owner is owner and finding.field == name and reason in (None, finding.reason))]

    def _confirm(self, owner: Unit | Entry, **values: int | str | None) -> None:
        """원문 칸 하나와 같지 않은 값(합·예비자 수)을 원문 대조가 확인된 값으로 보게 둔다. None은 그 필드의 어떤 값도
        확인된 값으로 보지 않게 한다."""
        self.confirmed.setdefault(owner, {}).update(values)

    # ---------- 칸을 모집 단위·공급대상으로 ----------

    def _place(self, index: int, item: DraftCell, keys: dict[tuple, Unit],
               identities: dict[Unit, list[tuple[tuple, Entry]]]) -> None:
        """칸 하나를 그 단지·주택형 모집 단위의 공급대상으로 둔다. 원문에서 확인하지 못한 이름도 같은 원문 칸이나 같은 표기면
        한 단위로 모은다. 칸마다 따로 두면 같은 표 행이 대상 수만큼 단위로 중복된다(사천벌리1에서 LH 행마다 같은 행이 나온 경우)."""
        selected = self.selected
        row_ids = list(dict.fromkeys([*item.row_ids, *self.merged_target_lines.get(item, ())]))
        complex_reason = None
        if self.headings.confirms(item.complex_name, row_ids, selected.supply_row_values):
            complex_name = _normalize_source_display(item.complex_name, "complexName")
        else:
            complex_name, complex_reason = _source_text(item.complex_name, "complexName", row_ids, selected, "")
        house_type_unit = _house_type_unit(row_ids, selected, self.per_house_type_tables)
        wing = _wing(item.housing_type, row_ids, selected)
        if wing and self.wings.confirms(wing, row_ids, selected.supply_row_values):
            housing_type, type_reason = _compact_string(item.housing_type), None
        elif house_type_unit is None:
            housing_type, type_reason = _source_text(item.housing_type, "housingType", row_ids, selected, None)
        else:
            housing_type, type_reason = house_type_unit.label(item.housing_type)
        # 대상 열이 없는 표에서 모델이 target을 빠뜨려도 대상 값(예비자 수·보증금)이 있으면 대상 하나다. 버리면 그 값이 사라진다.
        has_target = item.targeted or any(item.values.get(name) is not None
                                          for name in (*_TARGET_VALUE_FIELDS, "applicationCondition"))
        label, label_reason = _source_text(item.target, "target", row_ids, selected, "", required=has_target,
                                           condition=item.values.get("applicationCondition")) \
            if has_target else (None, None)
        label = _with_supply_type_qualifier(label, housing_type or item.housing_type, row_ids, selected)

        group_complex = _group_name(None if complex_reason else complex_name, item.complex_name, "complexName",
                                    row_ids, selected) or ""
        # 동이 다른 같은 호수는 다른 집이라, 확인하지 못한 동도 호수 칸 하나로 모으지 않는다.
        group_type = _compact_string(item.housing_type) if wing else _group_name(
            None if type_reason else housing_type, item.housing_type, "housingType", row_ids, selected)
        key = ("valid", complex_key(group_complex), complex_key(group_type)) if group_type else ("unresolved", index)
        # 주택형 칸(39)은 병합되고 전용면적·금액은 줄마다 다른 표가 있다(LH 46번 대전산내). 원문의 자기 줄에 적힌 면적이 다르면 이름이
        # 같아도 다른 주택형이다. 한 단위로 모으면 면적이 비고 뒤 줄의 금액이 사라진다.
        area = self._own_area(item, row_ids) if house_type_unit is None else None
        if area is not None and key in keys and self.areas.setdefault(keys[key], area) != area:
            key = (*key, area)
        unit = keys.get(key)
        if unit is None:
            unit = keys[key] = Unit(complex_name, housing_type, {})
            self.units.append(unit)
            self.rows[unit] = set()
            self.table_subtypes[unit] = []
            identities[unit] = []
            self.unconfirmed_texts |= {(unit, name) for name, reason in (("complexName", complex_reason), ("name", type_reason))
                                       if reason}
        self._find(unit, "complexName", complex_reason)
        self._find(unit, "name", type_reason)
        if wing and not type_reason:
            self._confirm(unit, name=housing_type)
        if area is not None:
            self.areas.setdefault(unit, area)
        entry = Entry(label, {**{name: _compact_number(item.values.get(name), name) for name in _TARGET_VALUE_FIELDS},
                              "applicationCondition": _compact_string(item.values.get("applicationCondition"))}) \
            if has_target else None
        self._find(entry, "label", label_reason)

        self.rows[unit].update(row_ids)
        table_subtypes = _table_subtypes(row_ids, housing_type, selected)
        self.table_subtypes[unit].extend(table_subtypes)
        subtypes = [] if table_subtypes else checks.objects(item.house_types)
        for subtype in subtypes:
            self._model_subtype(unit, subtype, row_ids, housing_type)
        # 이름 없이 낸 세부 주택형은 주택타입으로 싣지 못하지만 그 전용면적은 이 주택형의 면적이다.
        areas = [area for subtype in subtypes if not _compact_string(subtype.get("name"))
                 and (area := _compact_number(subtype.get("exclusiveArea"), "exclusiveArea")) is not None]
        if areas and item.values.get("exclusiveArea") is None:
            unit.values.setdefault("exclusiveArea", areas[0])
            if len(set(areas)) > 1:
                self._find(unit, "exclusiveArea", "이름 없는 세부 주택형의 전용면적이 서로 달라 첫 값을 미확인으로 남김")
        for name in (*_ROW_FIELDS, "expectedMoveInMonth"):
            if item.values.get(name) is None:
                continue
            value = item.values[name]
            if name not in unit.values:
                unit.values[name] = value
            elif unit.values[name] != value:
                unit.values[name] = None
                self._find(unit, name, "같은 주택형 행에서 서로 다른 값이 나와 미확인으로 남김")
        # 읽었지만 하나로 정하지 못한 값은 그 단위·대상의 미확인으로 남긴다.
        for name, reason in item.unresolved:
            if name in _ROW_FIELDS:
                self._find(unit, name, reason)
        self.unit_of[item], self.entry_of[item] = unit, entry
        if entry is None:
            return
        # reserveCount는 이번 공고의 예비자 모집수라는 제품 계약의 핵심 값이다.
        # 예비자 수 열이 없는 호수별 표의 집 한 채에는 예비자 수가 따로 없다.
        home = any("unitNumber" in cells and "reserveCount" not in cells
                   for cells in (selected.supply_row_values.get(row_id, {}) for row_id in row_ids))
        if entry.values["reserveCount"] is None and label and not label_reason and not home:
            self._find(entry, "reserveCount", RESERVE_MISSING)
        for name, reason in item.unresolved:
            if name in entry.values:
                self._find(entry, name, reason)
        # 모델이 같은 표 행을 두 번 쓰면 값이 모두 같은 대상이 겹친다. 하나로 두고 원문 행만 합친다.
        # 원문에서 읽지 못해 빈 대상명은 모델이 쓴 이름(가군·나군)이 다르면 다른 대상이다.
        identity = (_compact_string(item.target),
                    tuple(sorted((name, str(value)) for name, value in {"target": label, **entry.values}.items())))
        same = next((other for known, other in identities[unit] if known == identity), None)
        # 같은 표 행을 반복한 경우만 합친다. 원문 행이 다르면 이름·값이 같아도 다른 대상(다른 동·층)일 수 있다.
        if same is not None and self.rows[same] & set(row_ids):
            self.rows[same].update(row_ids)
            self.findings = [finding for finding in self.findings if finding.owner is not entry]
            self.entry_of[item] = same
            return
        unit.entries.append(entry)
        identities[unit].append((identity, entry))
        self.rows[entry] = set(row_ids)

    def _own_area(self, item: DraftCell, row_ids: list[str]) -> float | None:
        """모델이 적은 전용면적이 가리킨 행의 면적 칸과 같으면 그 면적"""
        area = _compact_number(item.values.get("exclusiveArea"), "exclusiveArea")
        cells = (self.selected.supply_row_values.get(row_id, {}).get("exclusiveArea", "") for row_id in row_ids)
        return area if area is not None and any(numeric_cell_matches(area, cell, "exclusiveArea") for cell in cells) else None

    def _model_subtype(self, unit: Unit, subtype: dict, row_ids: list[str], housing_type: str | None) -> None:
        """모델이 낸 세부 주택형 하나를 원문 행에서 확인해 단위의 주택타입(house_types)으로 둔다."""
        selected = self.selected
        name = _compact_string(subtype.get("name"))
        if not name:
            return
        raw_text = "".join(selected.supply_row_text.get(row_id, "") for row_id in row_ids)
        own = [row_id for row_id in row_ids if housing_type and normalize_source_text(
            selected.supply_row_values.get(row_id, {}).get("housingType", "")) == normalize_source_text(housing_type)]
        labeled = _labeled_cells(own or row_ids, selected)
        label = _subtype_label(name, housing_type)
        supported = normalize_source_text(name) in normalize_source_text(raw_text) or label in labeled
        if not supported:
            self._find(unit, "houseTypes", f"세부 주택형 {name}을(를) 원문 표 행에서 확인하지 못함")
        clean = {"name": name, **{field: _compact_number(subtype.get(field), field)
                                  for field in ("exclusiveArea", "commonArea", "constructedHouseholdCount")}}
        subtype_rows = [selected.supply_row_values.get(row_id, {}) for row_id in row_ids
                        if normalize_source_text(selected.supply_row_values.get(row_id, {}).get("housingType", ""))
                        == normalize_source_text(name)]
        if not subtype_rows and label in labeled:
            # 공급표가 세부 주택형 면적을 한 칸에 "(A)36.02 (B)36.19"로 적은 행이다. 그 칸의 표시로 면적을 확인한다.
            if clean["exclusiveArea"] is None:
                clean["exclusiveArea"] = float(labeled[label]["exclusiveArea"])
            subtype_rows = [labeled[label]]
            # 모델이 세부 주택형을 A·B로만 적으면 행 형명의 숫자를 붙여 단지 주택형 이름(36A)으로 쓴다.
            if re.fullmatch(r"[A-Za-z]", name):
                base = re.match(r"\s*(\d+)", housing_type or "")
                if base:
                    name = clean["name"] = base.group(1) + name.upper()
        at = next((index for index, value in enumerate(unit.house_types) if value["name"] == name),
                  len(unit.house_types))
        for field in ("exclusiveArea", "commonArea", "constructedHouseholdCount"):
            value = clean[field]
            if value is not None and not any(numeric_cell_matches(value, source.get(field, ""), field)
                                             for source in subtype_rows):
                self._find(unit, f"houseTypes[{at}].{field}", "세부 주택형의 같은 의미 원문 표 열에서 수치를 확인하지 못함")
        previous = next((value for value in unit.house_types if value["name"] == name), None)
        if previous is None:
            unit.house_types.append(clean)
        elif previous != clean:
            self._find(unit, "houseTypes", f"세부 주택형 {name} 값이 서로 달라 먼저 읽은 값을 미확인으로 남김")

    # ---------- 모집 칸을 함께 쓰는 주택형 ----------

    def _join_units_sharing_counts(self) -> None:
        """여러 주택형 행이 병합된 모집수 칸 하나를 함께 쓰면(탑석 센트럴 자이 49A·49B·49C의 모집 70) 공고가 그 주택형들을 한
        모집 단위로 묶은 것이다. 그 주택형들은 주택형 여럿(parts)인 모집 단위 하나이고 이름은 공통 형명(49)이다(사용자 결정:
        공고에서는 묶고 단지 주택타입은 뗀다). 공통 모집수가 단위를 넘나들면 실을 곳이 없어 모집수가 빠지기 때문이다.
        같은 단지, 대상 하나씩, 같은 대상 이름·임대조건이고 세부 타입이 없는 주택형만 묶는다. 주택형마다 단 미확인은 묶은
        단위와 그 대상으로 옮긴다. 이 시점에 조각 단위·대상을 가리키는 표는 findings·unit_of·entry_of뿐이다(confirmed·cites는
        묶은 뒤에 채운다). 묶기 전에 채우는 표를 늘리면 여기서도 옮겨야 한다."""
        units = self.units
        parent = list(range(len(units)))

        def root(index: int) -> int:
            while parent[index] != index:
                index = parent[index]
            return index
        for index, unit in enumerate(units):
            for row_id in self.rows[unit]:
                # 병합 칸이 없는 행 하나는 묶을 근거가 아니다. 위 행의 면적을 물려받으려고 근거 행에 넣은 행도 같은 행 하나다.
                if len(span := _merged_count_rows(row_id, self.selected)) == 1:
                    continue
                for other, other_unit in enumerate(units):
                    if other != index and span & self.rows[other_unit]:
                        parent[root(other)] = root(index)
        components: dict[int, list[Unit]] = {}
        for index, unit in enumerate(units):
            components.setdefault(root(index), []).append(unit)
        joinable = {at for at, parts in components.items() if len(parts) > 1 and self._can_join(parts)}
        if not joinable:
            return
        moved: dict[object, object] = {}
        result = []
        for index, unit in enumerate(units):
            if root(index) not in joinable:
                result.append(unit)
            elif unit is components[root(index)][0]:
                result.append(self._joined_unit(components[root(index)], moved))
        self.units = result
        self.findings = [replace(finding, owner=moved.get(finding.owner, finding.owner)) for finding in self.findings]
        self.unit_of = {item: moved.get(unit, unit) for item, unit in self.unit_of.items()}
        self.entry_of = {item: moved.get(entry, entry) for item, entry in self.entry_of.items()}

    def _can_join(self, parts: list[Unit]) -> bool:
        if len({complex_key(self._confirmed_text(part, "complexName")) for part in parts}) != 1 \
                or len({complex_key(name) for part in parts if (name := self._own_complex_name(part))}) > 1:
            return False
        # 병합 칸이 덮는 주택형 행이 모두 묶을 주택형에 있어야 한다. 모델이 한 주택형(49A)을 빠뜨렸는데 묶으면
        # 그 주택형 몫까지 남은 주택형의 모집수가 된다.
        names = {normalize_source_text(part.name or "") for part in parts}
        covered = set().union(*(_merged_count_rows(row_id, self.selected) for part in parts for row_id in self.rows[part]))
        if any((name := normalize_source_text(self.selected.supply_row_values.get(row_id, {}).get("housingType", "")))
               and name not in names for row_id in covered):
            return False
        if any(len(part.entries) != 1 or part.house_types or self.table_subtypes[part]
               or not self._confirmed_text(part, "name") for part in parts):
            return False
        return len({(normalize_source_text(part.entries[0].label or ""),
                     *(part.entries[0].values[name] for name in AMOUNT_FIELDS)) for part in parts}) == 1

    @staticmethod
    def _own_complex_name(part: Unit) -> str:
        """단지명으로 쓸 수 있는 이름. 모델이 그 주택형 표기(49A)를 단지명으로 잘못 옮긴 값은 이름이 아니다."""
        name = part.complex_name or ""
        return "" if complex_key(name) == complex_key(part.name or "") else name

    def _joined_unit(self, parts: list[Unit], moved: dict[object, object]) -> Unit:
        names = [part.name for part in parts]
        prefixes = {match.group(0) if (match := re.match(r"\d+", name)) else None for name in names}
        name = prefixes.pop() if len(prefixes) == 1 and None not in prefixes else "·".join(names)
        first = parts[0]
        values = {key: value for key, value in first.values.items()
                  if key not in _ROW_FIELDS and all(part.values.get(key) == value for part in parts)}
        source = first.entries[0]
        entry = Entry(source.label, {**source.values, "supplyHouseholdCount": None, "reserveCount": None})
        complex_name = next((name for part in parts if (name := self._own_complex_name(part))), "")
        unit = Unit(complex_name, name, values, entries=[entry], parts=[self._part(part) for part in parts])
        self.rows[unit] = set().union(*(self.rows[part] for part in parts))
        self.rows[entry] = set().union(*(self.rows[part.entries[0]] for part in parts))
        self.table_subtypes[unit] = []
        if any((part, "complexName") in self.unconfirmed_texts for part in parts):
            self.unconfirmed_texts.add((unit, "complexName"))
        # 공통 형명(49)은 원문 칸 하나에 없지만 묶은 주택형 칸들에서 코드가 만든 이름이라 원문 대조가 확인된 값으로 본다.
        self._confirm(unit, name=name)
        self.joined.add(unit)
        for part in parts:
            moved[part], moved[part.entries[0]] = unit, entry
        return unit

    def _part(self, part: Unit) -> HousingType:
        """묶은 주택형 하나. 면적·건설호수는 그 주택형이 적힌 원문 행 칸의 값이고, 없으면 모델이 낸 값을 두고 원문 행의 같은 의미 칸에서
        확인하지 못하면 미확인으로 남긴다."""
        house_type = HousingType(part.name, {"supplyArea": None})
        for field in ("exclusiveArea", "commonArea", "constructedHouseholdCount"):
            value = self._part_cell(part, field)
            if value is None:
                value = _compact_number(part.values.get(field), field)
                if value is not None and not any(
                        numeric_cell_matches(value, self.selected.supply_row_values.get(row_id, {}).get(field, ""), field)
                        for row_id in self.rows[part]):
                    self.part_findings.append(Finding(house_type, field, UNCONFIRMED_NUMBER))
            house_type.areas[field] = value
        return house_type

    def _part_cell(self, part: Unit, field: str) -> float | None:
        """묶은 주택형이 적힌 원문 행 칸의 값."""
        wanted = normalize_source_text(part.name)
        for row_id in sorted(self.rows[part]):
            values = self.selected.supply_row_values.get(row_id, {})
            if normalize_source_text(values.get("housingType", "")) != wanted:
                continue
            try:
                return float(str(values.get(field, "")).replace(",", "").strip())
            except ValueError:
                break
        return None

    def _joined_counts(self, unit: Unit) -> None:
        """묶은 단위의 수량은 열마다 그 행들이 가진 칸(병합 칸은 한 번)의 합이다. 당첨자는 주택형 행마다, 예비자는 세 행에 병합된
        표(49A 5·49B 4·49C 3, 예비자 56)면 모집수는 당첨자 합 12, 예비자 수는 56이다(모집수에 예비자를 넣지 않는다, 사용자 결정).
        예비자만 모집하는 표는 예비자 합이 모집수다(recruitment_cells). 읽지 못한 칸이 있는 열은 합하지 않는다.
        모델이 낸 값은 바꾸지 않고, 합은 원문 칸 하나에 없어 원문 대조가 확인된 값으로 보게 둔다."""
        selected = self.selected
        row_ids = sorted(self.rows[unit])
        table = _table_of(row_ids[0], selected)
        if table is None or any(_table_of(row_id, selected) is not table for row_id in row_ids):
            return
        ids = [row.id for row in table.rows]
        sums: dict[str, str] = {}
        for field in tables.COUNT_COLUMNS:
            if field not in table.columns:
                continue
            starts = {ids[table.column_span(ids.index(row_id), table.columns[field])[0]] for row_id in row_ids}
            values = [count_or_dash(selected.supply_row_values.get(row_id, {}).get(field)) for row_id in starts]
            if starts <= self.rows[unit] and all(value is not None for value in values):
                sums[field] = str(sum(values))
        reserve = count_cell(sums.get("reserveCount"))
        recruited = recruitment_count(recruitment_cells(table, sums))
        if recruited is None:
            return
        unit.values.setdefault(TOTAL, recruited)
        entry = unit.entries[0]
        if entry.values["supplyHouseholdCount"] is None:
            entry.values["supplyHouseholdCount"] = recruited
        if entry.values["reserveCount"] is None and reserve is not None:
            entry.values["reserveCount"] = reserve
            self._drop(entry, "reserveCount")
        self.rows[entry].update(row_ids)
        self._confirm(unit, **{TOTAL: recruited})
        self._confirm(entry, supplyHouseholdCount=recruited, **({"reserveCount": reserve} if reserve is not None else {}))

    # ---------- 원문 칸에서 읽는 수량·면적 ----------

    def _counts_from_source_cells(self, unit: Unit) -> None:
        """모델이 모집수·예비자 수를 빠뜨린 단위는 그 단위가 가리키는 원문 표의 수량 행이 하나로 정해지면 그 칸을 쓴다.
        모집수는 입주자(당첨자) 수이고 예비자는 넣지 않는다(사용자 결정, source_check.recruitment_count). 예비자만 모집하는 표는
        예비자 수다(_recruited).
        다른 단위도 가리키는 수량 칸은 여러 단위의 공통 수량이라 채우지 않는다(나누거나 복제하지 않는다).
        대상이 여럿이면 수량 행 하나를 모든 대상의 공통 수량으로 두고(가군·나군), 대상마다 수량 행이 있으면 대상별로 읽는다
        (_target_counts). 모델이 낸 값은 뒤의 원문 대조에 맡기되, 공통 수량으로 둔 대상들의 값은 공통 수량이 대신해 비운다.
        주택타입이 여럿인 주택형을 한 단위로 뽑았으면 수량은 주택타입 행마다라 그 합이 단위 모집수다(_fill_block_counts)."""
        selected = self.selected
        house_type_unit = _house_type_unit(sorted(self.rows[unit]), selected, self.per_house_type_tables)
        if house_type_unit is not None and not house_type_unit.per_house_type and house_type_unit.rows[0].block_size > 1:
            self._fill_block_counts(unit, house_type_unit)
            return
        count_rows = self._rows_with_counts(unit)
        own_count_rows = self._own_count_rows(unit)
        if len(own_count_rows) > 1 and len(unit.entries) > 1:
            self._target_counts(unit, own_count_rows)
        # 수를 대상별 열로 나눈 표는 줄 하나가 주택형 하나라, 함께 가리킨 다른 주택형 줄은 병합된 칸(입주예정)의 근거일 뿐이다(전주
        # 통합공공임대). 대상을 줄로 나눈 표에서는 그 줄의 수를 잘못 옮긴 것일 수 있어 좁히지 않는다.
        by_columns = all(selected.supply_row_target_values.get(row_id) for row_id in count_rows)
        if by_columns:
            count_rows = own_count_rows
        if len(count_rows) != 1:
            return
        row_id = count_rows[0]
        span = _merged_count_rows(row_id, selected)
        if any(row_id in (self._own_count_rows(other) if by_columns else self.rows[other]) for other in self.units if other is not unit) \
                or not self._own_rows(span, unit):
            return
        cells = selected.supply_row_values[row_id]
        recruited, reserve = _recruited(row_id, selected), count_cell(cells.get("reserveCount"))
        by_target = _counts_by_target_column(row_id, selected)
        if by_target.get("supplyHouseholdCount"):
            # 단위 모집수는 대상별 수의 합이다. 표가 적은 계와 다르거나, 계가 없고 모델의 대상과 맞지 않는 열이 있으면(당초 | 이번처럼
            # 대상이 아닐 수 있다) 정하지 않는다.
            counts = by_target["supplyHouseholdCount"]
            total = sum(counts.values())
            every_column = {named_group(entry.label, counts) for entry in unit.entries} >= counts.keys() \
                and _applicant_columns_read(row_id, selected)
            recruited = total if recruited == total or recruited is None and every_column else None
            if any(counts[name] for name in counts.keys() - {named_group(entry.label, counts) for entry in unit.entries}) \
                    and any(named_group(entry.label, counts) for entry in unit.entries):
                # 두면 빠진 대상의 수가 남은 대상들이 함께 쓰는 나머지 모집수로 실린다(supply_sheet._rest_quota).
                self._find(unit, TOTAL, "모집수가 적힌 공급대상 열이 결과의 공급대상에 없음")
        if recruited is not None and recruitment_count(cells) != recruited:
            # 예비자만 모집하는 표의 모집수는 그 행의 당첨자 칸과 같지 않아 원문 대조가 이 값을 확인된 값으로 보게 한다.
            self._confirm(unit, **{TOTAL: recruited})
        if recruited is not None and (TOTAL not in unit.values or _copied_entrant_zero(unit.values[TOTAL], row_id, selected)):
            unit.values[TOTAL] = recruited
        for field, counts in by_target.items():
            if self._fill_target_column(unit, row_id, field, counts) or len(unit.entries) > 1:
                recruited, reserve = (None, reserve) if field == "supplyHouseholdCount" else (recruited, None)
        if len(unit.entries) != 1:
            if unit.entries:
                self._share_row_counts(unit, row_id, span, recruited, reserve)
            return
        entry = unit.entries[0]
        if recruited is not None and (entry.values["supplyHouseholdCount"] is None
                                      or _copied_entrant_zero(entry.values["supplyHouseholdCount"], row_id, selected)):
            entry.values["supplyHouseholdCount"] = recruited
        if recruited is not None and recruitment_count(cells) != recruited:
            # 예비자만 모집하는 표: 모델이 낸 같은 수도 원문 대조가 확인된 값으로 보게 한다.
            self._confirm(entry, supplyHouseholdCount=recruited)
        if entry.values["reserveCount"] is None and reserve is not None:
            entry.values["reserveCount"] = reserve
            self.rows[entry].add(row_id)
            self._drop(entry, "reserveCount")
        if entry.values["supplyHouseholdCount"] is not None:
            self.rows[entry].add(row_id)

    def _fill_target_column(self, unit: Unit, row_id: str, field: str, counts: dict[str, int]) -> bool:
        """모집호수를 대상별 열로 나눈 행에서 대상마다 자기 열의 수를 쓴다. 금액 구간만 달라 한 열을 함께 쓰는 대상들은 그 수가 공통
        수량이다. 모델이 낸 다른 수는 그대로 두고 원문 대조가 미확인으로 남긴다. 자기 열을 찾은 대상이 있는지 돌려준다."""
        matched, groups = False, self.selected.supply_row_target_values[row_id] if counts else {}
        for name, count in counts.items():
            owners = [entry for entry in unit.entries if named_group(entry.label, groups) == name]
            matched = matched or bool(owners)
            if len(owners) > 1:
                self.code_shared.append((field, count, owners, [row_id]))
                for entry in owners:
                    entry.values[field] = None
            elif owners and owners[0].values[field] is None:
                owners[0].values[field] = count
                self.rows[owners[0]].add(row_id)
                self._drop(owners[0], field)
        return matched

    def _own_rows(self, rows: set[str], unit: Unit) -> bool:
        """병합된 수량 칸이 덮는 행이 모두 이 단위의 행인지 본다. 어느 단위도 가리키지 않은 행은 주택형·대상 칸이 비어
        위 행에 이어진 줄(같은 주택형의 두 번째 면적 줄)일 때만 이 단위의 행이다."""
        for row_id in rows - self.rows[unit]:
            values = self.selected.supply_row_values.get(row_id, {})
            if any(row_id in self.rows[other] for other in self.units) or values.get("housingType") or values.get("target"):
                return False
        return True

    def _share_row_counts(self, unit: Unit, row_id: str, span: set[str], recruited: int | None,
                          reserve: int | None) -> None:
        """수량 행 하나를 여러 대상이 함께 쓰면(공급표는 주택형마다, 임대조건만 가군·나군으로 나눈 표) 그 수는 모든 대상의 공통 수량이다.
        대상마다 수량 표의 다른 행을 가리키면 대상별 수가 따로 있을 수 있어 공통으로 두지 않는다."""
        count_table_rows = {row.id for table in self.selected.supply_tables
                            if any(field in table.columns for field in tables.COUNT_COLUMNS) for row in table.rows}
        if any((self.rows[entry] & count_table_rows) - span for entry in unit.entries):
            return
        for field, count in (("supplyHouseholdCount", recruited), ("reserveCount", reserve)):
            if count is None:
                continue
            self.code_shared.append((field, count, list(unit.entries), [row_id]))
            # 대상마다 같은 수를 복제한 값은 공통 수량이 대신한다.
            for entry in unit.entries:
                entry.values[field] = None

    def _target_counts(self, unit: Unit, count_rows: list[str]) -> None:
        """대상마다 수량 행이 있는 단위(인천석남 21A: 대학생·청년·주거급여 수급자 행)는 대상 이름이 적힌 행의 칸으로 대상별 모집수를 정한다.
        모집수 칸이 여러 대상 행에 걸쳐 병합되어 있으면(대학생·청년의 일반 공급 28) 그 칸을 나누지 않고, 그 칸을 함께 쓰는 대상들을
        한 공통 모집수로 둔다. 공통 모집수는 그 대상들의 자기 칸과 함께 쓰는 칸의 합이다(5 + 23 + 28 = 56, 사용자 결정).
        단위 모집수는 모든 칸의 합이다. 대상과 수량 행을 하나씩 맞추지 못하거나, 다른 단위 행이 섞이거나, 읽지 못한 칸이 있으면 정하지 않는다.
        모집호수 열이나 우선·일반 공급 열이 있는 표만 본다. 당첨자·예비자로 나눈 표는 예비자 수를 대상별로 정해야 하고 그 표의
        모집호수 '계'는 둘의 합이라 다루지 않는다. 예비자만 모집하는 표(입주자가 모두 0)는 대상별 예비자 수가 대상별 모집수다."""
        selected = self.selected
        entries = unit.entries
        # 같은 이름의 대상 여럿(청년 소득(×)·소득(○) 금액 구간)은 공급표의 대상 행 하나를 함께 쓴다. 그 행의 수는 그 대상들의 공통 수량이다.
        owners: dict[str, set[int]] = {}
        for at, entry in enumerate(entries):
            # 임대조건표에서만 소득으로 나눈 대상(청년(소득 있음))은 공급표의 청년 행을 쓴다.
            name = normalize_source_text(re.sub(r"\(소득 (?:있음|없음)\)$", "", entry.label or ""))
            own = [row_id for row_id in count_rows if row_id in self.rows[entry] and name
                   and normalize_source_text(selected.supply_row_values[row_id].get("target", "")) in (name, normalize_source_text(entry.label))]
            if len(own) != 1:
                return
            owners.setdefault(own[0], set()).add(at)
        for owned in owners.values():
            # 한 행을 함께 쓰는 대상들은 신청 조건(구간)으로만 갈린다. 조건이 없거나 같으면 어느 대상의 수인지 정할 수 없다.
            conditions = [entries[at].values.get("applicationCondition") for at in owned]
            if len(owned) > 1 and (None in conditions or len(set(conditions)) != len(conditions)):
                return
        table = _table_of(count_rows[0], selected)
        if set(owners) != set(count_rows) or table is None \
                or any(_table_of(row_id, selected) is not table for row_id in count_rows) \
                or any(set(count_rows) & set(self._own_count_rows(other)) for other in self.units if other is not unit):
            return
        if reserve_only_table(table):
            fields = ("reserveCount",)  # 예비자만 모집하는 표: 대상별 모집수는 대상별 예비자 수다.
        elif TOTAL in table.columns and "supplyHouseholdCount" not in table.columns and "reserveCount" not in table.columns:
            fields = (TOTAL,)
        elif "priorityCount" in table.columns and "generalCount" in table.columns:
            fields = ("priorityCount", "generalCount")
        else:
            return
        ids = [row.id for row in table.rows]
        own_counts = dict.fromkeys(range(len(entries)), 0)
        spans: dict[tuple[str, int], tuple[int, set[int], list[str]]] = {}
        for row_id, owned in owners.items():
            at = ids.index(row_id)
            for field in fields:
                column = table.columns[field]
                start, end = table.column_span(at, column)
                value = count_or_dash(table.cells[start][column] if column < len(table.cells[start]) else None)
                members = set().union(*(owners.get(ids[position], {None}) for position in range(start, end + 1)))
                if value is None or None in members:
                    return
                if start == end and len(owned) == 1:
                    own_counts[next(iter(owned))] += value
                else:
                    spans[(field, start)] = (value, members, ids[start:end + 1])
        components = [{at} for at in range(len(entries))]
        for _, members, _ in spans.values():
            joined = [component for component in components if component & members]
            components = [component for component in components if not component & members] + [set().union(*joined)]
        for component in components:
            shared = [(value, rows) for value, members, rows in spans.values() if members & component]
            count = sum(own_counts[at] for at in component) + sum(value for value, _ in shared)
            if len(component) == 1:
                entry = entries[next(iter(component))]
                # 예비자만 모집하는 표에서 모델이 옮긴 입주자 칸(0)은 대상별 예비자 수로 바꾼다.
                if entry.values["supplyHouseholdCount"] is None \
                        or (fields == ("reserveCount",) and entry.values["supplyHouseholdCount"] == 0):
                    entry.values["supplyHouseholdCount"] = count
                self._confirm(entry, supplyHouseholdCount=count)
                continue
            rows = sorted({row_id for row_id, owned in owners.items() if owned & component}
                          | {row_id for _, span_rows in shared for row_id in span_rows}, key=ids.index)
            self.code_shared.append(("supplyHouseholdCount", count, [entries[at] for at in sorted(component)], rows))
            for at in component:
                entries[at].values["supplyHouseholdCount"] = None
        total = sum(own_counts.values()) + sum(value for value, _, _ in spans.values())
        self._confirm(unit, **{TOTAL: total})
        unit.values.setdefault(TOTAL, total)

    def _fill_block_counts(self, unit: Unit, house_type_unit: "_HouseTypeUnit") -> None:
        """주택타입 여럿을 묶은 주택형 단위(84 = 84A·84B…)의 모집수는 주택타입 행마다 따로 적힌 모집수의 합이다(사용자 결정).
        예비자 수도 같은 행들의 합이다. 수량 칸이 그 주택형의 주택타입 행 전체에 걸쳐 하나로 병합되면(84 = 84A·84B의
        당첨자 103·예비자 100) 그 칸이 주택형의 모집수다. 여러 주택형에 걸쳐 병합된 칸은 주택형 모집수가 아니라 함께 쓰는 수다. 단지 주택타입은 세부 타입마다 따로 두고 이 합은 공고 단위 한 줄에만 둔다.
        그 밖에 병합된 공통 수량 칸이 섞이거나, 한 타입이라도 수가 없거나, 다른 단위도 그 행의 수량을 가리키면 정하지 않는다.
        합은 block_counts에 두어 원문 대조가 그 값을 확인된 값으로 본다. 모델이 낸 값은 바꾸지 않는다.
        합을 정하지 못한 필드는 None으로 두어, 모델이 낸 한 타입의 수(84A 41)도 원문 대조에서 미확인이 된다.
        근거 행은 넓히지 않는다. 다른 주택타입 행의 면적·금액 칸으로 다른 값이 통과하지 않게 수량만 이 합과 대조한다."""
        selected = self.selected
        block_counts = self.block_counts[unit] = dict.fromkeys(_COUNT_FIELDS)
        start = house_type_unit.rows[0]
        block = sorted((row_id for row_id in selected.supply_row_values
                        if (row := _house_type_row(row_id, selected)) is not None and row.start == start.start),
                       key=lambda row_id: int(row_id.rsplit(":R", 1)[1]))
        if len(block) != start.block_size or any(set(block) & self._count_rows(self.rows[other], other)
                                                 for other in self.units if other is not unit):
            return
        if all(_merged_count_rows(row_id, selected) == {row_id} for row_id in block):
            rows = block
        elif _counts_merged_over(block, selected):
            rows = block[:1]
        else:
            return
        # 예비자만 모집하는 표(금회 예비입주자 모집 호수)는 그 예비자 수가 모집수다(_recruited).
        recruited = [_recruited(row_id, selected) for row_id in rows]
        reserves = [count_cell(selected.supply_row_values[row_id].get("reserveCount")) for row_id in rows]
        if any(count is None for count in recruited):
            return
        counts = {TOTAL: sum(recruited), "supplyHouseholdCount": sum(recruited)}
        if all(count is not None for count in reserves):
            counts["reserveCount"] = sum(reserves)
        block_counts.update(counts)
        if TOTAL not in unit.values or _copied_entrant_zero(unit.values[TOTAL], rows[0], selected):
            unit.values[TOTAL] = counts[TOTAL]
        if len(unit.entries) != 1:
            return
        entry = unit.entries[0]
        if entry.values["supplyHouseholdCount"] is None \
                or _copied_entrant_zero(entry.values["supplyHouseholdCount"], rows[0], selected):
            entry.values["supplyHouseholdCount"] = counts["supplyHouseholdCount"]
        if entry.values["reserveCount"] is None and "reserveCount" in counts:
            entry.values["reserveCount"] = counts["reserveCount"]
            self._drop(entry, "reserveCount")

    def _rows_with_counts(self, unit: Unit) -> list[str]:
        """단위가 가리킨 행 가운데 수량이 적힌 행"""
        return [row_id for row_id in sorted(self.rows[unit])
                if any(count_cell(self.selected.supply_row_values.get(row_id, {}).get(field)) is not None for field in tables.COUNT_COLUMNS)
                or any(field in cells for cells in self.selected.supply_row_target_values.get(row_id, {}).values() for field in _TARGET_COUNTS)]

    def _own_count_rows(self, unit: Unit) -> list[str]:
        """수량 행에서 다른 주택형이 적힌 행을 뺀다. 이 단위의 수량 행이 따로 있으면 그 행은 세로로 병합된 칸(입주예정)의 근거로만 가리킨
        것이다(LH 49번). 따로 없으면 그 행의 수량을 함께 쓰는 것일 수 있어 남긴다."""
        rows = self._rows_with_counts(unit)
        own = self._count_rows(set(rows), unit)
        return [row_id for row_id in rows if row_id in own] or rows

    def _count_rows(self, rows: set[str], unit: Unit) -> set[str]:
        """단위·대상이 가리키는 행 가운데 그 수량을 읽을 수 있는 행. 주택형 칸에 다른 단위의 주택형이 적힌 행은 병합된 공급대상·단지
        칸의 근거로만 가리킨 행이라(울산다운2 55AS가 55A 행의 공급대상 칸을 함께 씀) 그 행의 수량은 이 단위 것이 아니다.
        이름이 원문 칸과 조금 달라도(21A형) 다른 단위 이름과 같다고 확인되지 않은 행은 남겨 병합 수량 검사를 건너뛰지 않는다."""
        own = normalize_source_text(self._confirmed_text(unit, "name"))
        others = {normalize_source_text(self._confirmed_text(other, "name")) for other in self.units
                  if other is not unit} - {own, ""}
        values = self.selected.supply_row_values
        return {row_id for row_id in rows
                if normalize_source_text(values.get(row_id, {}).get("housingType", "")) not in others}

    def _leave_merged_cells_unconfirmed(self, unit: Unit) -> None:
        """대상의 수량 칸이 그 대상 밖의 행까지 병합된 칸이면(대학생·청년이 함께 쓰는 일반 공급 28) 여러 대상의 공통 수량이다.
        병합이 시작된 행에는 그 칸 값이 그대로 있어, 코드가 대상 수를 정하지 못했을 때 모델이 낸 5 + 28이 대학생 몫으로
        확인되지 않게 그 대상의 수량은 어떤 값도 확인된 값으로 보지 않는다.
        주택타입 행 전체에 병합된 칸에서 주택형의 수를 정했으면(_fill_block_counts) 그 칸은 그 주택형의 것이라 그대로 둔다.
        모델이 주택형 칸이 시작하는 행만 가리켜도 같다."""
        for entry in unit.entries:
            block_counts = {name: count for name, count in self._block_confirmed(unit, entry).items() if count is not None}
            confirmed = {**block_counts, **self.confirmed.get(entry, {})}
            for row_id in sorted(self._count_rows(self.rows[entry], unit)):
                table = _table_of(row_id, self.selected)
                if table is None:
                    continue
                ids = [row.id for row in table.rows]
                for field in tables.COUNT_COLUMNS:
                    if field not in table.columns:
                        continue
                    start, end = table.column_span(ids.index(row_id), table.columns[field])
                    spanned = {ids[at] for at in range(start, end + 1) if not table.is_conversion_line(at)}
                    if spanned <= self.rows[entry]:
                        continue
                    # 모집수는 당첨자 칸에서 읽어 예비자 칸만 병합되면 예비자 수만 정하지 못한다. 당첨자 열 없이 모집호수 '계'만
                    # 있는 표는 계에서 예비자를 빼 모집수를 정하므로(recruitment_count) 예비자 칸이 병합되면 모집수도 정하지 못한다.
                    sum_only = TOTAL in table.columns and "supplyHouseholdCount" not in table.columns
                    if field == TOTAL and "reserveCount" in table.columns and not sum_only:
                        continue  # 당첨자·예비자를 나눈 표의 계는 모집수를 정하는 데 쓰지 않는다.
                    affected = ("supplyHouseholdCount",) if field != "reserveCount" \
                        else ("supplyHouseholdCount", "reserveCount") if sum_only else ("reserveCount",)
                    self._confirm(entry, **{name: None for name in affected if name not in confirmed})

    def _area_from_source_cells(self, unit: Unit) -> None:
        """모델이 전용면적을 빠뜨린 단위는 그 단위가 가리키는 원문 표 칸의 전용면적이 하나로 정해지면 그 값을 쓴다.
        단위를 (단지, 전용면적)으로 기존 공급행·주택형에 잇기 때문에 면적이 비면 관리자가 직접 맞춰야 한다.
        세부 주택형을 둔 단위와, 같은 행에서 값이 서로 달라 비운 면적(None)은 채우지 않는다."""
        if unit.house_types or unit.parts or "exclusiveArea" in unit.values:
            return
        areas = set()
        wanted, complex_name = (normalize_source_text(self._confirmed_text(unit, name)) for name in ("name", "complexName"))
        for row_id in self.rows[unit]:
            values = self.selected.supply_row_values.get(row_id, {})
            # 단지명만 이어받으려고 가리킨 위 행처럼 다른 주택형이 적힌 행의 면적은 이 단위의 면적이 아니다.
            # 주택타입마다 뽑은 단위(84A)는 그 행의 주택타입 칸이 표기와 같다. 주택형 열에 이 단지의 이름을 적은 행은 이 단위의 행이다.
            if wanted and values.get("housingType") and normalize_source_text(values["housingType"]) not in (wanted, complex_name) \
                    and normalize_source_text(values.get("houseType", "")) != wanted:
                continue
            try:
                areas.add(float(tables.type_area_cell(str(values.get("exclusiveArea", "")), "exclusiveArea")
                                .replace(",", "").strip()))
            except ValueError:
                continue
        if not areas and wanted:
            # 모델이 임대조건표 행만 가리키면 그 행에는 면적 칸이 없다. 공급표에서 형명이 같은 행의 면적이 하나면 그 값이다.
            # 그 행 ID를 단위 원문 행에 더해야 뒤의 원문 대조가 면적을 지우지 않는다.
            found = {}
            for row_id, values in self.selected.supply_row_values.items():
                # 다단지 공고에서 다른 단지의 같은 형명 행 면적을 가져오지 않는다. 단지명 칸이 있는 행은 같은 단지만 본다.
                if complex_name and values.get("complexName") \
                        and normalize_source_text(values["complexName"]) != complex_name:
                    continue
                if normalize_source_text(values.get("housingType", "")) == wanted:
                    try:
                        found[row_id] = float(str(values.get("exclusiveArea", "")).replace(",", "").strip())
                    except ValueError:
                        continue
            if len(set(found.values())) == 1:
                self.rows[unit].update(found)
                areas = set(found.values())
        if len(areas) == 1:
            unit.values["exclusiveArea"] = areas.pop()
        elif not areas and wanted:
            self._area_from_complex_overview(unit, wanted)

    def _area_from_complex_overview(self, unit: Unit, wanted: str) -> None:
        """금회 모집표에 면적 열이 없으면 단지 현황표에서 이 주택형의 면적을 가져온다(익산 행복주택 16형). 현황표에 단지 이름이 있으면 같은
        단지의 면적만 쓰고, 없을 수 있어 단지가 하나인 공고에서만 쓴다."""
        found = [area for area in self.selected.type_areas if normalize_source_text(area.housing_type) == wanted
                 and (not area.complex_name or normalize_source_text(area.complex_name) == normalize_source_text(unit.complex_name or ""))]
        if len({area.area for area in found}) != 1 or len({normalize_source_text(other.complex_name or "") for other in self.units}) != 1:
            return
        unit.values["exclusiveArea"] = found[0].area
        self._confirm(unit, exclusiveArea=found[0].area)
        self.cites.append(Cite(unit, "exclusiveArea", found[0].page, found[0].text))

    # ---------- 값 정리·근거 ----------

    def _finish(self, unit: Unit) -> None:
        """단위 값을 계약의 수로 정리하고(면적은 소수, 수량은 정수), 단위·대상마다 원문 행 근거를 단다."""
        unit.values = {**{name: _compact_number(unit.values.get(name), name) for name in _ROW_FIELDS},
                       "expectedMoveInMonth": unit.values.get("expectedMoveInMonth")}
        subtypes = _subtype_values(self.table_subtypes[unit]) or unit.house_types
        unit.house_types = [{"name": subtype.get("name"), **{name: subtype.get(name) for name in AREA_FIELDS}}
                            for subtype in subtypes]
        row_ids = sorted(self.rows[unit])
        self.cites += self._cites(unit, "", row_ids)
        self.cites += self._value_cites(unit, None, _ROW_FIELDS, row_ids)
        for entry in unit.entries:
            row_ids = sorted(self.rows[entry])
            self.cites += self._cites(entry, "", row_ids)
            self.cites += self._value_cites(entry, entry.label, _TARGET_VALUE_FIELDS, row_ids)

    def _cites(self, owner: object, name: str, row_ids: list[str]) -> list[Cite]:
        return [Cite(owner, name, page, quote) for page, quote in _quotes(row_ids, self.selected)]

    def _value_cites(self, owner: Unit | Entry, label: object, fields: tuple[str, ...], row_ids: list[str]) -> list[Cite]:
        """단위·대상 근거는 여러 쪽(공급표·임대조건표)에 걸칠 수 있다. 화면은 같은 경로의 첫 근거를 쓰므로,
        값마다 그 칸이 적힌 행만 가리키는 근거를 따로 둔다(보증금 근거가 공급표 쪽을 가리키지 않게)."""
        if len({row_id.split(":")[0] for row_id in row_ids}) <= 1:
            return []  # 근거가 한 쪽뿐이면 단위·대상 근거가 이미 그 쪽을 가리킨다. 근거 개수 상한(화면 5000개)을 아낀다.
        selected = self.selected
        result = []
        for name in fields:
            value = owner.values.get(name)
            if value is None:
                continue
            cells = {row_id: target_cells(label, row_id, selected.supply_row_values, selected.supply_row_target_values,
                                          owner.values.get("applicationCondition"))
                     for row_id in row_ids}
            ids = [row_id for row_id, cell in cells.items() if cell.get(name)]
            # 이름을 이어받으려고 넣은 다른 줄(예: 소득 없음 줄)도 같은 열에 값이 있어, 값이 실제로 맞는 줄을 먼저 쓴다.
            matching = [row_id for row_id in row_ids if source_cell_matches(value, cells[row_id], name)]
            result += self._cites(owner, name, matching or ids)[:1]
        return result

    def _cite_conditions(self, named_rows: NamedRows) -> None:
        """신청 조건(소득 1구간, 소득無)에 원문 행 근거를 단다. 근거가 없으면 관리자가 조건마다 공고문과 대조해야 한다.
        그 대상의 보증금과 월세가 그 조건을 적은 행이나 열에 있을 때만 확인한 것으로 본다. 이름과 조건이 같은 대상은 공급표에서 하나라,
        그 대상을 쓰는 주택형 가운데 하나라도 확인하지 못하면 달지 않는다."""
        found: dict[tuple, list[tuple[Entry, str | None]]] = {}
        for unit in self.units:
            for entry in unit.entries:
                if condition := entry.values.get("applicationCondition"):
                    found.setdefault((entry.label or "", condition), []).append((entry, self._condition_row(entry, named_rows)))
        for uses in found.values():
            if all(row_id for _, row_id in uses):
                self.cites += self._cites(uses[0][0], "applicationCondition", [uses[0][1]])

    def _condition_row(self, entry: Entry, named_rows: NamedRows) -> str | None:
        """이 대상의 보증금과 신청 조건을 함께 적은 행. 보증금이나 월세가 없거나 그런 행에 없으면 None이다."""
        rows = [next((row_id for row_id in sorted(self.rows[entry]) if named_rows.has_amount_under_condition(row_id, entry, name)), None)
                for name in ("rentalDeposit", "monthlyRent")]
        return rows[0] if all(rows) else None

    def _complexes(self) -> dict:
        """단위의 단지명마다 단지 하나. 단지 값(소재지·세대수·주차)은 그 단지 단위들의 원문 행 칸이 하나로 정해질 때만 둔다.
        원문에서 확인하지 못한 단지명은 여기 싣지 않고, 남길지는 본문 단계의 단지를 아는 merge가 정한다."""
        names: list[str] = []
        for unit in self.units:
            add_complex_name(names, self._confirmed_text(unit, "complexName"))
        complexes, unresolved, evidence = [], [], []
        for name in names:
            row_ids = set()
            values = {"totalHouseholdCount": set(), "parkingCount": set()}
            addresses: dict[str, str] = {}
            for unit in self.units:
                if complex_key(self._confirmed_text(unit, "complexName")) != complex_key(name):
                    continue
                row_ids.update(self.rows[unit])
                for row_id in self.rows[unit]:
                    cells = self.selected.supply_row_values.get(row_id, {})
                    for field in values:
                        parsed = _integer_cell(cells.get(field))
                        if parsed is not None:
                            values[field].add(parsed)
                    address = normalize_address(cells.get("address"))
                    if address:
                        addresses.setdefault(address_key(address), address)
            path = f"complexes[{len(complexes)}]"
            record = {"sourceComplexName": name, "address": next(iter(addresses.values())) if len(addresses) == 1 else None}
            if len(addresses) > 1:
                unresolved.append({"path": f"{path}.address", "reason": "공급 표의 같은 단지 소재지가 서로 달라 미확인으로 남김"})
            for field, candidates in values.items():
                record[field] = next(iter(candidates)) if len(candidates) == 1 else None
                if len(candidates) > 1:
                    unresolved.append({"path": f"{path}.{field}", "reason": "공급 표의 같은 단지 값이 서로 달라 미확인으로 남김"})
            complexes.append(record)
            evidence += [{"path": path, "page": page, "quote": quote}
                         for page, quote in _quotes(sorted(row_ids), self.selected)]
        return {"data": {"complexes": complexes, "unresolvedFields": deduplicate(unresolved)},
                "notApplicable": [], "evidence": evidence}

    # ---------- 함께 쓰는 수량 ----------

    def _shared_counts(self, named_rows: NamedRows) -> None:
        """여러 칸이 함께 쓰는 수량 칸을 원문과 대조해 싣는다. 확인하지 못한 수도 미확인으로 남기고 싣되, 예비자를 더한 모집수는
        싣지 않는다(source_check.adds_reserve). 함께 쓰는 칸 모두의 행일 수 있는 행의 원문 칸으로만 확인한다. 초안의 공통 수량(병합 칸) 다음에 코드가 원문 칸에서 정한 공통 수량이다."""
        selected = self.selected
        code_owners = {(entry, field) for field, _, entries, _ in self.code_shared for entry in entries}
        reserve_only: list[Shared] = []
        for shared in self.draft.shared:
            field = shared.field
            count = _compact_number(shared.count, field)
            row_ids = list(dict.fromkeys(shared.row_ids))
            owners, units = [], []
            for cell in shared.cells:
                owner = self.unit_of[cell] if field == TOTAL else self.entry_of[cell]
                if owner is not None and all(owner is not known for known in owners):
                    owners.append(owner)
                    units.append(self.unit_of[cell])
            joined = len(owners) < 2 and all(unit in self.joined for unit in units)
            if joined and all(owner.values.get(field) is not None for owner in owners):
                continue  # 모집 칸을 함께 쓰는 주택형들로 묶은 단위의 공통 수량이다. 묶은 단위의 수량은 원문 칸에서 읽었다.
            if any((owner, field) in code_owners for owner in owners):
                continue  # 같은 대상의 공통 수량은 원문 칸에서 읽은 값(아래)을 쓴다.
            shared_rows = set(row_ids).intersection(*(named_rows.of(owner, unit, self.rows[owner] | set(row_ids), field)
                                                      for owner, unit in zip(owners, units)))
            supported = count is not None and any(all(source_cell_matches(count, target_cells(
                getattr(owner, "label", None), row_id, selected.supply_row_values, selected.supply_row_target_values,
                owner.values.get("applicationCondition")), field) for owner in owners) for row_id in shared_rows)
            if len(owners) < 2 and not joined or not supported:
                for owner in owners:
                    self._find(owner, field, "공통 수량을 같은 의미의 원문 표 열에서 확인하지 못함")
            if count is None or not owners or not supported and field in HOUSEHOLD_COUNTS and any(
                    adds_reserve(count, selected.supply_row_values.get(row_id, {})) for row_id in row_ids):
                continue
            if len(owners) < 2:
                # 여러 칸이 한 단위·대상으로 모였다. 함께 쓸 다른 칸이 없으므로 그 단위·대상의 수다.
                if owners[0].values.get(field) is None:
                    owners[0].values[field] = count
                if joined and field == TOTAL and units[0].entries[0].values.get("supplyHouseholdCount") is None:
                    units[0].entries[0].values["supplyHouseholdCount"] = count  # 묶은 단위의 대상은 하나뿐이라 단위 모집수가 그 대상의 수다.
                continue
            page_match = next((match for row_id in row_ids if (match := re.match(r"P(\d+):T\d+:R\d+", row_id))), None)
            page = int(page_match.group(1)) if page_match else None
            quote_ids = [row_id for row_id in row_ids if re.match(rf"P{page}:T\d+:R\d+", row_id)] if page else []
            quote = " ".join(selected.supply_row_text.get(row_id, "").strip() for row_id in quote_ids)[:500]
            if page is None or not quote:
                for owner in owners:
                    self._find(owner, field, "공통 수량의 원문 쪽과 인용을 만들지 못함")
            self._add_shared(field, count, owners, page, quote, supported)
            if supported and self._reserve_only_rows(row_ids):
                reserve_only.append(self.shared[-1])
        for field, count, entries, row_ids in self.code_shared:
            page = int(re.match(r"P(\d+):", row_ids[0]).group(1))
            quote = " ".join(selected.supply_row_text.get(row_id, "").strip() for row_id in row_ids
                             if row_id.startswith(f"P{page}:"))[:500]
            self._add_shared(field, count, list(entries), page, quote)
            if self._reserve_only_rows(row_ids):
                reserve_only.append(self.shared[-1])
        self._pair_reserve_only_counts(reserve_only)

    def _pair_reserve_only_counts(self, reserve_only: list[Shared]) -> None:
        """예비자만 모집하는 표의 수는 모집수이자 예비자 수다(사용자 결정). 한쪽으로만 실린 수를 다른 쪽도 같은 수로 싣는다.
        reserve_only는 그런 표에서 확인한 공통 수량이다. 다른 쪽 수를 이미 말하는 칸은 그대로 둔다."""
        kinds = (("supplyHouseholdCount", "reserveCount"), ("reserveCount", "supplyHouseholdCount"))
        for shared in reserve_only:
            units = [unit for unit in self.units if unit in shared.owners or any(entry in shared.owners for entry in unit.entries)]
            entries = [entry for unit in units for entry in unit.entries if unit in shared.owners or entry in shared.owners]
            other = next(other for name, other in kinds if COUNT_KINDS[name] == shared.kind)
            if not any(self._count_told(unit, entry, other, shared.count) for unit in units for entry in unit.entries if entry in entries):
                for entry in entries:  # 모델이 그 칸의 수를 대상 하나에만 적었어도 함께 쓰는 수다.
                    entry.values[other] = None
                self._add_shared(other, shared.count, entries, shared.page, shared.quote)
        for unit in self.units:
            for entry in unit.entries:
                for name, other in kinds:
                    count = entry.values.get(name)
                    if count is not None and not self._count_told(unit, entry, other) and self._reserve_only_rows(self.rows[entry]):
                        entry.values[other] = count
                        self._drop(entry, other, RESERVE_MISSING)

    def _count_told(self, unit: Unit, entry: Entry, name: str, besides: int | None = None) -> bool:
        """대상의 모집수·예비자 수를 대상 값(besides와 다른 수)이나 단위 모집수, 공통 수량이 이미 말하는지"""
        return entry.values.get(name) not in (None, besides) or name == "supplyHouseholdCount" and unit.values.get(TOTAL) is not None \
            or any(shared.kind == COUNT_KINDS[name] and (unit in shared.owners or entry in shared.owners) for shared in self.shared)

    def _reserve_only_rows(self, row_ids: Iterable[str]) -> bool:
        """행들의 수량표가 모두 예비자만 모집하는 표인지"""
        counted = [table for row_id in row_ids if (table := _table_of(row_id, self.selected)) is not None
                   and any(field in table.columns for field in tables.COUNT_COLUMNS)]
        return bool(counted) and all(reserve_only_table(table) for table in counted)

    def _add_shared(self, field: str, count: int, owners: list, page: int | None, quote: str,
                    confirmed: bool = True) -> None:
        """공통 수량 하나를 싣고, 공통 수량이 대신하는 '예비자 모집수 미확인'을 지운다."""
        self.shared.append(Shared(COUNT_KINDS[field], count, owners, page, quote, confirmed))
        for owner in owners:
            self._drop(owner, field, RESERVE_MISSING)

    # ---------- 원문 대조 ----------

    def _check_source(self, named_rows: NamedRows) -> list[tuple[Unit | Entry, str]]:
        """단위·대상마다 근거와 값을 원문과 대조한다(source_check). 근거를 확인하지 못한 단위·대상과 그 사유를 돌려준다."""
        failures = []
        for unit in self.units:
            for owner in (unit, *unit.entries):
                cite = next((cite for cite in self.cites if cite.owner is owner and not cite.field), None)
                confirmed = {**self._block_confirmed(unit, owner), **self.confirmed.get(owner, {})}
                findings, failure = check_source(owner, unit, self.rows[owner], cite, named_rows, confirmed)
                # 비워 둔 이유를 이미 적은 값(supply_grouping의 금액)과 다른 수가 대신하는 모집수에는 비어 있다는 말을 더하지 않는다.
                told = {finding.field for finding in self.findings if finding.owner is owner}
                if self._recruitment_told(unit, owner):
                    told |= {TOTAL, "supplyHouseholdCount"}
                self.findings += [finding for finding in findings
                                  if finding.reason not in (MISSING_AMOUNT, MISSING_AREA, MISSING_COUNT) or finding.field not in told]
                if failure is not None:
                    failures.append((owner, failure))
        return failures

    def _recruitment_told(self, unit: Unit, owner: Unit | Entry) -> bool:
        """비어 있는 모집수를 단위 모집수나 공통 수량이 말해 주는지. 예비자만 모집하는 표에서는 예비자 수가 모집수를 말한다."""
        kinds = {shared.kind for shared in self.shared if any(known is unit or known is owner for known in shared.owners)}
        if unit.values.get(TOTAL) is not None or COUNT_KINDS[TOTAL] in kinds:
            return True
        return (owner.values.get("reserveCount") is not None or COUNT_KINDS["reserveCount"] in kinds) \
            and self._reserve_only_rows(self.rows[owner])

    def _confirm_homes_by_declared_total(self) -> None:
        """수량 칸 없는 호수별 표는 집 한 줄이 모집 1호다. 표에는 그 1이 적혀 있지 않지만, 공고문이 적은 총 공급호수가 집 수와 같으면
        확인된 모집수로 본다. 총 공급호수가 없거나 다르면 값은 두고 미확인으로 남긴다."""
        values = self.selected.supply_row_values
        homes = [unit for unit in self.units if self.rows[unit] and all(
            "unitNumber" in values.get(row_id, {}) and not any(field in values[row_id] for field in tables.COUNT_COLUMNS)
            for row_id in self.rows[unit])]
        if len(homes) != len(self.units) or len(homes) != self.selected.declared_total:
            return
        for unit in homes:
            self._confirm(unit, **{TOTAL: 1})
            if len(unit.entries) == 1:
                self._confirm(unit.entries[0], supplyHouseholdCount=1)

    def _block_confirmed(self, unit: Unit, owner: Unit | Entry) -> dict:
        """주택타입 행마다 적힌 모집수의 합은 원문 칸 하나에는 없지만 그 행들에서 확인한 값이다. 대상이 여럿이면 주택타입 행 합을
        대상별로 나눌 근거가 없어, 한 타입 칸(41)과 맞아도 대상 수량으로 확인하지 않는다."""
        counts = self.block_counts.get(unit, {})
        if owner is unit:
            return {name: value for name, value in counts.items() if name == TOTAL}
        if len(unit.entries) == 1:
            return {name: value for name, value in counts.items() if name != TOTAL}
        return {"supplyHouseholdCount": None, "reserveCount": None} if counts else {}

    def _settle_unconfirmed_shared(self) -> None:
        """확인하지 못한 공통 수량의 단위·대상이 같은 수량을 따로 가지거나, 여러 단위에 걸친 공통 모집수의 단위에 모집수가 있으면 공통
        수량을 뺀다. 함께 두면 같은 수를 두 번 세거나, 공급표가 단위의 확인한 모집수를 버린다(supply_sheet._shared_quotas)."""
        def has_own(shared: Shared) -> bool:
            units = [unit for unit in self.units if any(owner is entry for owner in shared.owners for entry in unit.entries)]
            if shared.kind == COUNT_KINDS[TOTAL] and len(units) > 1 and any(unit.values.get(TOTAL) is not None for unit in units):
                return True
            return any(owner.values.get(TOTAL if isinstance(owner, Unit) else name) is not None
                       for name in _TARGET_COUNTS if COUNT_KINDS[name] == shared.kind for owner in shared.owners)
        self.shared = [shared for shared in self.shared if shared.confirmed or not has_own(shared)]

    def _settle_unconfirmed_counts(self, unit: Unit) -> None:
        """주택타입 행들의 모집수 합에 예비자 합을 더한 모집수는 비운다(source_check.adds_reserve와 같은 규칙).
        확인하지 못한 대상 모집수(여러 대상의 공통 수량 포함)와 단위 모집수가 서로 맞지 않으면 확인한 쪽만 남긴다. 둘을 함께 두면
        공급표가 차이를 '전체'의 나머지 모집수로 만들어(supply_sheet._rest_quota) 원문에 없는 수가 생기거나, 확인한 단위 모집수를
        버린다."""
        name = "supplyHouseholdCount"
        block = self.block_counts.get(unit, {})
        if block.get(name) is not None and block.get("reserveCount"):
            for owner, field in ((unit, TOTAL), *((entry, name) for entry in unit.entries)):
                if owner.values.get(field) == block[name] + block["reserveCount"]:
                    owner.values[field] = None
        total = unit.values.get(TOTAL)
        counts = [entry.values[name] for entry in unit.entries if entry.values[name] is not None]
        counts += [shared.count for shared in self.shared if shared.kind == COUNT_KINDS[name]
                   and all(any(owner is entry for entry in unit.entries) for owner in shared.owners)]
        if total is None or not counts or sum(counts) == total:
            return
        unsure = {finding.owner for finding in self.findings if finding.field in (name, TOTAL)}
        if unit in unsure:
            unit.values[TOTAL] = None
            return
        for entry in unit.entries:
            if entry in unsure:
                entry.values[name] = None
        self.shared = [shared for shared in self.shared if shared.confirmed or shared.kind != COUNT_KINDS[name]
                       or not all(any(owner is entry for entry in unit.entries) for owner in shared.owners)]

    def _blank_wrong_name_of_another_target(self, unit: Unit) -> None:
        """확인하지 못한 이름이 같은 주택형의 다른 대상과 같을 때, 그 대상이 원문에서 확인한 이름이거나 이 행의 원문 대상 칸에 다른
        이름이 적혀 있으면(신혼부부 행에 청년) 이 이름을 비운다.
        이름과 신청 조건이 같은 대상은 공급표에서 한 칸이라, 두면 두 행의 모집수가 더해지고 한 행의 금액이 사라진다."""
        def key(entry: Entry) -> tuple[str, str]:
            return normalize_source_text(entry.label or ""), str(entry.values.get("applicationCondition") or "")
        unsure = {finding.owner for finding in self.findings if finding.field == "label"}
        for entry in unit.entries:
            if not entry.label or entry not in unsure:
                continue
            same = [other for other in unit.entries if other is not entry and key(other) == key(entry)]
            if any(other not in unsure for other in same) or same and source_texts(
                    "target", list(self.rows[entry]), self.selected.supply_row_values, self.selected.supply_row_target_values):
                entry.label = ""

    def _tell_lost_amounts(self, unit: Unit) -> None:
        """이름과 신청 조건이 같은 대상은 공급표에서 한 칸이고 그 칸에는 첫 대상의 금액만 남는다. 뒤 대상의 금액이 다르면 알린다."""
        first: dict[tuple, Entry] = {}
        for entry in unit.entries:
            kept = first.setdefault((entry.label or "", entry.values.get("applicationCondition") or ""), entry)
            for name in AMOUNT_FIELDS:
                if entry.values.get(name) not in (None, kept.values.get(name)):
                    self._find(kept, name, "같은 공급대상의 다른 줄에 다른 금액이 있어 첫 금액을 미확인으로 남김")

    def _all_applicants_when_no_target_column(self, unit: Unit) -> None:
        """공급표·임대조건표에 공급대상 열이 없는 행은 신청자 구분이 없는 행이다. 대상이 하나면 모델이 지어낸 이름(일반) 대신
        LH 정제가 같은 행에 쓰는 '전체'로 두고 미확인으로 남기지 않는다. 대상 열이 있거나, 머리글을 읽지 못한 칸에 그 이름이 적혀
        있으면(SH 공급표의 일반·주거약자, _written_in_unread_cell) 지어낸 이름이 아니라 그대로 두고 미확인으로 남긴다.
        원문 대조가 끝난 뒤에 정한다. '전체'는 원문 칸에 없는 값이라 대조하면 미확인이 되기 때문이다."""
        if len(unit.entries) != 1:
            self._all_applicants_split_by_condition(unit)
            return
        entry = unit.entries[0]
        if entry.label and not any(finding.owner is entry and finding.field == "label" for finding in self.findings):
            return
        row_ids = self.rows[unit] | self.rows[entry]
        values = self.selected.supply_row_values
        # 입력 표에 없는 행 ID만 가진 항목은 표 구조를 모르므로 대상 열이 없다고 볼 수 없다. 금액 열을 신청자 묶음(가군·나군)으로
        # 나눈 표도 대상이 있는 표다.
        if not row_ids or any(row_id not in values for row_id in row_ids) \
                or any("target" in values[row_id] or self.selected.supply_row_target_values.get(row_id)
                       for row_id in row_ids):
            return
        if entry.label and entry.label != "전체" and any(self._written_in_unread_cell(entry.label, row_id) for row_id in row_ids):
            return
        entry.label = "전체"
        self._drop(entry, "label")

    def _all_applicants_split_by_condition(self, unit: Unit) -> None:
        """대상 열이 없고 금액만 소득 구간 머리글로 나뉜 행(매입임대)의 대상들은 이름이 아니라 신청 조건으로 갈린다. 조건마다 다른
        금액 묶음을 가리키고 이름이 모두 같으면 신청자 구분이 없는 행이라 이름을 '전체'로 둔다."""
        row_ids, values = self.rows[unit], self.selected.supply_row_values
        groups = self.selected.supply_row_target_values
        if any("target" in values.get(row_id, {}) for row_id in row_ids) or len({entry.label for entry in unit.entries}) != 1 \
                or unit.entries[0].label not in _NO_TARGET_NAMES:
            return
        # 모집호수 열을 신청 대상으로 나눈 표(일반 | 무장애 고령자)는 대상 구분이 있다. 일반만 뽑는 행도 '전체'가 아니다.
        if any("supplyHouseholdCount" in cells for row_id in row_ids for cells in groups.get(row_id, {}).values()):
            return
        for row_id in row_ids:
            amounts = [target_cells(None, row_id, {}, groups, entry.values.get("applicationCondition")) for entry in unit.entries]
            if row_id in groups and all(amounts) and len({str(cells) for cells in amounts}) == len(amounts):
                break
        else:
            return
        if any(self._written_in_unread_cell(unit.entries[0].label, row_id) for row_id in row_ids):
            return
        for entry in unit.entries:
            entry.label = "전체"
            self._drop(entry, "label")

    def _written_in_unread_cell(self, label: str, row_id: str) -> bool:
        """그 행에서 의미를 읽지 못한 열의 칸(위 행에서 병합돼 내려온 칸 포함)이 그 이름으로 시작하는가. '주거약자용'처럼 덧붙인 표기도 같다."""
        table = _table_of(row_id, self.selected)
        if table is None:
            cells = self.selected.supply_row_text.get(row_id, "").split("\t")
        else:
            index = next(at for at, row in enumerate(table.rows) if row.id == row_id)
            cells = [table.cells[start][column] for column in range(len(table.cells[index]))
                     if column not in table.columns.values()
                     and column < len(table.cells[start := table.column_span(index, column)[0]])]
        wanted = normalize_source_text(label)
        return any(normalize_source_text(cell or "").startswith(wanted) for cell in cells)

    def _tell_apart_same_names(self) -> None:
        """이름이 같은 단위(확인하지 못한 단지명이 같은 두 단지의 26.37)는 경고에서 가릴 수 있게 첫 원문 행의 자리를 이름에 붙인다.
        면적을 물려준 위 행처럼 다른 단위도 가진 행은 그 단위만의 행이 있으면 쓰지 않는다."""
        same_names: dict[str, list[Unit]] = {}
        for unit in self.units:
            same_names.setdefault(unit.label(), []).append(unit)
        for units in same_names.values():
            if len(units) < 2:
                continue
            for unit in units:
                others = set().union(*(self.rows[other] for other in units if other is not unit))
                row_ids = (self.rows[unit] - others) or self.rows[unit]
                places = sorted(tuple(int(number) for number in match.groups()) for row_id in row_ids
                                if (match := re.fullmatch(r"P(\d+):T(\d+):R(\d+)", row_id)))
                if places:
                    page, table, row = places[0]
                    unit.place = f"원본 {page}쪽 표 {table}의 {row}행"


@dataclass(frozen=True)
class _HouseTypeRow:
    """주택형(신청형) 열과 주택타입 열이 따로 있는 공급표의 주택타입 행 하나. start는 그 주택형 칸이 시작하는 행이다."""

    table: str
    row_id: str
    start: str
    housing_type: str
    house_type: str
    # 그 주택형 칸이 걸친 주택타입 수
    block_size: int

    @property
    def splits_block(self) -> bool:
        """이 행 하나만 가리키면 주택타입 단위 공급행이 분명하다. 주택형 칸이 시작하는 행이나 주택타입이 하나뿐인 주택형은
        주택형 단위 공급행도 그 행만 가리킬 수 있어 표 안 다른 공급행의 단위를 따른다."""
        return self.block_size > 1 and self.start != self.row_id


# 표 위 글에 적은 동(가동, A동, 101동)
_WING = re.compile(r"(?<![가-힣A-Z0-9])(?:[가-하]|[A-Z]|\d{1,4})동(?![가-힣])")


def _wing(name: object, row_ids: list[str], selected: pages.PromptPages) -> str:
    """호수별 표 행의 이름이 그 행의 호수 앞에 동을 붙인 표기(가동 501)면 그 동. 아니면 빈 문자열이다."""
    if not isinstance(name, str):
        return ""
    numbers = {cells["housingType"] for row_id in row_ids if "unitNumber" in (cells := selected.supply_row_values.get(row_id, {}))}
    number = max((number for number in numbers if name.strip().endswith(number)), key=len, default="")
    return name.strip().removesuffix(number).strip() if number else ""


def _house_type_row(row_id: str, selected: pages.PromptPages) -> _HouseTypeRow | None:
    house_type = selected.supply_row_values.get(row_id, {}).get("houseType")
    match = re.fullmatch(r"(P\d+:T\d+):R(\d+)", row_id)
    if not house_type or not house_type.strip() or not match:
        return None
    table, number = match.group(1), int(match.group(2))
    # 주택형 칸은 아래 주택타입 행으로 병합돼 그 행들에는 값이 없다. 위로 올라가 값이 적힌 첫 행이 그 주택형 칸의 시작이다.
    for above in range(number, 0, -1):
        start = f"{table}:R{above}"
        housing_type = selected.supply_row_values.get(start, {}).get("housingType")
        if not housing_type:
            continue
        # 표가 그 주택형 칸에 묶은 주택타입(tables.TableSubtype)에 이 행이 있어야 같은 칸이다. 칸이 끝난 뒤의 행이 아니다.
        names = [name for subtype in selected.supply_row_subtypes.get(start, ()) for name in subtype.name.split("·")]
        if normalize_source_text(house_type) not in {normalize_source_text(name) for name in names}:
            return None
        return _HouseTypeRow(table, row_id, start, housing_type, house_type, len(names))
    return None




@dataclass(frozen=True)
class _HouseTypeUnit:
    """단위 하나가 가리키는 주택형 칸 안의 주택타입 행들과, 그 행 단위에 맞는 표기(label)."""

    rows: tuple[_HouseTypeRow, ...]
    per_house_type: bool

    def label(self, candidate: object) -> tuple[str | None, str | None]:
        """주택타입마다 뽑은 단위는 주택타입, 주택형마다 뽑은 단위는 주택형 표기다(사용자 결정). 모델이 다른 열(주택형·주택타입)의
        값을 썼어도 같은 행의 원문 칸이면 행 단위에 맞는 열의 값으로 바꾼다. 어느 칸에도 없는 값은 그대로 두고 미확인이다(표기, 사유)."""
        wanted = self.rows[0].house_type if self.per_house_type else self.rows[0].housing_type
        accepted = {normalize_source_text(value) for row in self.rows for value in (row.housing_type, row.house_type)}
        if isinstance(candidate, str) and candidate.strip() and normalize_source_text(candidate) not in accepted:
            return candidate.strip(), UNCONFIRMED_TEXT
        return wanted, None


def _house_type_unit(row_ids: list[str], selected: pages.PromptPages,
                     per_house_type_tables: set[str]) -> _HouseTypeUnit | None:
    """공급행이 주택형 칸 하나 안의 주택타입 행만 가리키면 그 행 단위. 주택타입 행 하나면 주택타입 단위이고, 여럿이면 주택형 단위다.
    주택형 칸이 시작하는 행이나 주택타입이 하나뿐인 주택형(72 → 72A)은 어느 단위인지 그 행만으로 알 수 없어,
    같은 표에서 주택타입 단위로 뽑은 다른 공급행이 있으면 주택타입 단위로 본다."""
    rows = tuple(row for row_id in row_ids if (row := _house_type_row(row_id, selected)))
    if not rows or len({row.start for row in rows}) != 1:
        return None
    single = len({normalize_source_text(row.house_type) for row in rows}) == 1
    return _HouseTypeUnit(rows, single and (rows[0].splits_block or rows[0].table in per_house_type_tables))


def _per_house_type_tables(items: list[DraftCell], selected: pages.PromptPages) -> set[str]:
    """주택타입 행 하나만 분명히 가리키는 공급행이 있는 표. 그 표의 공급행은 주택타입마다 뽑은 것이다."""
    tables_ = set()
    for item in items:
        unit = _house_type_unit(list(dict.fromkeys(item.row_ids)), selected, set())
        if unit is not None and unit.per_house_type:
            tables_.add(unit.rows[0].table)
    return tables_



def _recruited(row_id: str, selected: pages.PromptPages) -> int | None:
    """원문 행의 모집수(recruitment_count, 당첨자 수). 예비자만 모집하는 표는 예비자 수다(recruitment_cells)."""
    cells, table = selected.supply_row_values.get(row_id, {}), _table_of(row_id, selected)
    return recruitment_count(cells if table is None else recruitment_cells(table, cells))


def _counts_by_target_column(row_id: str, selected: pages.PromptPages) -> dict[str, dict[str, int]]:
    """모집호수를 대상별 열로 나눈 표의 행이면 수량 종류별로 대상 이름과 수. 그 표의 다른 행에만 대상별 수가 있으면 빈 dict다."""
    table = _table_of(row_id, selected)
    groups = selected.supply_row_target_values
    split = {field for row in (table.rows if table is not None else ()) for cells in groups.get(row.id, {}).values()
             for field in _TARGET_COUNTS if field in cells}
    return {field: {name: count for name, cells in groups.get(row_id, {}).items() if (count := count_cell(cells.get(field))) is not None}
            for field in _TARGET_COUNTS if field in split}


def _applicant_columns_read(row_id: str, selected: pages.PromptPages) -> bool:
    """모집호수를 나눈 대상별 열의 칸을 그 행에서 모두 읽었는지. 병합돼 위에서 내려온 칸이나 수가 아닌 칸이 있으면 합을 정할 수 없다."""
    table, groups = _table_of(row_id, selected), selected.supply_row_target_values.get(row_id, {})
    return table is not None and all(count_or_dash(groups.get(group.label, {}).get(field)) is not None
                                     for group in table.applicant_groups for field in _TARGET_COUNTS if field in group.columns)


def _reserve_only_view(selected: pages.PromptPages) -> pages.PromptPages:
    """예비자만 모집하는 표의 행은 모집수 칸을 바로잡아(recruitment_cells) 둔다. 원문 대조(source_cell_matches)와 원문 칸 채움이
    행 단위로 모집수를 읽는다. 표 행 값은 바꾸지 않고 복사해 둔다(reserve_only_table이 표 행 값으로 판단한다)."""
    reserve_only = [table for table in selected.supply_tables if reserve_only_table(table)]
    if not reserve_only:
        return selected
    rows = {row.id: recruitment_cells(table, row.values) for table in reserve_only
            for row in table.rows if row.values.get("reserveCount") and row.id in selected.supply_row_values}
    # 예비자 수를 대상별 열로 나눈 표(일반 150 | 무장애 고령자 5)는 대상별 예비자 수가 대상별 모집수다.
    groups = {row.id: {name: recruitment_cells(table, cells) for name, cells in row.target_values.items()}
              for table in reserve_only for row in table.rows if row.id in selected.supply_row_target_values}
    return replace(selected, supply_row_values={**selected.supply_row_values, **rows},
                   supply_row_target_values={**selected.supply_row_target_values, **groups})


def _general_and_priority_view(draft: Draft, selected: pages.PromptPages) -> pages.PromptPages:
    """신청자를 적은 다른 열 없이 공급호수를 일반·우선으로만 나눈 표(SH 장기전세 신규 공급: 계 10 | 일반 7 | 우선 3)에서 모델이 그 둘을 공급대상으로
    낸 행은, 두 열을 대상별 모집호수 열로 본다. 다른 대상을 낸 행의 두 열은 그 대상 모집수의 두 부분이다(source_check.recruitment_count)."""
    answered: dict[str, set[str]] = {}
    for item in draft.cells:
        for row_id in item.row_ids:
            answered.setdefault(row_id, set()).add(normalize_source_text(item.target) if isinstance(item.target, str) else "")
    groups = {row.id: {**selected.supply_row_target_values.get(row.id, {}),
                       **{name: {"supplyHouseholdCount": row.values[field]} for name, field in _GENERAL_AND_PRIORITY.items()}}
              for table in selected.supply_tables if "target" not in table.columns and not tables.unread_applicant_columns(table.cells, table.columns)
              for row in table.rows if answered.get(row.id) == _GENERAL_AND_PRIORITY.keys()
              and all(field in row.values for field in _GENERAL_AND_PRIORITY.values())}
    return replace(selected, supply_row_target_values={**selected.supply_row_target_values, **groups}) if groups else selected


def _copied_entrant_zero(value: object, row_id: str, selected: pages.PromptPages) -> bool:
    """예비자만 모집하는 표에서 모델이 입주자 칸(모두 0)을 모집수로 옮긴 값인지. 그 값은 예비자 수로 바꾼다."""
    table = _table_of(row_id, selected)
    return value == 0 and table is not None and reserve_only_table(table)


def _table_of(row_id: str, selected: pages.PromptPages) -> "tables.SupplyTable | None":
    return next((table for table in selected.supply_tables if any(row.id == row_id for row in table.rows)), None)


_COUNT_FIELDS = ("totalSupplyHouseholdCount", "supplyHouseholdCount", "reserveCount")


def _counts_merged_over(block: list[str], selected: pages.PromptPages) -> bool:
    """표의 수량 열마다 칸 하나가 block 행 전체에 걸쳐 세로로 병합됐는가. 병합이 block 밖으로 이어지거나
    일부 열만 행마다 따로 적혔으면 아니다. block 행 사이에 낀 줄은 주택형·주택타입 칸이 빈 이어지는 줄(같은 주택형의
    두 번째 면적 줄)일 때만 같은 칸 안이다."""
    for table in selected.supply_tables:
        ids = [row.id for row in table.rows]
        if block[0] not in ids:
            continue
        first, last = ids.index(block[0]), ids.index(block[-1])
        between = [selected.supply_row_values.get(row_id, {}) for row_id in ids[first:last + 1] if row_id not in block]
        columns = [table.columns[field] for field in tables.COUNT_COLUMNS if field in table.columns]
        return not any(values.get("housingType") or values.get("houseType") for values in between) and bool(columns) \
            and all(table.column_span(first, column) == (first, last) for column in columns)
    return False


def _merged_count_rows(row_id: str, selected: pages.PromptPages) -> set[str]:
    """그 행의 수량 칸과 세로 병합(None)으로 이어진 행들이다. 수량 열 하나라도 위 행에서 내려오거나 아래 행으로 이어지면
    그 칸은 여러 행이 함께 쓰는 수량이다. 병합이 없으면 그 행 하나다."""
    rows = {row_id}
    for table in selected.supply_tables:
        ids = [row.id for row in table.rows]
        if row_id not in ids:
            continue
        index = ids.index(row_id)
        for column in (table.columns[field] for field in tables.COUNT_COLUMNS if field in table.columns):
            start, end = table.column_span(index, column)
            rows.update(ids[start:end + 1])
    return rows


def _table_subtypes(row_ids: list[str], housing_type: str | None, selected: pages.PromptPages) -> list[tables.TableSubtype]:
    """공급행이 가리키는 주택형(신청형) 행에 표의 주택타입 열에서 읽은 세부 타입이 있으면 그 세부 타입이다.
    표 칸에서 읽은 값이라 모델이 낸 세부 타입 대신 쓴다. 다른 주택형이 적힌 행의 세부 타입은 이 공급행 것이 아니다."""
    wanted = normalize_source_text(housing_type or "")
    if not wanted:
        return []
    return [subtype for row_id in row_ids
            if normalize_source_text(selected.supply_row_values.get(row_id, {}).get("housingType", "")) == wanted
            for subtype in selected.supply_row_subtypes.get(row_id, ())]


def _subtype_values(subtypes: list[tables.TableSubtype]) -> list[dict]:
    """같은 신청형 행이 여럿(신청형을 행마다 다시 적은 표, 두 표)이어도 한 공급행 안 세부 타입은 이름마다 하나다."""
    return [{"name": subtype.name, "exclusiveArea": subtype.exclusive_area, "commonArea": subtype.common_area,
             "supplyArea": subtype.supply_area, "constructedHouseholdCount": None}
            for subtype in tables.unique_subtypes(subtypes)]


_LABELED_AREA = re.compile(r"\(\s*([A-Za-z0-9]+)\s*\)\s*(\d+(?:\.\d+)?)")


def _labeled_cells(row_ids: list[str], selected: pages.PromptPages) -> dict[str, dict[str, str]]:
    """한 칸에 세부 주택형 면적을 "(A)36.02 (B)36.19"처럼 적은 행의 표시별 면적 칸. 공용면적 칸에는 표시 없이 같은 순서로 수만 적어,
    표시와 수의 개수가 같을 때만 짝짓는다."""
    cells: dict[str, dict[str, str]] = {}
    for row_id in row_ids:
        values = selected.supply_row_values.get(row_id, {})
        areas = [(match.group(1).upper(), match.group(2)) for match in _LABELED_AREA.finditer(str(values.get("exclusiveArea", "")))]
        shared = str(values.get("commonArea") or "").split()
        for at, (label, area) in enumerate(areas):
            cells[label] = {"exclusiveArea": area, **({"commonArea": shared[at]} if len(shared) == len(areas) else {})}
    return cells


def _subtype_label(name: str, housing_type: str | None) -> str:
    """세부 주택형 이름의 면적 칸 표시. 36A·A·(A) 모두 A다."""
    label = re.sub(r"[()\s]", "", name).upper()
    base = re.match(r"\s*(\d+)", housing_type or "")
    if base and label.startswith(base.group(1)) and len(label) > len(base.group(1)):
        label = label[len(base.group(1)):]
    return label




def _group_name(verified: str | None, candidate: object, field: str, row_ids: list[str],
                selected: pages.PromptPages) -> str | None:
    """공급행을 묶을 이름. 원문에서 확인한 값, 행 ID의 원문 칸 값이 하나뿐이면 그 값, 아니면 응답 표기 순이다.
    입력 표에 없는 행 ID만 가진 항목은 무엇과 같은 행인지 알 수 없어 묶지 않는다(None)."""
    if verified:
        return verified
    known = [row_id for row_id in row_ids if row_id in selected.supply_row_ids]
    if not known:
        return None
    source_values = source_texts(field, known, selected.supply_row_values)
    if len(source_values) == 1:
        return source_values[0]
    return _compact_string(candidate)



UNCONFIRMED_TEXT = "추출한 값이 같은 의미의 원문 표 열에서 확인되지 않음"
UNCONFIRMED_NUMBER = "추출한 수치가 같은 의미의 원문 표 열에서 확인되지 않음"
# 추출이 값을 내지 않았고 원문 표에도 그 열의 값이 없다(열 자체가 없는 표 포함). 공개 판정(publication)이 이 사유로 가른다.
NO_SOURCE_VALUE = "원문 표 행 ID가 없거나 해당 열의 값을 확인하지 못함"


def _source_text(candidate: object, field: str, row_ids: list[str], selected: pages.PromptPages,
                 missing_value: str | None, required: bool = True,
                 condition: object = None) -> tuple[str | None, str | None]:
    """칸 초안의 표기를 같은 의미의 원문 칸에서 확인한 값(표기, 확인하지 못한 사유). 원문 칸에 없는 표기는 추출한 그대로 돌려주고
    사유를 붙인다. 표기가 없고 원문에서도 정하지 못하면 missing_value다. condition은 공급대상의 신청 조건이다
    (소득 구간을 이름 대신 조건에 적은 대상, source_check.matching_text)."""
    source_values = source_texts(field, row_ids, selected.supply_row_values, selected.supply_row_target_values)
    if isinstance(candidate, str) and candidate.strip():
        matched = matching_text(candidate, source_values, field, condition)
        if matched is None and field == "housingType":
            matched = _annotated_type(candidate, source_values, selected)
        if matched is not None:
            # 좁은 머리글 칸은 이름 가운데서 줄이 바뀐다(다자녀 가\n구). 띄어쓰기만 다르면 추출한 표기가 읽기 좋다.
            if field == "target" and re.sub(r"\s", "", matched) == re.sub(r"\s", "", candidate):
                matched = candidate.strip()
            return _normalize_source_display(matched, field), None
        return _normalize_source_display(candidate.strip(), field), UNCONFIRMED_TEXT
    if len(source_values) == 1:
        return _normalize_source_display(source_values[0], field), None
    if required:
        return missing_value, NO_SOURCE_VALUE
    if len(source_values) > 1:
        return missing_value, "여러 원문 표 값이 있어 하나로 결정하지 못함"
    return missing_value, None


# 29B (주거약자), 059.9700B (59B). 괄호 안이 형 목록(29 (A,B))이면 형 하나의 구분이 아니다.
_ANNOTATED_TYPE = re.compile(r"(?P<name>[^()]+)\((?P<note>[^(),，、·/~]+)\)")
_TYPE_NAME = re.compile(r"\d{2,3}[A-Z]{0,2}\d?(?:-\d)?")


def _annotated_type(name: str, cells: list[str], selected: pages.PromptPages) -> str | None:
    """괄호 구분을 빼고 적은 주택형 이름(29B)이 가리키는 원문 칸(29B (주거약자)). 공고에 그 이름의 다른 칸이 있으면(26 (청년)·26 (고령자),
    괄호 없는 29B) 어느 주택형인지 몰라 None이다. 표마다 '용'을 붙이고 빼는 차이(주거약자용)는 같은 칸으로 본다. 괄호 안이 같은 주택형의
    짧은 이름이면(059.9700B (59B)) 둘 가운데 하나만 적은 이름도, 다른 표의 괄호 없는 칸도 그 주택형이다."""
    wanted = normalize_source_text(name)

    def note(cell: str) -> str | None:
        found = _ANNOTATED_TYPE.fullmatch(re.sub(r"\s+", "", cell))
        names = {normalize_source_text(found["name"]), *([found["note"]] if _TYPE_NAME.fullmatch(found["note"]) else [])} if found else set()
        return found["note"].removesuffix("용") if wanted in names else None

    every = [value for values in selected.supply_row_values.values() if (value := values.get("housingType"))]
    notes = {found for cell in every if (found := note(cell)) is not None}
    if len(notes) != 1 or not _TYPE_NAME.fullmatch(*notes) and any(normalize_source_text(cell) == wanted for cell in every):
        return None
    return next((cell for cell in cells if note(cell) is not None), None)


def _merged_target_lines(draft: Draft, selected: pages.PromptPages) -> dict[DraftCell, list[str]]:
    """칸마다 근거에서 빠진 대상 줄. 공급대상 이름만 있고 나머지 칸이 모두 윗줄과 병합된 줄(청년(소득有))은 위아래 줄을 가리킨 주택형의
    줄인데, 모델이 읽을 값이 없다고 그 줄만 빼면 병합된 수량 칸이 그 주택형 밖까지 이어진 것으로 보인다(LH 398번). 그 대상이 윗줄의
    대상과 수를 함께 쓴다고 답했을 때만 더한다. 아니면 병합된 수를 윗줄 대상 혼자의 것으로 확인하면 안 된다."""
    items = draft.cells
    cited = {row_id for item in items for row_id in item.row_ids}
    found: dict[DraftCell, list[str]] = {}
    for table in selected.supply_tables:
        names = {table.columns[field] for field in ("target", "targetDetail") if field in table.columns}
        type_column = table.columns.get("housingType")
        if not names or type_column is None:
            continue
        for index, row in enumerate(table.rows):
            if row.id in cited or not any(cell for cell in table.cells[index]) \
                    or any(cell is not None and at not in names for at, cell in enumerate(table.cells[index])):
                continue
            start, end = table.column_span(index, type_column)
            above, below = ({other.id for other in table.rows[first:last]} for first, last in ((start, index), (index + 1, end + 1)))
            owners = [item for item in items if above & set(item.row_ids) and below & set(item.row_ids)]
            texts = source_texts("target", [row.id], selected.supply_row_values, selected.supply_row_target_values)
            named = [item for item in owners if isinstance(item.target, str)
                     and matching_text(item.target, texts, "target", item.values.get("applicationCondition"))]
            if any(item in shared.cells and above & set(shared.row_ids) for item in named for shared in draft.shared):
                for item in owners:
                    found.setdefault(item, []).append(row.id)
    return found


def _compact_number(value: object, field: str) -> int | float | None:
    if not isinstance(value, (int, float)) or isinstance(value, bool):
        return None
    if field in ("exclusiveArea", "commonArea", "supplyArea"):
        return value
    if isinstance(value, int) or value.is_integer():
        return int(value)
    return None


def _compact_string(value: object) -> str | None:
    return value.strip() if isinstance(value, str) and value.strip() else None



def _integer_cell(value: object) -> int | None:
    if not isinstance(value, str):
        return None
    number = re.sub(r"[^\d-]", "", value.replace(",", ""))
    try:
        return int(number) if number and number != "-" else None
    except ValueError:
        return None



def _with_supply_type_qualifier(label: str | None, housing_type: str | None, row_ids: list[str],
                                selected: pages.PromptPages) -> str | None:
    """원문 행의 공급형 칸 괄호 구분(55 (주거약자용))을 모델이 빼고 적은 대상 이름에 붙인다. 코드가 표를 묶을 때(supply_grouping)와
    같은 이름이라야 55AS가 55A·55B와 다른 공급대상(주거약자용)으로 남고 주거약자용 신청자격 경로만 받는다.
    구분은 주택형 칸에 이 주택형이 적힌 행에서 읽는다. 병합된 공급대상 칸의 근거로 가리킨 다른 주택형 행(55A가 가리킨 55AS 행)의
    구분은 이 주택형 것이 아니다. 주택형이 적힌 행이 없으면(이름이 원문과 조금 다름) 가리킨 행 모두에서 읽는다."""
    values = selected.supply_row_values
    wanted = normalize_source_text(housing_type or "")
    own = [row_id for row_id in row_ids if wanted and normalize_source_text(values.get(row_id, {}).get("housingType", "")) == wanted]
    qualifiers = {qualifier for row_id in own or row_ids
                  if (qualifier := tables.supply_type_qualifier(values.get(row_id, {}).get("supplyType")))}
    if not label or len(qualifiers) != 1:
        return label
    return tables.with_supply_type_qualifier(label, qualifiers.pop())


def _quotes(row_ids: list[str], selected: pages.PromptPages) -> list[tuple[int, str]]:
    """원문 행들의 쪽마다 (쪽, 인용)."""
    grouped: dict[int, list[str]] = {}
    for row_id in row_ids:
        match = re.match(r"P(\d+):T\d+:R\d+", row_id)
        if not match:
            continue
        source_page = int(match.group(1))
        if source_page not in selected.supply_pages:
            continue
        grouped.setdefault(source_page, []).append(row_id)
    return [(page, " ".join(selected.supply_row_text[row_id].strip() for row_id in ids
                            if selected.supply_row_text.get(row_id))[:500])
            for page, ids in grouped.items()]


def _normalize_source_display(value: str, field: str) -> str:
    """PDF 줄바꿈 때문에 대상 이름 괄호 주변에 생긴 추출 공백을 정리하고, 소득 유무 표기를 하나로 맞춘다.
    단지명은 글자마다 띄어 읽힌 이름(논 현 4 단 지)을 붙인다."""
    if field == "complexName":
        return _joined_spaced_letters(value)
    if field != "target":
        return value
    value = re.sub(r"\s+", " ", value).strip()
    value = re.sub(r"\s+\(", "(", value)
    value = re.sub(r"\(\s+", "(", value)
    return canonical_target(re.sub(r"\s+\)", ")", value))


def _joined_spaced_letters(name: str) -> str:
    """좁은 칸의 단지명이 글자 사이 공백과 함께 읽히면(인천논현 '논 현 4 단 지') 붙여 쓴다(논현4단지). 한글 한 글자씩인
    조각이 둘 이상이고 나머지가 숫자뿐일 때만이다. 띄어 쓴 낱말(수원 당수 1단지)은 그대로 둔다."""
    parts = name.split()
    if len(parts) > 1 and all(len(part) == 1 or part.isdigit() for part in parts) \
            and sum(1 for part in parts if re.fullmatch(r"[가-힣]", part)) >= 2:
        return "".join(parts)
    return name


def add_complex_name(names: list[str], name: object) -> None:
    if isinstance(name, str) and name and all(complex_key(existing) != complex_key(name) for existing in names):
        names.append(name)


def complex_key(name: str) -> str:
    return re.sub(r"\s+", "", name)


# 공고문은 시·도를 줄여 쓰거나 옛 이름으로 쓴다. 주소 검색 결과의 정식 이름과 같은 주소로 본다.
_PROVINCE_ALIASES = (
    ("서울특별시", ("서울시", "서울")), ("부산광역시", ("부산시", "부산")), ("대구광역시", ("대구시", "대구")),
    ("인천광역시", ("인천시", "인천")), ("광주광역시", ("광주시",)), ("대전광역시", ("대전시", "대전")),
    ("울산광역시", ("울산시", "울산")), ("세종특별자치시", ("세종시", "세종")), ("경기도", ("경기",)),
    ("강원특별자치도", ("강원도", "강원")), ("충청북도", ("충북",)), ("충청남도", ("충남",)),
    ("전북특별자치도", ("전라북도", "전북")), ("전라남도", ("전남",)), ("경상북도", ("경북",)),
    ("경상남도", ("경남",)), ("제주특별자치도", ("제주도",)),
)


def normalize_address(value: object) -> str | None:
    """표 칸의 단지 소재지를 대표 주소 하나로 줄인다. 괄호 속 동·단지명, "일원", "외 N필지", 둘째 번지부터는 뺀다."""
    if not isinstance(value, str):
        return None
    text = re.sub(r"\s+", " ", value).strip()
    # 칸 너비에서 잘려 닫는 괄호가 없는 꼬리도 괄호 속 동·단지명으로 본다.
    text = re.sub(r"\([^)]*(?:\)|$)", " ", text)
    text = re.sub(r"(\d)\s*[,·]\s*\d.*$", r"\1", text)
    text = re.sub(r"\s*외\s*\d+\s*필지.*$|\s*일원.*$", "", text)
    text = re.sub(r"(\d)\s*번지", r"\1", text)
    text = re.sub(r"\s+", " ", text).strip()
    # 도로명+건물번호나 동·리+번지가 없으면 단지 위치로 검색할 수 없는 지구·블록명이다.
    return text if re.search(r"[시도군구]\s", text + " ") and re.search(r"(?:로|길|동|리|가)\s*(?:산\s*)?\d", text) else None


def address_key(address: str) -> str:
    """같은 주소인지 비교하는 열쇠. 공백·괄호를 지우고 시·도 약칭을 정식 이름으로 맞춘다."""
    text = re.sub(r"\([^)]*\)|\s+", "", address)
    for official, aliases in _PROVINCE_ALIASES:
        if text.startswith(official):
            return text
        for alias in aliases:
            if text.startswith(alias) and not text.startswith(official):
                return official + text[len(alias):]
    return text
