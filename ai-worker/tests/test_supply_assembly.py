"""공급 단계 모델의 답과 쪽 표가 공급표(data.supplySheet)가 되는 규칙. 모델 답은 공급행 목록 모양으로 적고 sheet_answer가 공급표
모양 답으로 바꾼다. 결과는 키 대신 '주택형/대상' 이름(readable)으로 읽는다."""

import dataclasses

import pytest

from ai_worker import checks, merge, pages, publication, supply_assembly, supply_grouping, supply_sources, tables
from conftest import evidence_at, model_stage, model_supply, readable, sheet_answer


def supplied(selected, *rows, shared=()):
    return model_supply(selected, rows=rows, shared=shared)


def test_model_rows_are_checked_against_cell_values_and_become_one_housing_type_with_target_cells():
    selected = pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[4],
        supply_row_ids=frozenset({"P4:T1:R4", "P4:T1:R5"}),
        supply_row_text={"P4:T1:R4": "Test\t26\t26A\t청년\t20", "P4:T1:R5": "Test\t26\t26A\t고령자\t3"},
        notice_text="body", notice_pages=[1], complex_candidates=["Test"], table_structure_fallback=False,
        ambiguous_supply_tables=False,
        supply_row_values={
            "P4:T1:R4": {"complexName": "Test", "housingType": "26A", "target": "청년", "reserveCount": "20",
                          "exclusiveArea": "26", "commonArea": "15", "totalHouseholdCount": "100"},
            "P4:T1:R5": {"complexName": "Test", "housingType": "26A", "target": "고령자", "reserveCount": "3",
                          "totalHouseholdCount": "100"},
        },
    )

    result = supplied(selected,
                      {"rowIds": ["P4:T1:R4"], "complexName": "Test", "housingType": "26A", "target": "청년",
                       "reserveCount": 20, "exclusiveArea": 26, "commonArea": 15},
                      {"rowIds": ["P4:T1:R5"], "complexName": "Test", "housingType": "26A", "target": "고령자",
                       "reserveCount": 3})

    [housing_type] = result.sheet["housingTypes"]
    assert (housing_type["complexName"], housing_type["name"], housing_type["exclusiveArea"],
            housing_type["commonArea"]) == ("Test", "26A", 26, 15)
    assert readable(result.sheet) == {"cells": ["26A/청년", "26A/고령자"],
                                      "quotas": [("RESERVE", 20, ["26A/청년"]), ("RESERVE", 3, ["26A/고령자"])],
                                      "leaseTerms": []}
    assert result.tree["data"]["complexes"] == [{
        "sourceComplexName": "Test", "address": None, "totalHouseholdCount": 100, "parkingCount": None,
    }]
    assert "complexes[0]" in {item["path"] for item in result.tree["evidence"]}
    assert {item["path"] for item in result.sheet["evidence"]} >= {"housingTypes[0]", "cells[0]", "cells[1]"}
    assert result.unresolved() == set()


SEONUN_RENT_CELLS = [
    ["공급형별", "공급대상", "대기중인 예비자수", "금회모집 예비자수", "임대보증금(천원)", "월임대료(원)",
     "전환가능 보증금 한도액(천원)", None],
    ["55A-1 (주거약자)", "신혼부부· 한부모가족", "-", "20", "67,400", "342,610", "(+)", "41,000"],
    ["55B-1 (주거약자)", None, "-", "20", None, None, "(-)", "55,000"],
]


def seonun_pages(headings: dict[str, str] | None = None) -> pages.PromptPages:
    """광주선운2 A-1블록 임대조건표(대상·보증금·월세 칸이 두 형에 걸쳐 병합)를 표 판독기로 읽은 입력."""
    rows = tables.SupplyTable.of(4, 2, SEONUN_RENT_CELLS, None, False).rows
    return pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[4],
        supply_row_ids=frozenset(row.id for row in rows), supply_row_text={row.id: row.text for row in rows},
        notice_text="body", notice_pages=[1], complex_candidates=[], table_structure_fallback=False,
        ambiguous_supply_tables=False, supply_row_values={row.id: row.values for row in rows},
        supply_row_headings=headings or {})


def test_lower_housing_type_under_merged_target_and_rent_cells_keeps_its_target_and_amounts():
    # 병합 칸 아래 형(55B-1)의 대상·금액을 원문 대조가 지우면 대상이 '전체'가 되고 보증금·월세가 빈다.
    # 수량 칸은 형마다 따로 적혀 있어 형마다 자기 수(20)다.
    item = {"complexName": "", "target": "신혼부부· 한부모가족", "reserveCount": 20, "rentalDeposit": 67400000,
            "monthlyRent": 342610, "convertedDeposit": 41000000}

    result = supplied(seonun_pages(), {**item, "rowIds": ["P4:T2:R2"], "housingType": "55A-1 (주거약자)"},
                      {**item, "rowIds": ["P4:T2:R3"], "housingType": "55B-1 (주거약자)"})

    a, b = "55A-1 (주거약자)/신혼부부·한부모가족", "55B-1 (주거약자)/신혼부부·한부모가족"
    assert readable(result.sheet) == {"cells": [a, b], "quotas": [("RESERVE", 20, [a]), ("RESERVE", 20, [b])],
                                      "leaseTerms": [(67400000, 342610, [a]), (67400000, 342610, [b])]}
    assert [lease["convertedDeposit"] for lease in result.sheet["leaseTerms"]] == [41000000, 41000000]
    assert not [path for path in result.unresolved() if not path.endswith(".complexName")]


def test_complex_names_from_block_headings_keep_same_type_rows_of_two_blocks_apart():
    # 표에 단지명 열이 없고 블록 제목이 표 위에 있다. 단지명을 지우면 두 블록의 55B-1이 한 주택형으로 접힌다.
    above_a1 = "■ 광주선운2 A-1블록 (총 336세대)\n[금회모집 임대조건]"
    selected = pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[4],
        supply_row_ids=frozenset({"P4:T2:R4", "P4:T4:R4"}),
        supply_row_text={"P4:T2:R4": "55B-1\t신혼부부· 한부모가족\t-\t20", "P4:T4:R4": "55B-1\t신혼부부· 한부모가족\t-\t20"},
        notice_text="body", notice_pages=[1], complex_candidates=[], table_structure_fallback=False,
        ambiguous_supply_tables=False,
        supply_row_values={row_id: {"housingType": "55B-1", "target": "신혼부부· 한부모가족", "reserveCount": "20"}
                           for row_id in ("P4:T2:R4", "P4:T4:R4")},
        supply_row_headings={"P4:T2:R4": above_a1,
                             "P4:T4:R4": f"{above_a1}\n55B-1\n■ 광주선운2 A-3블록 (총 147세대)"},
    )

    def rows(a3_name):
        return [{"rowIds": [row_id], "complexName": name, "housingType": "55B-1", "target": "신혼부부· 한부모가족",
                 "reserveCount": 20}
                for row_id, name in (("P4:T2:R4", "광주선운2 A-1블록"), ("P4:T4:R4", a3_name))]

    result = supplied(selected, *rows("광주선운2 A-3블록"))

    assert [(item["complexName"], item["name"]) for item in result.sheet["housingTypes"]] == [
        ("광주선운2 A-1블록", "55B-1"), ("광주선운2 A-3블록", "55B-1")]
    assert [item["sourceComplexName"] for item in result.tree["data"]["complexes"]] == ["광주선운2 A-1블록", "광주선운2 A-3블록"]
    assert [count for _, count, _ in readable(result.sheet)["quotas"]] == [20, 20]
    assert result.unresolved() == set()

    # 모델이 두 블록 행을 모두 A-1블록으로 내면 초안의 단지명이 하나뿐이라 표 위 블록 제목과 대조하지 않는다.
    # 단지명은 확인되지 않은 채 남고 같은 형이라 한 주택형으로 묶이며, 화면이 확인을 요구하게 미확인으로 남는다.
    one_name = supplied(selected, *rows("광주선운2 A-1블록"))

    assert [(item["complexName"], item["name"]) for item in one_name.sheet["housingTypes"]] == [
        ("광주선운2 A-1블록", "55B-1")]
    # 확인하지 못한 단지명은 단지 목록에 싣지 않고 merge가 남길지 정한다.
    assert one_name.tree["data"]["complexes"] == []
    assert "housingTypes[0].complexName" in one_name.unresolved()


def test_target_removes_extraction_whitespace_around_parentheses():
    selected = pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[5],
        supply_row_ids=frozenset({"P5:T1:R38"}),
        supply_row_text={"P5:T1:R38": "Sample Complex\t18A2\t청년 ( 주거약자)\t3"},
        notice_text="body", notice_pages=[1], complex_candidates=["Sample Complex"],
        table_structure_fallback=False, ambiguous_supply_tables=False,
        supply_row_values={"P5:T1:R38": {
            "complexName": "Sample Complex", "housingType": "18A2", "target": "청년 ( 주거약자)",
            "reserveCount": "3",
        }},
    )

    result = supplied(selected, {"rowIds": ["P5:T1:R38"], "complexName": "Sample Complex", "housingType": "18A2",
                                 "target": "청년 ( 주거약자)", "reserveCount": 3})

    assert [target["label"] for target in result.sheet["targets"]] == ["청년(주거약자)"]
    assert result.unresolved() == set()


def test_supply_text_that_disagrees_with_source_cells_becomes_unresolved():
    selected = pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[4],
        supply_row_ids=frozenset({"P4:T1:R4"}), supply_row_text={"P4:T1:R4": "Test\t26A\t청년\t20"},
        notice_text="body", notice_pages=[1], complex_candidates=["Test"], table_structure_fallback=False,
        ambiguous_supply_tables=False,
        supply_row_values={"P4:T1:R4": {"complexName": "Test", "housingType": "26A", "target": "청년",
                                         "reserveCount": "20"}},
    )

    result = supplied(selected, {"rowIds": ["P4:T1:R4"], "complexName": "Fake", "housingType": "26B",
                                 "target": "고령자", "reserveCount": 99})

    [housing_type] = result.sheet["housingTypes"]
    assert (housing_type["complexName"], housing_type["name"]) == ("Fake", "26B")
    assert readable(result.sheet)["quotas"] == [("RESERVE", 99, ["26B/고령자"])]
    assert result.unresolved() >= {"housingTypes[0].complexName", "housingTypes[0].name", "targets[0].label",
                                   "quotas[0].count"}


def test_shared_count_is_one_quota_of_both_targets_without_copying_the_value():
    selected = pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[4],
        supply_row_ids=frozenset({"P4:T1:R4", "P4:T1:R5", "P4:T1:R6"}),
        supply_row_text={
            "P4:T1:R4": "Test\t26A\t청년", "P4:T1:R5": "Test\t26A\t고령자",
            "P4:T1:R6": "공통 예비입주자 모집수\t20",
        },
        notice_text="body", notice_pages=[1], complex_candidates=["Test"], table_structure_fallback=False,
        ambiguous_supply_tables=False,
        supply_row_values={
            "P4:T1:R4": {"complexName": "Test", "housingType": "26A", "target": "청년"},
            "P4:T1:R5": {"complexName": "Test", "housingType": "26A", "target": "고령자"},
            "P4:T1:R6": {"reserveCount": "20"},
        },
    )

    result = supplied(selected,
                      {"rowIds": ["P4:T1:R4"], "complexName": "Test", "housingType": "26A", "target": "청년"},
                      {"rowIds": ["P4:T1:R5"], "complexName": "Test", "housingType": "26A", "target": "고령자"},
                      shared=[{"rowIndexes": [0, 1], "field": "reserveCount", "count": 20, "rowIds": ["P4:T1:R6"]}])

    assert readable(result.sheet)["quotas"] == [("RESERVE", 20, ["26A/청년", "26A/고령자"])]
    assert evidence_at(result.sheet, "quotas[0]") == {"path": "quotas[0]", "page": 4, "quote": "공통 예비입주자 모집수\t20"}
    assert not [path for path in result.unresolved() if path.endswith(".reserve")]


def test_model_target_with_income_split_column_is_accepted_as_the_combined_source_name():
    selected = pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[8],
        supply_row_ids=frozenset({"P8:T1:R3"}), supply_row_text={"P8:T1:R3": "Test\t24A\t청년\t소득 없음\t46,920"},
        notice_text="body", notice_pages=[1], complex_candidates=["Test"], table_structure_fallback=False,
        ambiguous_supply_tables=False,
        supply_row_values={"P8:T1:R3": {"complexName": "Test", "housingType": "24A", "target": "청년",
                                         "targetDetail": "소득 없음"}},
    )

    result = supplied(selected,
                      {"rowIds": ["P8:T1:R3"], "complexName": "Test", "housingType": "24A", "target": "청년(소득 없음)"},
                      {"rowIds": ["P8:T1:R3"], "complexName": "Test", "housingType": "24A", "target": "청년(소득 있음)"})

    assert [target["label"] for target in result.sheet["targets"]] == ["청년(소득 없음)", "청년(소득 있음)"]
    assert "targets[1].label" in result.unresolved()


def test_each_value_gets_evidence_from_the_row_that_holds_its_cell():
    selected = pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[4, 13],
        supply_row_ids=frozenset({"P4:T1:R4", "P13:T1:R3"}),
        supply_row_text={"P4:T1:R4": "Test\t26A\t청년\t20\t26.73", "P13:T1:R3": "Test\t26A\t청년\t46,920\t178,670"},
        notice_text="body", notice_pages=[1], complex_candidates=["Test"], table_structure_fallback=False,
        ambiguous_supply_tables=False,
        supply_row_values={
            "P4:T1:R4": {"complexName": "Test", "housingType": "26A", "target": "청년", "reserveCount": "20",
                          "exclusiveArea": "26.73"},
            "P13:T1:R3": {"complexName": "Test", "housingType": "26A", "target": "청년", "rentalDeposit": "46,920",
                           "rentalDepositUnit": "천원", "monthlyRent": "178,670", "monthlyRentUnit": "원"},
        },
    )

    result = supplied(selected, {
        "rowIds": ["P4:T1:R4", "P13:T1:R3"], "complexName": "Test", "housingType": "26A", "target": "청년",
        "reserveCount": 20, "exclusiveArea": 26.73, "rentalDeposit": 46920000, "monthlyRent": 178670,
    })

    # 주택형·칸 근거가 두 쪽에 걸쳐도 값마다 그 칸이 있는 행의 쪽을 가리킨다(13쪽이 4쪽보다 글자순으로 앞서도).
    assert readable(result.sheet)["quotas"] == [("RESERVE", 20, ["26A/청년"])]
    assert evidence_at(result.sheet, "housingTypes[0].exclusiveArea")["page"] == 4
    assert evidence_at(result.sheet, "quotas[0].count")["page"] == 4
    assert evidence_at(result.sheet, "leaseTerms[0].rentalDeposit")["page"] == 13
    assert evidence_at(result.sheet, "leaseTerms[0].monthlyRent")["page"] == 13


def test_value_evidence_prefers_the_row_whose_cell_matches_the_value():
    selected = pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[8, 9],
        supply_row_ids=frozenset({"P8:T1:R3", "P9:T1:R3"}),
        supply_row_text={"P8:T1:R3": "Test\t26A\t청년\t소득 없음\t46,920", "P9:T1:R3": "\t\t\t소득 있음\t49,680"},
        notice_text="body", notice_pages=[1], complex_candidates=["Test"], table_structure_fallback=False,
        ambiguous_supply_tables=False,
        supply_row_values={
            "P8:T1:R3": {"complexName": "Test", "housingType": "26A", "target": "청년", "targetDetail": "소득 없음",
                          "rentalDeposit": "46,920", "rentalDepositUnit": "천원"},
            "P9:T1:R3": {"targetDetail": "소득 있음", "rentalDeposit": "49,680", "rentalDepositUnit": "천원"},
        },
    )

    result = supplied(selected, {"rowIds": ["P8:T1:R3", "P9:T1:R3"], "complexName": "Test", "housingType": "26A",
                                 "target": "청년(소득 있음)", "rentalDeposit": 49680000})

    evidence = evidence_at(result.sheet, "leaseTerms[0].rentalDeposit")
    assert evidence["page"] == 9 and "49,680" in evidence["quote"]


# 같은 원문 셀에서 검증되지 않은 모델 수치를 확정하지 않는다.
def extract(rows, item):
    table_rows = tables.SupplyTable.of(1, 1, rows, None, False).rows[1:]
    ids = [row.id for row in table_rows]
    selected = pages.PromptPages(
        rental_rows=0, supply_text='', supply_pages=[1], supply_row_ids=frozenset(ids),
        supply_row_text={row.id: row.text for row in table_rows},
        supply_row_values={row.id: row.values for row in table_rows},
        notice_text='', notice_pages=[], complex_candidates=[], table_structure_fallback=False,
        ambiguous_supply_tables=False,
    )
    return supplied(selected, {'rowIds': ids, 'complexName': 'Test', 'housingType': rows[1][1], 'target': '청년', **item})


@pytest.mark.parametrize('header', ['잔여예비자', '기존예비자', '현재예비자', '대기예비자'])
def test_existing_waitlist_is_not_new_reserve_recruitment(header):
    result = extract([['단지명', '주택형', '공급대상', header], ['Test', '26A', '청년', '20']], {'reserveCount': 20})
    assert 'quotas[0].count' in result.unresolved()


@pytest.mark.parametrize(('header', 'value', 'confirmed'), [
    ('임대보증금(원)', 46920, True), ('임대보증금(원)', 46920000, False),
    ('임대보증금(천원)', 46920000, True), ('임대보증금(천원)', 46920, False),
    ('임대보증금', 46920000, False),
])
def test_money_validation_obeys_explicit_source_unit(header, value, confirmed):
    result = extract([['단지명', '주택형', '공급대상', header], ['Test', '26A', '청년', '46,920']], {'rentalDeposit': value})
    assert [lease['rentalDeposit'] for lease in result.sheet['leaseTerms']] == [value]
    assert ('leaseTerms[0].rentalDeposit' in result.unresolved()) != confirmed


@pytest.mark.parametrize(('source_type', 'area', 'confirmed'), [('26A/B', 999.99, False), ('26A', 999.99, False), ('26A', 26.37, True)])
def test_subtype_area_requires_matching_subtype_and_column(source_type, area, confirmed):
    result = extract([
        ['단지명', '주택형', '공급대상', '전용면적', '주거공용', '건설호수'],
        ['Test', '26A/B', '청년', '', '', ''],
        ['Test', source_type, '청년', '26.37', '15.1', '10'],
    ], {'subtypes': [{'name': '26A', 'exclusiveArea': area, 'commonArea': 888, 'constructedHouseholdCount': 9999}]})
    [house_type] = result.sheet['housingTypes'][0]['houseTypes']
    assert (house_type['exclusiveArea'], house_type['commonArea'], house_type['constructedHouseholdCount']) == (area, 888, 9999)
    fields = {path.rpartition('.')[2] for path in result.unresolved() if path.startswith('housingTypes[0].houseTypes[0].')}
    assert fields == {'commonArea', 'constructedHouseholdCount'} | (set() if confirmed else {'exclusiveArea'})


@pytest.mark.parametrize("cell, expected", [
    ("서울특별시 중구 세종대로 110 (태평로1가)", "서울특별시 중구 세종대로 110"),
    ("강원특별자치도 평창군 용평면 장평리 123-4번지 일원", "강원특별자치도 평창군 용평면 장평리 123-4"),
    ("경기도 화성시 동탄면 영천리 12, 13 외 3필지", "경기도 화성시 동탄면 영천리 12"),
    ("경기도\n화성시  동탄대로 5", "경기도 화성시 동탄대로 5"),
    ("화성동탄2 A-3블록", None),
    ("경기도 화성시 일원", None),
    (None, None),
])
def test_supply_table_address_cell_becomes_one_representative_address(cell, expected):
    assert supply_assembly.normalize_address(cell) == expected


@pytest.mark.parametrize("left, right", [
    ("서울시 중구 세종대로 110", "서울특별시 중구 세종대로 110"),
    ("강원도 평창군 용평면 새이들길 23", "강원특별자치도 평창군 용평면 새이들길 23"),
    ("전라북도 전주시 완산구 효자로 1", "전북특별자치도 전주시 완산구 효자로 1"),
])
def test_abbreviated_or_old_province_names_are_the_same_address(left, right):
    assert supply_assembly.address_key(left) == supply_assembly.address_key(right)


def test_jeju_city_address_is_not_read_as_a_province_abbreviation():
    assert supply_assembly.address_key("제주시 연동 1") != supply_assembly.address_key("제주특별자치도 연동 1")


def test_address_cut_off_inside_parentheses_by_the_cell_width_keeps_the_address_before_it():
    assert supply_assembly.normalize_address("서울특별시 중구 세종대로 110(태평로1가") == "서울특별시 중구 세종대로 110"


@pytest.mark.parametrize("cell", ["경기도 화성시 동탄2신도시 일원", "경기도 화성시 동탄2지구 A-62블록"])
def test_district_or_block_names_without_a_lot_or_building_number_are_not_addresses(cell):
    assert supply_assembly.normalize_address(cell) is None


def test_model_repeating_the_same_table_row_keeps_one_cell():
    # 사천벌리1: 모델이 같은 표 행을 두 번 쓰면(대상 이름 없음·예비 110) 같은 대상이 둘 생겨 예비자 수가 두 번 보였다.
    selected = pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[1],
        supply_row_ids=frozenset({"P1:T1:R3"}),
        supply_row_text={"P1:T1:R3": "26\t298\t26.37\t10.76\t-\t-\t37.13\t77\t110"},
        notice_text="body", notice_pages=[1], complex_candidates=[], table_structure_fallback=False,
        ambiguous_supply_tables=False,
        supply_row_values={"P1:T1:R3": {"housingType": "26", "exclusiveArea": "26.37", "reserveCount": "110"}},
    )
    item = {"rowIds": ["P1:T1:R3"], "complexName": "", "housingType": "26", "target": "", "reserveCount": 110,
            "exclusiveArea": 26.37}

    result = supplied(selected, item, dict(item))

    assert readable(result.sheet) == {"cells": ["26/전체"], "quotas": [("RESERVE", 110, ["26/전체"])], "leaseTerms": []}
    assert not [path for path in result.unresolved() if "cells[" in path or "targets[" in path]


def sacheon_pages() -> pages.PromptPages:
    """사천벌리1 공급표(1쪽)와 신청자 묶음 머리글로 나뉜 임대조건표(2쪽)를 표 판독기로 읽은 입력."""
    from test_tables import SACHEON_RENT_CELLS, SACHEON_SUPPLY_CELLS
    rows = [*tables.SupplyTable.of(1, 1, SACHEON_SUPPLY_CELLS, None, False).rows,
            *tables.SupplyTable.of(2, 1, SACHEON_RENT_CELLS, None, False).rows]
    return pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[1, 2],
        supply_row_ids=frozenset(row.id for row in rows), supply_row_text={row.id: row.text for row in rows},
        notice_text="body", notice_pages=[1], complex_candidates=[], table_structure_fallback=False,
        ambiguous_supply_tables=False, supply_row_values={row.id: row.values for row in rows},
        supply_row_target_values={row.id: row.target_values for row in rows},
    )


def sacheon_item(row: int, target: str, deposit: int, rent: int) -> dict:
    return {"rowIds": [f"P1:T1:R{row}", f"P2:T1:R{row}"], "complexName": "", "housingType": {4: "26", 5: "31"}[row],
            "target": target, "reserveCount": {4: 110, 5: 30}[row], "rentalDeposit": deposit, "monthlyRent": rent}


def test_targets_named_by_applicant_group_headers_are_checked_against_that_groups_columns():
    # 사천벌리1 임대조건표는 가군·나군이 금액 열 위의 병합 머리글이다. 대상 이름은 칸이 아니라 그 머리글에 있고,
    # 보증금·월임대료 열은 묶음마다 하나씩이라 표 전체로는 정할 수 없어 맞는 응답도 모두 비워졌다.
    result = supplied(sacheon_pages(),
                      sacheon_item(4, "가군", 2520000, 50160), sacheon_item(4, "나군", 7648000, 115940),
                      sacheon_item(5, "가군", 2993000, 59570), sacheon_item(5, "나군", 8692000, 127970),
                      shared=[{"rowIndexes": [0, 1], "field": "reserveCount", "count": 110, "rowIds": ["P1:T1:R4"]}])

    # 예비자 칸 하나를 가군·나군이 함께 쓰므로 대상마다 복제하지 않고 두 칸이 함께 쓰는 수량 하나로 둔다.
    assert readable(result.sheet) == {
        "cells": ["26/가군", "26/나군", "31/가군", "31/나군"],
        "quotas": [("RESERVE", 110, ["26/가군", "26/나군"]), ("RESERVE", 30, ["31/가군", "31/나군"])],
        "leaseTerms": [(2520000, 50160, ["26/가군"]), (7648000, 115940, ["26/나군"]),
                       (2993000, 59570, ["31/가군"]), (8692000, 127970, ["31/나군"])],
    }
    assert not [path for path in result.unresolved() if not path.endswith(".complexName")]
    # 금액 근거는 공급표(1쪽)가 아니라 그 금액 칸이 있는 임대조건표(2쪽) 행을 가리킨다.
    deposit = evidence_at(result.sheet, "leaseTerms[1].rentalDeposit")
    assert deposit["page"] == 2 and "7,648,000" in deposit["quote"]


@pytest.mark.parametrize(("target", "deposit", "rent"), [
    ("나군", 2520000, 50160),  # 다른 묶음(가군) 열의 금액
    ("가군", 126000, 50160),  # 계가 아닌 계약금 열
    ("다군", 2520000, 50160),  # 머리글에 없는 묶음
])
def test_amounts_outside_the_named_groups_columns_are_not_confirmed(target, deposit, rent):
    result = supplied(sacheon_pages(), sacheon_item(4, target, deposit, rent))

    assert [lease["rentalDeposit"] for lease in result.sheet["leaseTerms"]] == [deposit]
    assert "leaseTerms[0].rentalDeposit" in result.unresolved()
    assert ("targets[0].label" in result.unresolved()) == (target == "다군")


def standard_and_lump_sum_supply(deposit: int, rent: int):
    """30번 공고 모양의 모델 답. 공급대상 열이 없는 임대조건표의 한 행에서 기본 임대조건을 읽었다."""
    from test_tables import STANDARD_AND_LUMP_SUM_CELLS
    answer = {"data": {
        "housingTypes": [{"key": "h1", "complexName": "경암부향", "name": "39", "rowIds": ["P4:T1:R4"], "targets": ["t1"]}],
        "targets": [{"key": "t1", "label": "일반"}], "quotas": [],
        "leaseTerms": [{"members": [["h1", "t1"]], "rentalDeposit": deposit, "monthlyRent": rent, "rowIds": ["P4:T1:R4"]}]}}
    return model_supply(table_pages(STANDARD_AND_LUMP_SUM_CELLS, page=4), answer)


def test_base_rent_beside_a_lump_sum_deposit_option_stays_after_the_source_check():
    # 일반형과 전세형 임대조건이 나란한 표에서 모델이 맞게 읽은 일반형 금액이 원문 대조에서 모두 비워졌다.
    result = standard_and_lump_sum_supply(9330000, 82630)

    assert readable(result.sheet)["leaseTerms"] == [(9330000, 82630, ["39/전체"])]
    assert not {path for path in result.unresolved() if path.endswith((".rentalDeposit", ".monthlyRent"))}


@pytest.mark.parametrize(("deposit", "rent", "wrong"), [
    (25856000, 82630, "rentalDeposit"),  # 전세형 보증금
    (300000, 82630, "rentalDeposit"),  # 계가 아닌 계약금 열
    (9330000, 62630, "monthlyRent"),  # 최대전환 시 월임대료
])
def test_amounts_of_the_lump_sum_or_conversion_columns_are_not_the_base_rent(deposit, rent, wrong):
    result = standard_and_lump_sum_supply(deposit, rent)

    assert [(lease["rentalDeposit"], lease["monthlyRent"]) for lease in result.sheet["leaseTerms"]] == [(deposit, rent)]
    assert {path for path in result.unresolved() if path.startswith("leaseTerms[0]")} == {f"leaseTerms[0].{wrong}"}


@pytest.mark.parametrize(("source", "expected"), [
    ("청년(소득無)", "청년(소득 없음)"),
    ("청년(소득有)", "청년(소득 있음)"),
    ("청년 소득(×)", "청년(소득 없음)"),
    ("청년소득(○)", "청년(소득 있음)"),
    ("청년(소득 X)", "청년(소득 없음)"),
    ("청년(소득O)", "청년(소득 있음)"),
    ("청년(소득없음)", "청년(소득 없음)"),
    ("청년 (소득 있음)", "청년(소득 있음)"),
    ("청년(소득 무)", "청년(소득 없음)"),
    ("청년(소득 유)", "청년(소득 있음)"),
    ("소득 無", "소득 없음"),
    ("고령자(주거약자용)", "고령자(주거약자용)"),
    ("소득유무 무관", "소득유무 무관"),
    ("신혼부부· 한부모가족", "신혼부부·한부모가족"),
    ("신혼부부․ 한부모가족", "신혼부부·한부모가족"),
    ("신혼부부ㆍ한부모가족", "신혼부부·한부모가족"),
    ("「가」군", "가군"),
])
def test_income_split_targets_use_one_notation(source, expected):
    # 같은 공급대상을 소득 유무로 나눈 표기는 공고마다 다르다(소득無·소득(×)·소득 X). 단지에 쌓이는 대상 이름을 하나로 맞춘다.
    assert supply_assembly.canonical_target(source) == expected


def test_single_target_of_a_table_without_target_column_is_all_applicants():
    # 화성동탄2 리츠처럼 공급표·임대조건표에 공급대상 열이 없으면 신청자 구분이 없는 행이다. 모델이 지어낸 이름(일반) 대신
    # LH 정제와 같은 '전체'로 둔다. 대상 열이 있는데 확인하지 못한 이름은 미확인으로 남긴다.
    selected = pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[4],
        supply_row_ids=frozenset({"P4:T2:R5", "P5:T1:R4"}),
        supply_row_text={"P4:T2:R5": "동탄2 A40BL\t074.9900A\t74.99\t272\t2", "P5:T1:R4": "동탄2 A40BL\t74A\t70,163,000\t701,630"},
        notice_text="body", notice_pages=[1], complex_candidates=[], table_structure_fallback=False,
        ambiguous_supply_tables=False,
        supply_row_values={"P4:T2:R5": {"complexName": "동탄2 A40BL", "housingType": "074.9900A", "exclusiveArea": "74.99"},
                           "P5:T1:R4": {"rentalDeposit": "70,163,000", "monthlyRent": "701,630"}},
    )
    item = {"rowIds": ["P4:T2:R5", "P5:T1:R4"], "complexName": "동탄2 A40BL", "housingType": "074.9900A", "target": "일반",
            "exclusiveArea": 74.99, "rentalDeposit": 70163000, "monthlyRent": 701630}

    result = supplied(selected, item)

    assert [item["complexName"] for item in result.sheet["housingTypes"]] == ["동탄2 A40BL"]
    assert readable(result.sheet)["leaseTerms"] == [(70163000, 701630, ["074.9900A/전체"])]
    assert result.unresolved() == set()

    with_column = {key: {**value, "target": "청년"} if key == "P4:T2:R5" else value
                   for key, value in selected.supply_row_values.items()}
    result = supplied(dataclasses.replace(selected, supply_row_values=with_column), item)
    assert [target["label"] for target in result.sheet["targets"]] == ["일반"]
    assert "targets[0].label" in result.unresolved()


def area(selected, item):
    return supplied(selected, item).sheet["housingTypes"][0]["exclusiveArea"]


def test_exclusive_area_missing_from_the_model_is_read_from_the_source_cell_of_that_row():
    # 부산문현2: 모델이 주택형마다 전용면적을 빠뜨린 실행이 있었다. 원문 표 칸(39.85)이 하나로 정해지면 그 값을 쓴다.
    selected = pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[3],
        supply_row_ids=frozenset({"P3:T1:R4"}), supply_row_text={"P3:T1:R4": "39\t44\t39.85\t15.5285"},
        notice_text="body", notice_pages=[1], complex_candidates=[], table_structure_fallback=False,
        ambiguous_supply_tables=False,
        supply_row_values={"P3:T1:R4": {"housingType": "39", "exclusiveArea": "39.85", "constructedHouseholdCount": "44"}},
    )

    assert area(selected, {"rowIds": ["P3:T1:R4"], "complexName": "", "housingType": "39", "target": "대학생"}) == 39.85


def test_exclusive_area_of_a_row_pointing_only_at_the_rent_table_comes_from_the_supply_row_of_the_same_type():
    selected = pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[3, 4],
        supply_row_ids=frozenset({"P3:T1:R4", "P4:T1:R5"}),
        supply_row_text={"P3:T1:R4": "39\t44\t39.85", "P4:T1:R5": "39\t대학생\t56,780,000"},
        notice_text="body", notice_pages=[1], complex_candidates=[], table_structure_fallback=False,
        ambiguous_supply_tables=False,
        supply_row_values={"P3:T1:R4": {"housingType": "39", "exclusiveArea": "39.85"},
                           "P4:T1:R5": {"housingType": "39", "target": "대학생", "rentalDeposit": "56,780,000"}},
    )

    assert area(selected, {"rowIds": ["P4:T1:R5"], "complexName": "", "housingType": "39", "target": "대학생"}) == 39.85


def test_subtype_areas_written_with_labels_in_one_cell_are_read_and_subtypes_take_the_type_number():
    # 인천부평: 공급표 전용면적 칸이 "(A)36.02 (B)36.19"이고 모델은 세부 주택형을 A·B로만 적었다.
    selected = pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[3],
        supply_row_ids=frozenset({"P3:T1:R14"}), supply_row_text={"P3:T1:R14": "36 A/B\t신혼부부·한부모가족\t(A)36.02 (B)36.19"},
        notice_text="body", notice_pages=[1], complex_candidates=[], table_structure_fallback=False,
        ambiguous_supply_tables=False,
        supply_row_values={"P3:T1:R14": {"housingType": "36 A/B", "target": "신혼부부·한부모가족",
                                         "exclusiveArea": "(A)36.02 (B)36.19"}},
    )

    result = supplied(selected, {"rowIds": ["P3:T1:R14"], "complexName": "", "housingType": "36 A/B",
                                 "target": "신혼부부·한부모가족",
                                 "subtypes": [{"name": "A"}, {"name": "B", "exclusiveArea": 36.19}]})

    assert [(item["name"], item["exclusiveArea"]) for item in result.sheet["housingTypes"][0]["houseTypes"]] == [
        ("36A", 36.02), ("36B", 36.19)]


def test_area_is_not_taken_from_the_same_type_row_of_another_complex():
    selected = pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[3, 4],
        supply_row_ids=frozenset({"P3:T1:R4", "P4:T1:R5"}),
        supply_row_text={"P3:T1:R4": "A단지\t39\t39.85", "P4:T1:R5": "B단지\t39\t대학생"},
        notice_text="body", notice_pages=[1], complex_candidates=[], table_structure_fallback=False,
        ambiguous_supply_tables=False,
        supply_row_values={"P3:T1:R4": {"complexName": "A단지", "housingType": "39", "exclusiveArea": "39.85"},
                           "P4:T1:R5": {"complexName": "B단지", "housingType": "39", "target": "대학생"}},
    )

    assert area(selected, {"rowIds": ["P4:T1:R5"], "complexName": "B단지", "housingType": "39", "target": "대학생"}) is None


def test_unnamed_targets_of_different_source_rows_of_one_type_are_one_cell_with_the_summed_count():
    # 같은 주택형의 두 표 행(101동·102동)을 모델이 대상 이름 없이 냈다. 공급표에서는 그 주택형의 대상 칸 하나에 수를 더한다.
    selected = pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[1],
        supply_row_ids=frozenset({"P1:T1:R3", "P1:T1:R4"}),
        supply_row_text={"P1:T1:R3": "26\t101동\t5", "P1:T1:R4": "26\t102동\t5"},
        notice_text="body", notice_pages=[1], complex_candidates=[], table_structure_fallback=False,
        ambiguous_supply_tables=False,
        supply_row_values={"P1:T1:R3": {"housingType": "26", "reserveCount": "5"},
                           "P1:T1:R4": {"housingType": "26", "reserveCount": "5"}},
    )

    result = supplied(selected, {"rowIds": ["P1:T1:R3"], "housingType": "26", "target": "", "reserveCount": 5},
                      {"rowIds": ["P1:T1:R4"], "housingType": "26", "target": "", "reserveCount": 5})

    assert readable(result.sheet) == {"cells": ["26/"], "quotas": [("RESERVE", 10, ["26/"])], "leaseTerms": []}


def test_area_is_not_taken_from_a_cited_row_of_another_housing_type():
    # 경기행복주택 파주: 모델이 단지명을 이어받으려고 26A 행을 함께 가리켜도 35AB의 면적(병합 칸)으로 26.79를 쓰지 않는다.
    selected = pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[4],
        supply_row_ids=frozenset({"P4:T1:R20", "P4:T1:R22"}),
        supply_row_text={"P4:T1:R20": "파주\t26A\t청년\t10\t26.7900", "P4:T1:R22": "35AB\t고령자\t10"},
        notice_text="body", notice_pages=[1], complex_candidates=[], table_structure_fallback=False,
        ambiguous_supply_tables=False,
        supply_row_values={"P4:T1:R20": {"complexName": "파주", "housingType": "26A", "exclusiveArea": "26.7900"},
                           "P4:T1:R22": {"housingType": "35AB", "target": "고령자", "reserveCount": "10"}},
    )

    assert area(selected, {"rowIds": ["P4:T1:R20", "P4:T1:R22"], "complexName": "파주", "housingType": "35AB",
                           "target": "고령자"}) is None


HOUSE_TYPE_TABLE = [
    ["주택형 (신청형)", "주택 타입", "주거 전용", "주거 공용", "금회 예비입주자 모집 호수"],
    ["049.7600A", "49A", "49.76", "17.8623", "35"],
    ["059.9000A", "59A", "59.98", "21.5309", "125"],
    [None, "59A1", None, None, None],
    [None, None, "59.99", "21.5345", None],
    [None, "59A2", None, None, None],
    ["059.9000B", "59B", "59.93", "21.5130", "25"],
    [None, "59B1", "59.92", "21.5094", None],
]


def house_type_pages():
    rows = tables.SupplyTable.of(3, 1, HOUSE_TYPE_TABLE, None, False).rows
    return pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[3], supply_row_ids=frozenset(row.id for row in rows),
        supply_row_text={row.id: row.text for row in rows}, notice_text="body", notice_pages=[1],
        complex_candidates=[], table_structure_fallback=False, ambiguous_supply_tables=False,
        supply_row_values={row.id: row.values for row in rows},
        supply_row_subtypes={row.id: row.subtypes for row in rows if row.subtypes},
    )


def one_type(selected, **item):
    result = supplied(selected, {"complexName": "", "target": "일반", **item})
    return result.sheet["housingTypes"][0], result.unresolved()


def test_house_types_of_a_housing_type_row_come_from_its_house_type_column_instead_of_the_model():
    # 모델은 신청형 행의 첫 면적만 읽고 세부 타입을 신청형 이름으로 냈다. 표의 주택타입 열이 세부 타입을 정한다.
    housing_type, unresolved = one_type(house_type_pages(), rowIds=["P3:T1:R3", "P3:T1:R4"], housingType="059.9000A",
                                        exclusiveArea=59.98, subtypes=[{"name": "059.9000A", "exclusiveArea": 59.98}])

    # 면적이 같은 59A·59A1도 공고문 이름대로 따로 둔다.
    assert housing_type["houseTypes"] == [
        {"name": name, "exclusiveArea": area, "commonArea": common, "supplyArea": None, "constructedHouseholdCount": None}
        for name, area, common in (("59A", 59.98, 21.5309), ("59A1", 59.98, 21.5309), ("59A2", 59.99, 21.5345))
    ]
    # 주택형 자체의 면적은 모델이 낸 첫 면적을 원문 칸과 대조한 값이다.
    assert housing_type["exclusiveArea"] == 59.98
    assert not [path for path in unresolved if ".houseTypes" in path]


def test_housing_type_named_by_its_house_type_cell_keeps_a_name_when_the_table_heads_that_column_as_housing_kind():
    # 부천시 행복주택: 공급형별(16) 옆 '주택 유형' 열에 주택타입(16A)을 적는다. 모델이 주택유형 표기를 이름으로 내도 주택형 이름이
    # 비워지지 않고, 공급형별이 주택형 이름, 주택유형이 세부 주택타입이 된다(공고에서는 묶고 단지 주택타입에서는 나눔).
    cells = [
        ["공급 형별", "공급 대상", "예비자 모집 호수", "주택 유형", "주거 전용", "임대보증금(천원)"],
        ["16", "청년 계층", "30", "16A", "16.75", "26,856"],
        ["36", "신혼부부", "60", "36A", "36.14", "69,624"],
        [None, None, None, "36B", None, None],
    ]
    rows = tables.SupplyTable.of(2, 1, cells, None, False).rows
    selected = dataclasses.replace(
        house_type_pages(), supply_pages=[2], supply_row_ids=frozenset(row.id for row in rows),
        supply_row_text={row.id: row.text for row in rows}, supply_row_values={row.id: row.values for row in rows},
        supply_row_subtypes={row.id: row.subtypes for row in rows if row.subtypes})

    result = supplied(selected,
                      {"complexName": "", "target": "청년 계층", "rowIds": ["P2:T1:R2"], "housingType": "16A"},
                      {"complexName": "", "target": "신혼부부", "rowIds": ["P2:T1:R3", "P2:T1:R4"], "housingType": "36"})

    assert [(item["name"], [house["name"] for house in item["houseTypes"]]) for item in result.sheet["housingTypes"]] == [
        ("16", ["16A"]), ("36", ["36A", "36B"])]
    assert not [path for path in result.unresolved() if path.endswith(".name")]


def test_housing_type_with_one_house_type_still_gets_that_house_type_and_keeps_its_area_from_the_source_cell():
    housing_type, _ = one_type(house_type_pages(), rowIds=["P3:T1:R2"], housingType="049.7600A")

    assert [(item["name"], item["exclusiveArea"]) for item in housing_type["houseTypes"]] == [("49A", 49.76)]
    assert housing_type["exclusiveArea"] == 49.76


def test_house_types_of_a_cited_row_of_another_housing_type_are_not_used():
    housing_type, _ = one_type(house_type_pages(), rowIds=["P3:T1:R3", "P3:T1:R7", "P3:T1:R8"], housingType="059.9000B")

    assert [(item["name"], item["exclusiveArea"]) for item in housing_type["houseTypes"]] == [
        ("59B", 59.93), ("59B1", 59.92)]


def test_house_types_of_several_rows_of_one_housing_type_stay_one_per_house_type_name():
    # 신청형 칸을 병합하지 않고 행마다 다시 적은 표. 같은 면적 59.98이어도 이름이 다른 59A·59A1은 따로다.
    rows = tables.SupplyTable.of(3, 1, [
        ["주택형", "주택타입", "주거전용", "주거공용", "예비자"],
        ["059.9000A", "59A", "59.98", "21.5309", "10"],
        ["059.9000A", "59A1", "59.98", "21.5400", ""],
        ["059.9000A", "59C", "59.99", "21.5345", ""],
    ], None, False).rows
    selected = pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[3], supply_row_ids=frozenset(row.id for row in rows),
        supply_row_text={row.id: row.text for row in rows}, notice_text="body", notice_pages=[1],
        complex_candidates=[], table_structure_fallback=False, ambiguous_supply_tables=False,
        supply_row_values={row.id: row.values for row in rows},
        supply_row_subtypes={row.id: row.subtypes for row in rows if row.subtypes},
    )

    housing_type, _ = one_type(selected, rowIds=["P3:T1:R2", "P3:T1:R3", "P3:T1:R4"], housingType="059.9000A")

    assert [(item["name"], item["exclusiveArea"], item["commonArea"]) for item in housing_type["houseTypes"]] == [
        ("59A", 59.98, 21.5309), ("59A1", 59.98, 21.54), ("59C", 59.99, 21.5345)]


# 다산진건 장기전세(GH 808)를 줄인 표. 주택형(신청형) 칸이 주택타입 행으로 병합되고, 모집호수를 계·입주자·예비자로 나눈다.
# 대기 예비자는 기존 대기자라 모집수가 아니다.
SPLIT_COUNT_TABLE = [
    ["단지명", "주택형", "주택 타입", "주거 전용", "주거 공용", "임대보증금(천원)", "대기 예비자", "모집호수", None, None],
    [None, None, None, None, None, None, None, "계", "입주자", "예비자"],
    ["다산 진건 데시앙", "72", "72A", "72.98", "23.9", "269,680", "8", "13", "0", "13"],
    [None, "84", "84A", "84.98", "25.90", "288,550", "6", "41", "0", "41"],
    [None, None, "84B", "84.95", "27.27", "288,550", "14", "13", "0", "13"],
]


def table_pages(cells, page=5):
    table = tables.SupplyTable.of(page, 1, cells, None, False)
    rows = table.rows
    return pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[page], supply_row_ids=frozenset(row.id for row in rows),
        supply_row_text={row.id: row.text for row in rows}, notice_text="body", notice_pages=[1],
        complex_candidates=[], table_structure_fallback=False, ambiguous_supply_tables=False,
        supply_row_values={row.id: row.values for row in rows},
        supply_row_subtypes={row.id: row.subtypes for row in rows if row.subtypes}, supply_tables=[table],
    )


SPLIT_COUNT_DEPOSITS = {"P5:T1:R3": 269_680_000, "P5:T1:R4": 288_550_000, "P5:T1:R5": 288_550_000}


def dasan(selected, *items, shared=()):
    return supplied(selected, *({"complexName": "다산 진건 데시앙", "target": "일반",
                                 "rentalDeposit": SPLIT_COUNT_DEPOSITS.get(item["rowIds"][0]), **item} for item in items),
                    shared=shared)


def own(name, label, winner, reserve):
    """한 칸만 멤버인 모집수·예비자 수량."""
    return [("WINNER", winner, [f"{name}/{label}"]), ("RESERVE", reserve, [f"{name}/{label}"])]


@pytest.mark.parametrize("labels", [("72", "84", "84"), ("72A", "84A", "84B")])
def test_rows_split_by_house_type_are_labeled_with_the_house_type_column(labels):
    # 주택타입 행마다 뽑으면 표기는 주택타입이다(사용자 결정). 모델이 주택형(84)을 써도 같은 행의 원문 칸이라 미확인으로 버리지 않는다.
    # 72는 주택타입이 하나뿐이라 그 행만으로는 단위를 모르지만, 같은 표의 다른 행이 주택타입 단위라 72A다.
    result = dasan(table_pages(SPLIT_COUNT_TABLE), *(
        {"rowIds": [f"P5:T1:R{number}"], "housingType": label} for number, label in zip((3, 4, 5), labels)))

    assert [(item["name"], item["houseTypes"]) for item in result.sheet["housingTypes"]] == [
        ("72A", []), ("84A", []), ("84B", [])]
    # 모델이 빠뜨린 면적은 그 주택타입 행의 칸에서 읽는다. 주택형 칸이 시작하는 행(72A·84A)도 같다.
    assert [item["exclusiveArea"] for item in result.sheet["housingTypes"]] == [72.98, 84.98, 84.95]
    assert not [path for path in result.unresolved() if path.endswith(".name")]


@pytest.mark.parametrize("label", ["84", "84A"])
def test_rows_by_housing_type_are_labeled_with_the_housing_type_column(label):
    # 주택형마다 뽑으면 표기는 주택형이고, 그 주택형 칸이 걸친 주택타입은 houseTypes다.
    result = dasan(table_pages(SPLIT_COUNT_TABLE), {"rowIds": ["P5:T1:R3"], "housingType": "72"},
                   {"rowIds": ["P5:T1:R4", "P5:T1:R5"], "housingType": label})

    assert [(item["name"], [house["name"] for house in item["houseTypes"]]) for item in result.sheet["housingTypes"]] == [
        ("72", ["72A"]), ("84", ["84A", "84B"])]
    # 주택타입 하나뿐인 72는 그 행의 모집수다. 84는 주택타입 행마다 적힌 모집수의 합(41+13)이다(사용자 결정).
    assert readable(result.sheet)["quotas"] == [*own("72", "전체", 13, 13), *own("84", "전체", 54, 54)]
    assert result.unresolved() == set()


def test_housing_type_row_citing_only_its_first_house_type_row_does_not_take_that_rows_count():
    # 모델이 84 칸이 시작하는 84A 행만 가리켜도 84의 모집수는 84A(41)가 아니라 84A·84B의 합이다.
    result = dasan(table_pages(SPLIT_COUNT_TABLE), {"rowIds": ["P5:T1:R3"], "housingType": "72"},
                   {"rowIds": ["P5:T1:R4"], "housingType": "84"})

    assert result.sheet["housingTypes"][1]["name"] == "84"
    assert readable(result.sheet)["quotas"][2:] == own("84", "전체", 54, 54)


def test_housing_type_row_count_is_checked_against_the_sum_of_its_house_type_rows():
    # 주택형 단위 수량은 주택타입 행마다 적힌 수의 합(41+13)과 대조한다. 한 행의 41은 그 주택형의 수가 아니다.
    selected = table_pages(SPLIT_COUNT_TABLE)
    item = {"rowIds": ["P5:T1:R4", "P5:T1:R5"], "housingType": "84"}
    result = dasan(selected, {**item, "totalSupplyHouseholdCount": 54, "supplyHouseholdCount": 54, "reserveCount": 54})
    assert readable(result.sheet)["quotas"] == own("84", "전체", 54, 54) and result.unresolved() == set()

    result = dasan(selected, {**item, "totalSupplyHouseholdCount": 41, "supplyHouseholdCount": 41, "reserveCount": 41})
    assert {"quotas[0].count", "quotas[1].count"} <= result.unresolved()
    # 단지 주택타입(houseTypes)은 세부 타입마다 따로 둔다.
    assert [house["name"] for house in result.sheet["housingTypes"][0]["houseTypes"]] == ["84A", "84B"]


@pytest.mark.parametrize("cells", [
    # 84B의 모집수가 없다.
    [[None, None, "84B", "84.95", "27.27", "288,550", "14", "", "", ""]],
    # 84B 예비자 칸이 84A와 병합된 공통 수량이다(모집호수 계는 행마다 있다).
    [[None, None, "84B", "84.95", "27.27", "288,550", "14", "13", "0", None]],
    # 84B 수량이 84C와 병합된 공통 수량이다.
    [[None, None, "84B", "84.95", "27.27", "288,550", "14", "13", "0", "13"],
     [None, None, "84C", "84.98", "26.23", "288,550", "10", None, None, None]],
])
# 모델이 84A 한 타입의 수(41)를 내도 합을 정하지 못한 주택형에서는 확인된 값이 아니다.
@pytest.mark.parametrize("model_counts", [{}, {"totalSupplyHouseholdCount": 41, "supplyHouseholdCount": 41,
                                               "reserveCount": 41}])
def test_housing_type_row_count_is_left_empty_when_a_house_type_count_is_missing_or_shared(cells, model_counts):
    table = [*SPLIT_COUNT_TABLE[:4], *cells]
    block = [f"P5:T1:R{number}" for number in range(4, len(table) + 1)]
    result = dasan(table_pages(table), {"rowIds": block, "housingType": "84", **model_counts})

    # 코드는 수를 정하지 않는다. 모델이 낸 수는 미확인으로만 남는다.
    assert len(result.sheet["quotas"]) == (2 if model_counts else 0)
    assert ({"quotas[0].count", "quotas[1].count"} <= result.unresolved()) == bool(model_counts)


# 울산다운2 A-9블록을 줄인 표. 공급형 칸 하나가 주택형 행들에 걸치고 당첨자·예비자 칸도 그 행 전체에 하나로 병합된다.
# 주거약자용 형은 자기 수량을 따로 적고 공급대상 칸만 위 형과 함께 쓴다.
MERGED_COUNT_TABLE = [
    ["공급형", "주택형", "공급대상", "금회 공급호수", None, "주거 전용"],
    [None, None, None, "당첨자", "예비자", None],
    ["55", "55A", "신혼부부", "103", "100", "55.93"],
    [None, "55B", None, None, None, "55.97"],
    ["55 (주거약자용)", "55AS", None, "19", "10", "55.93"],
]


def test_merged_count_under_a_supply_type_cell_is_a_shared_recruitment_not_a_housing_type():
    # 병합 모집과 주택형은 다르다(사용자 교정). 공고문이 '주택형'이라 적은 55A·55B·55AS가 공고 주택형이고, 55A·55B에 걸쳐
    # 병합된 당첨자 103은 두 주택형이 함께 쓰는 모집수, 예비자 100은 함께 쓰는 예비자 수다. 55AS는 자기 수(19, 예비 10)를 가진다.
    # 모델이 55AS 대상을 공급형 칸의 괄호 구분 없이 적어도 표를 코드로 묶을 때와 같이 주거약자용 대상으로 남는다.
    result = supplied(table_pages(MERGED_COUNT_TABLE),
                      *({"rowIds": [f"P5:T1:R{number}"], "housingType": label, "target": "신혼부부"}
                        for number, label in ((3, "55A"), (4, "55B"), (5, "55AS"))))

    assert [(item["name"], item["exclusiveArea"], item["houseTypes"]) for item in result.sheet["housingTypes"]] == [
        ("55A", 55.93, []), ("55B", 55.97, []), ("55AS", 55.93, [])]
    joined = ["55A/신혼부부", "55B/신혼부부"]
    assert readable(result.sheet)["quotas"] == [("WINNER", 103, joined), ("RESERVE", 100, joined),
                                                *own("55AS", "신혼부부(주거약자용)", 19, 10)]
    assert not {path for path in result.unresolved() if path.endswith((".winner", ".reserve"))}


def test_supply_type_qualifier_comes_only_from_the_rows_that_name_the_housing_type():
    # 모델이 병합된 공급대상 칸의 근거로 55A와 55AS 행을 함께 가리켜도, 괄호 구분은 주택형 칸에 그 주택형이 적힌 행의 것이다.
    # 55A에 55AS 행의 '주거약자용'이 붙으면 55A 신혼부부가 주거약자용 신청자격 경로만 받는다.
    both = ["P5:T1:R3", "P5:T1:R5"]
    result = supplied(table_pages(MERGED_COUNT_TABLE), {"rowIds": both, "housingType": "55A", "target": "신혼부부"},
                      {"rowIds": ["P5:T1:R4"], "housingType": "55B", "target": "신혼부부"},
                      {"rowIds": both, "housingType": "55AS", "target": "신혼부부"})

    assert readable(result.sheet)["cells"] == ["55A/신혼부부", "55B/신혼부부", "55AS/신혼부부(주거약자용)"]


# 주택형 칸 하나가 주택타입 행들에 걸치고(84 = 84A·84B) 당첨자·예비자 칸도 그 행 전체에 하나로 병합된 표.
HOUSE_TYPE_MERGED_COUNT_TABLE = [
    ["주택형", "주택 타입", "공급대상", "당첨자", "예비자", "주거 전용"],
    ["84", "84A", "신혼부부", "103", "100", "84.93"],
    [None, "84B", None, None, None, "84.97"],
    ["59", "59A", None, "19", "10", "59.93"],
]


def test_count_cell_merged_over_all_house_type_rows_is_the_housing_type_count():
    # 공고문이 주택형 84 아래 주택타입 84A·84B를 적고 수량 칸 하나를 두 행에 병합했으면 그 칸이 주택형 84의 모집수다.
    # 59가 공급대상 칸의 근거로 84A 행을 함께 가리켜도 그 행의 수량을 나눠 쓰는 것이 아니라 두 형 모두 자기 수가 원문 대조를 통과한다.
    result = supplied(table_pages(HOUSE_TYPE_MERGED_COUNT_TABLE),
                      {"rowIds": ["P5:T1:R2", "P5:T1:R3"], "housingType": "84", "target": "신혼부부",
                       "supplyHouseholdCount": 103, "reserveCount": 100},
                      {"rowIds": ["P5:T1:R2", "P5:T1:R4"], "housingType": "59", "target": "신혼부부",
                       "supplyHouseholdCount": 19, "reserveCount": 10})

    assert [(item["name"], [house["name"] for house in item["houseTypes"]]) for item in result.sheet["housingTypes"]] == [
        ("84", ["84A", "84B"]), ("59", ["59A"])]
    assert readable(result.sheet)["quotas"] == [*own("84", "신혼부부", 103, 100), *own("59", "신혼부부", 19, 10)]
    assert not {path for path in result.unresolved() if path.endswith((".winner", ".reserve"))}


def test_count_merged_in_only_some_columns_is_not_the_housing_type_count():
    # 당첨자 칸은 55A·55B에 걸쳐 병합됐지만 예비자는 행마다 따로 적혔다. 병합 칸 하나로도, 행마다의 합으로도 정하지 않는다.
    # 모델이 첫 행만 읽은 값(103 + 60, 예비 60)을 내도 확인된 값이 아니다. 예비자를 더한 모집수 163은 비우고 예비 60은 미확인으로 남긴다.
    table = [["주택형", "주택 타입", "공급대상", "당첨자", "예비자", "주거 전용"],
             ["55", "55A", "신혼부부", "103", "60", "55.93"], [None, "55B", None, None, "40", "55.97"]]
    result = supplied(table_pages(table), {"rowIds": ["P5:T1:R2", "P5:T1:R3"], "housingType": "55", "target": "신혼부부",
                                           "supplyHouseholdCount": 163, "reserveCount": 60})

    assert [house["name"] for house in result.sheet["housingTypes"][0]["houseTypes"]] == ["55A", "55B"]

    assert [quota["count"] for quota in result.sheet["quotas"]] == [60]
    assert {"cells[0].winner", "quotas[0].count"} <= result.unresolved()


# 예비입주자만 모집하는 공고(51번 모양)를 줄인 표. 주택형(신청형) 칸이 주택타입 행에 걸치고 '금회 예비입주자 모집 호수' 칸 하나가
# 그 행 전체에 병합된다. 059.9000A는 주택타입 행 사이에 면적만 적은 이어지는 줄이 낀다.
RESERVE_ONLY_HOUSE_TYPE_TABLE = [
    ["주택형 (신청형)", "주택 타입", "주거 전용", "주거 공용", "관리호수", "현재 예비자", "금회 예비입주자 모집 호수"],
    ["049.7600A", "49A", "49.76", "17.8623", "172", "0", "35"],
    ["059.9000A", "59A", "59.98", "21.5309", "492", "0", "125"],
    [None, "59A1", None, None, None, None, None],
    [None, None, "59.99", "21.5345", None, None, None],
    [None, "59C", None, None, None, None, None],
    ["059.9000B", "59B", "59.93", "21.5130", None, None, "25"],
    [None, "59B1", "59.92", "21.5094", None, None, None],
]


def reserve_only_supply(table, *counts: int, first_row_only: bool = False):
    """51번 공고 모양의 모델 답. 주택형마다 그 주택형 칸이 걸친 행(또는 칸이 시작하는 행만)을 가리키고 예비자 수만 답한다."""
    blocks = (("049.7600A", [2]), ("059.9000A", [3, 4, 5, 6]), ("059.9000B", [7, 8]))
    types = [{"key": f"h{at}", "complexName": "", "name": name,
              "rowIds": [f"P3:T1:R{number}" for number in (rows[:1] if first_row_only else rows)], "targets": ["t1"]}
             for at, (name, rows) in enumerate(blocks, 1)]
    quotas = [{"kind": "RESERVE", "count": count, "members": [[housing_type["key"], "t1"]],
               "rowIds": housing_type["rowIds"][:1]} for housing_type, count in zip(types, counts)]
    answer = {"data": {"housingTypes": types, "targets": [{"key": "t1", "label": "일반"}], "quotas": quotas,
                       "leaseTerms": []}}
    return model_supply(table_pages(table, page=3), answer)


# 모델은 주택형 칸이 걸친 행을 모두 가리키기도 하고 칸이 시작하는 행만 가리키기도 한다.
@pytest.mark.parametrize("first_row_only", [False, True])
def test_reserve_count_merged_over_the_house_type_rows_of_a_reserve_only_table_is_the_housing_type_count(first_row_only):
    # 모델이 맞게 읽은 예비자 수(125·25)가 원문 대조에서 비워졌다. 예비자만 모집하는 표는 입주자 열이 없어 주택타입 행을 묶은
    # 주택형의 모집수를 정하지 못했고, 주택타입 행 사이에 면적 줄이 끼면 병합된 수량 칸도 주택형의 칸으로 보지 않았다.
    result = reserve_only_supply(RESERVE_ONLY_HOUSE_TYPE_TABLE, 35, 125, 25, first_row_only=first_row_only)

    assert readable(result.sheet)["quotas"] == [*own("049.7600A", "전체", 35, 35), *own("059.9000A", "전체", 125, 125),
                                                *own("059.9000B", "전체", 25, 25)]
    assert not {path for path in result.unresolved() if path.endswith((".winner", ".reserve"))}


@pytest.mark.parametrize("first_row_only", [False, True])
def test_reserve_count_of_a_reserve_only_table_is_still_checked_against_the_merged_cell(first_row_only):
    # 병합 칸의 수(125)가 아닌 값(관리호수 492)은 확인된 값이 아니다.
    result = reserve_only_supply(RESERVE_ONLY_HOUSE_TYPE_TABLE, 35, 492, 25, first_row_only=first_row_only)

    at = readable(result.sheet)["quotas"].index(("RESERVE", 492, ["059.9000A/전체"]))
    assert f"quotas[{at}].count" in result.unresolved()


@pytest.mark.parametrize(("second", "count", "confirmed"), [(None, 15, True), (None, 58, False), ("7", 15, False)])
def test_reserve_count_merged_over_some_targets_of_a_reserve_only_table_is_their_shared_recruited_count(second, count, confirmed):
    # 구미·김천·의성 행복주택: 청년 두 줄이 함께 쓰는 예비자 칸을, 예비자 수로는 확인하고 같은 칸에서 온 모집수로는 확인하지 못했다.
    table = [["공급 형별", "공급 대상", "건설호수", "금회 모집 예비자 수", "주거 전용"],
             ["26A", "청년(소득無)", "58", "15", "26.44"], [None, "청년(소득有)", None, second, None], [None, "수급자", "10", "3", "26.44"]]
    kinds = ("WINNER", "RESERVE")
    answer = {"data": {"housingTypes": [{"key": "h1", "complexName": "", "name": "26A", "targets": ["t1", "t2", "t3"],
                                         "rowIds": ["P3:T1:R2", "P3:T1:R3", "P3:T1:R4"]}], "leaseTerms": [],
                       "targets": [{"key": "t1", "label": "청년", "applicationCondition": "소득無"},
                                   {"key": "t2", "label": "청년", "applicationCondition": "소득有"}, {"key": "t3", "label": "수급자"}],
                       "quotas": [{"kind": kind, "count": count, "members": [["h1", "t1"], ["h1", "t2"]], "rowIds": ["P3:T1:R2"]} for kind in kinds]
                       + [{"kind": kind, "count": 3, "members": [["h1", "t3"]], "rowIds": ["P3:T1:R4"]} for kind in kinds]}}
    result = model_supply(table_pages(table, page=3), answer)

    assert not {path for path in result.unresolved() if path.startswith("quotas")} if confirmed \
        else any(path.startswith("quotas") for path in result.unresolved())


def conversion_line_supply(line: list, count: int = 20):
    """대상 한 줄 아래에 전환보증금 감액 줄(line)이 이어진 표의 모델 답. 모델은 대상이 적힌 줄만 가리킨다."""
    table = [["공급 형별", "공급 대상", "금회 모집 예비자 수", "임대보증금(천원)", "월임대료(원)", "전환가능 보증금 한도액(천원)", "주거전용"],
             ["26", "고령자", "20", "19,760", "99,780", "(+)7,000", "26.17"], line]
    answer = {"data": {"housingTypes": [{"key": "h1", "complexName": "", "name": "26", "rowIds": ["P3:T1:R2"], "targets": ["t1"]}],
                       "targets": [{"key": "t1", "label": "고령자"}], "leaseTerms": [],
                       "quotas": [{"kind": "RESERVE", "count": count, "members": [["h1", "t1"]], "rowIds": ["P3:T1:R2"]}]}}
    return model_supply(table_pages(table, page=3), answer)


def test_count_cell_merged_over_the_conversion_line_of_its_own_target_is_that_targets_count():
    # 양산시 행복주택: 감액 줄((-)16,000)까지 병합된 모집 칸을 다른 대상과 함께 쓰는 칸으로 보아, 맞게 읽은 예비자 수가 미확인이 됐다.
    result = conversion_line_supply([None, None, None, None, None, "(-)16,000", None])

    assert readable(result.sheet)["quotas"] == own("26", "고령자", 20, 20)
    assert not {path for path in result.unresolved() if path.startswith("quotas")}

    # 칸과 다른 수는 여전히 확인된 값이 아니다.
    assert any(path.startswith("quotas") for path in conversion_line_supply([None, None, None, None, None, "(-)16,000", None], 39).unresolved())


@pytest.mark.parametrize("line", [
    pytest.param([None, "주거급여수급자", None, "15,000", "80,000", "(+)5,000", None], id="다른 대상"),
    pytest.param([None, None, None, "15,000", "80,000", "(+)5,000", None], id="대상 이름 없는 다른 금액"),
    pytest.param([None, None, None, None, None, "소득 있음", None], id="글자가 적힌 줄"),
])
def test_count_cell_merged_over_a_line_that_may_be_another_target_stays_unconfirmed(line):
    result = conversion_line_supply(line)

    assert any(path.startswith("quotas") for path in result.unresolved())


@pytest.mark.parametrize("first_row_only", [False, True])
def test_reserve_count_merged_into_the_next_housing_type_is_not_one_housing_types_count(first_row_only):
    # 예비자 칸이 다음 주택형 행까지 병합되면 두 주택형이 함께 쓰는 수다. 한 주택형의 수로 확인하지 않는다.
    table = [*RESERVE_ONLY_HOUSE_TYPE_TABLE[:6], ["059.9000B", "59B", "59.93", "21.5130", None, None, None],
             RESERVE_ONLY_HOUSE_TYPE_TABLE[7]]
    result = reserve_only_supply(table, 35, 125, 25, first_row_only=first_row_only)

    quotas = readable(result.sheet)["quotas"]
    unconfirmed = {f"quotas[{at}].count" for at, quota in enumerate(quotas)
                   if quota[2] in (["059.9000A/전체"], ["059.9000B/전체"])}
    assert unconfirmed and unconfirmed <= result.unresolved()


@pytest.mark.parametrize(("count", "confirmed"), [(125, True), (100, False)])
def test_reserve_counts_written_on_each_house_type_row_of_a_reserve_only_table_sum_to_the_housing_type_count(count, confirmed):
    # 예비자 수를 주택타입 행마다 적은 표는 그 합(100 + 25)이 주택형의 모집수·예비자 수다. 한 행의 수(100)는 주택형의 수가 아니다.
    table = [RESERVE_ONLY_HOUSE_TYPE_TABLE[0], ["059.9000B", "59B", "59.93", "21.5130", "40", "0", "100"],
             [None, "59B1", "59.92", "21.5094", "13", "0", "25"]]
    answer = {"data": {
        "housingTypes": [{"key": "h1", "complexName": "", "name": "059.9000B", "rowIds": ["P3:T1:R2", "P3:T1:R3"],
                          "targets": ["t1"]}],
        "targets": [{"key": "t1", "label": "일반"}], "leaseTerms": [],
        "quotas": [{"kind": "RESERVE", "count": count, "members": [["h1", "t1"]], "rowIds": ["P3:T1:R2"]}]}}

    result = model_supply(table_pages(table, page=3), answer)

    at = readable(result.sheet)["quotas"].index(("RESERVE", count, ["059.9000B/전체"]))
    assert (f"quotas[{at}].count" in result.unresolved()) != confirmed
    assert ("WINNER", 125, ["059.9000B/전체"]) in readable(result.sheet)["quotas"]


def test_housing_type_row_sum_does_not_let_other_house_type_cells_confirm_other_values():
    # 합을 위해 84B 행을 읽어도 84A 행만 가리킨 주택형의 면적은 84A 칸과만 대조한다(84B 면적 84.95는 아니다).
    result = dasan(table_pages(SPLIT_COUNT_TABLE), {"rowIds": ["P5:T1:R3"], "housingType": "72"},
                   {"rowIds": ["P5:T1:R4"], "housingType": "84", "exclusiveArea": 84.95})

    assert readable(result.sheet)["quotas"][2:] == own("84", "전체", 54, 54)
    assert result.sheet["housingTypes"][1]["exclusiveArea"] == 84.95
    assert "housingTypes[1].exclusiveArea" in result.unresolved()


def test_label_found_in_neither_housing_column_stays_unresolved():
    result = dasan(table_pages(SPLIT_COUNT_TABLE), {"rowIds": ["P5:T1:R5"], "housingType": "85B"})

    assert result.sheet["housingTypes"][0]["name"] == "85B"
    assert {"path": "housingTypes[0].name", "reason": "추출한 값이 같은 의미의 원문 표 열에서 확인되지 않음"} in (
        result.sheet["unresolvedFields"])


def test_recruitment_count_of_a_table_whose_entrants_are_all_zero_is_the_reserve_count():
    # 입주자 0 + 예비자 13 = 계 13. 입주자가 모두 0인 표는 예비자만 모집하는 표라 예비자 수가 모집수다(사용자 결정).
    selected = table_pages(SPLIT_COUNT_TABLE)
    result = dasan(selected, {"rowIds": ["P5:T1:R5"], "housingType": "84B", "totalSupplyHouseholdCount": 13,
                              "supplyHouseholdCount": 13, "reserveCount": 13})
    assert readable(result.sheet)["quotas"] == own("84B", "전체", 13, 13)

    # 모델이 입주자 칸(0)을 모집수로 내도 예비자만 모집하는 표라 예비자 수로 바로잡는다.
    result = dasan(selected, {"rowIds": ["P5:T1:R5"], "housingType": "84B", "totalSupplyHouseholdCount": 0,
                              "supplyHouseholdCount": 0, "reserveCount": 13})
    assert readable(result.sheet)["quotas"] == own("84B", "전체", 13, 13)
    assert result.unresolved() == set()


@pytest.mark.parametrize("entrants", ["0", "-"])
@pytest.mark.parametrize("winners", [{"t1": 13, "t2": 5}, None, {"t1": 0, "t2": 0}])
def test_target_rows_of_a_table_whose_entrants_are_all_zero_take_their_reserve_counts(winners, entrants):
    # 입주자가 모두 0인 표에서 공급대상마다 행이 따로 있다. 대상별 모집수는 대상별 예비자 수다. 모델이 예비자 수를 내든,
    # 빠뜨리든, 입주자 칸(0)을 옮기든 결과는 같고 0이 확인된 값으로 남지 않는다.
    table = [["단지명", "주택형", "공급대상", "모집호수", None, None], [None, None, None, "계", "입주자", "예비자"],
             ["Test", "26", "청년", "13", entrants, "13"], [None, None, "고령자", "5", entrants, "5"]]
    quotas = []
    for key, row_id, reserve in (("t1", "P2:T1:R3", 13), ("t2", "P2:T1:R4", 5)):
        if winners is not None:
            quotas.append({"kind": "WINNER", "count": winners[key], "members": [["h1", key]], "rowIds": [row_id]})
        quotas.append({"kind": "RESERVE", "count": reserve, "members": [["h1", key]], "rowIds": [row_id]})
    answer = {"data": {"housingTypes": [{"key": "h1", "complexName": "Test", "name": "26",
                                         "rowIds": ["P2:T1:R3", "P2:T1:R4"], "targets": ["t1", "t2"]}],
                       "targets": [{"key": "t1", "label": "청년"}, {"key": "t2", "label": "고령자"}],
                       "quotas": quotas, "leaseTerms": []}}

    result = model_supply(table_pages(table, page=2), answer)

    assert readable(result.sheet)["quotas"] == [*own("26", "청년", 13, 13), *own("26", "고령자", 5, 5)]
    assert result.unresolved() == set()


def test_house_type_block_of_a_table_whose_entrants_are_all_zero_replaces_a_copied_zero():
    # 주택타입 여럿을 묶은 84(84A·84B)에서 모델이 입주자 칸 합(0)을 모집수로 내도 예비자 합 54로 바로잡는다.
    result = dasan(table_pages(SPLIT_COUNT_TABLE), {"rowIds": ["P5:T1:R4", "P5:T1:R5"], "housingType": "84",
                                                    "totalSupplyHouseholdCount": 0, "supplyHouseholdCount": 0,
                                                    "reserveCount": 54})
    assert readable(result.sheet)["quotas"] == own("84", "전체", 54, 54)
    assert result.unresolved() == set()


def test_entrant_count_of_a_row_is_its_recruitment_count_even_when_the_reserve_cell_is_merged_over_other_rows():
    # 계·입주자·예비자 표에서 예비자(와 계)만 세 행에 병합됐다. 병합이 시작된 행의 계 − 예비자는 묶음 전체의 당첨자 합이라
    # 그 행의 모집수가 아니다. 각 행의 모집수는 자기 입주자 칸이다(금액이 달라 주택형을 묶지 않는다).
    table = [["단지명", "주택형", "공급대상", "모집호수", None, None, "임대보증금(원)"],
             [None, None, None, "계", "입주자", "예비자", None],
             ["Test", "49A", "청년", "68", "5", "56", "1,000"],
             [None, "49B", "청년", None, "4", None, "2,000"],
             [None, "49C", "청년", None, "3", None, "3,000"]]
    result = supplied(table_pages(table, page=2), *(
        {"rowIds": [f"P2:T1:R{number}"], "complexName": "Test", "housingType": label, "target": "청년",
         "supplyHouseholdCount": count, "rentalDeposit": deposit}
        for number, label, count, deposit in ((3, "49A", 5, 1000), (4, "49B", 4, 2000), (5, "49C", 3, 3000))))

    assert [quota for quota in readable(result.sheet)["quotas"] if quota[0] == "WINNER"] == [
        ("WINNER", 5, ["49A/청년"]), ("WINNER", 4, ["49B/청년"]), ("WINNER", 3, ["49C/청년"])]
    assert not {path for path in result.unresolved() if path.endswith(".winner")}


def test_recruitment_count_missing_from_the_model_is_read_from_the_source_row():
    # 작업 121: 모델이 수량을 모두 빠뜨렸다. 이 주택형만 가리키는 수량 행이 하나면 그 칸에서 읽는다.
    result = dasan(table_pages(SPLIT_COUNT_TABLE), *({"rowIds": [f"P5:T1:R{number}"], "housingType": label}
                                                     for number, label in ((3, "72A"), (4, "84A"), (5, "84B"))))

    assert readable(result.sheet)["quotas"] == [*own("72A", "전체", 13, 13), *own("84A", "전체", 41, 41),
                                                *own("84B", "전체", 13, 13)]
    assert result.unresolved() == set()


@pytest.mark.parametrize("table", [
    [["단지명", "주택형", "공급대상", "당첨자 수", "예비자"], ["Test", "26A", "청년", "2", "41"]],
    # 하위 열 없는 모집호수 옆에 예비자 열이 따로 있으면 모집호수는 입주자 수다.
    [["단지명", "주택형", "공급대상", "모집호수", "예비자"], ["Test", "26A", "청년", "2", "41"]],
    # 모집호수를 입주자·예비자로만 나눈 표와, 계가 뒤에 있는 표. 모집호수 머리글은 맨 왼쪽 하위 열(입주자)에만 붙는다.
    # 계(입주자 + 예비자)는 모집수가 아니다.
    [["단지명", "주택형", "공급대상", "모집호수", None], [None, None, None, "입주자", "예비자"],
     ["Test", "26A", "청년", "2", "41"]],
    [["단지명", "주택형", "공급대상", "모집호수", None, None], [None, None, None, "입주자", "예비자", "계"],
     ["Test", "26A", "청년", "2", "41", "43"]],
    # 입주자 열 없이 계와 예비자만 적은 표. 모집수는 계에서 예비자를 뺀 입주자 수다.
    [["단지명", "주택형", "공급대상", "모집호수 계", "예비자"], ["Test", "26A", "청년", "43", "41"]],
])
def test_recruitment_count_is_the_entrants_without_the_reserves(table):
    # 모집수는 입주자(당첨자) 수이고 예비자는 넣지 않는다(사용자 결정: 공고문 '총 N호 모집'은 당첨자 합계).
    selected = table_pages(table, page=1)
    row_id = f"P1:T1:R{len(table)}"
    item = {"rowIds": [row_id], "complexName": "Test", "housingType": "26A", "target": "청년"}

    result = supplied(selected, {**item, "totalSupplyHouseholdCount": 2, "supplyHouseholdCount": 2, "reserveCount": 41})
    assert readable(result.sheet)["quotas"] == own("26A", "청년", 2, 41)
    # 입주자와 예비자의 합(계)을 낸 모집수는 원문 모집수와 다르다.
    result = supplied(selected, {**item, "totalSupplyHouseholdCount": 43, "supplyHouseholdCount": 43})
    assert readable(result.sheet)["quotas"] == [("RESERVE", 41, ["26A/청년"])]
    assert "cells[0].winner" in result.unresolved()
    # 모델이 빠뜨리면 입주자 칸(계만 있으면 계에서 예비자를 뺀 수)으로 채운다.
    result = supplied(selected, item)
    assert readable(result.sheet)["quotas"] == own("26A", "청년", 2, 41)


# 탑석센트럴자이(GH 845)를 줄인 표. 모집호수 칸이 세 주택형 행에 세로 병합된 공통 수량이다.
SHARED_COUNT_TABLE = [
    ["단지명", "주택형", "주거 전용", "대기 예비자", "모집호수", None, None],
    [None, None, None, None, "계", "입주자", "예비자"],
    ["탑석 센트럴 자이", "49A", "49.9285", "0", "70", "14", "56"],
    [None, "49B", "49.9091", None, None, None, None],
    [None, "49C", "49.9438", None, None, None, None],
]
JOINED = ["49A/전체", "49B/전체", "49C/전체"]


def test_types_sharing_a_merged_recruitment_count_are_one_quota_over_each_type():
    # 공고가 세 주택형에 모집호수 하나(계 70 = 입주자 14 + 예비자 56)를 적었으면 한 모집 단위다. 주택형은 형마다 하나씩 두고
    # (사용자 결정: 공고에서는 묶고 단지 주택타입은 뗀다) 모집수 14는 복제하지 않고 세 칸이 함께 쓰는 수량 하나다.
    selected = table_pages(SHARED_COUNT_TABLE, page=2)
    items = [{"rowIds": [f"P2:T1:R{number}"], "complexName": "탑석 센트럴 자이", "housingType": label}
             for number, label in ((3, "49A"), (4, "49B"), (5, "49C"))]

    result = dasan(selected, *items)
    assert [(item["name"], item["exclusiveArea"]) for item in result.sheet["housingTypes"]] == [
        ("49A", 49.9285), ("49B", 49.9091), ("49C", 49.9438)]
    assert readable(result.sheet) == {"cells": JOINED, "quotas": [("WINNER", 14, JOINED), ("RESERVE", 56, JOINED)],
                                      "leaseTerms": []}
    assert result.sheet["unresolvedFields"] == []

    # 한 주택형이 병합 칸이 덮는 행을 모두 가리키면 그 주택형의 수량이다.
    result = dasan(selected, {"rowIds": ["P2:T1:R3", "P2:T1:R4", "P2:T1:R5"], "complexName": "탑석 센트럴 자이",
                              "housingType": "49A"})
    assert readable(result.sheet)["quotas"] == own("49A", "전체", 14, 56)

    # 여러 주택형이 같은 수량 행을 가리켜도 그 수량은 공통 수량이라 형마다 복제하지 않는다.
    result = dasan(selected, *({**item, "rowIds": ["P2:T1:R3", *item["rowIds"]]} for item in items[1:]))
    assert readable(result.sheet)["cells"] == ["49B/전체", "49C/전체"]
    assert result.sheet["quotas"] == []


def test_types_sharing_a_count_are_not_joined_when_their_rents_differ():
    # 임대조건이 다른 주택형은 한 모집 단위에 담을 수 없다. 묶지 않고 공통 수량도 복제하지 않는다.
    selected = table_pages(SHARED_COUNT_TABLE, page=2)
    result = dasan(selected, *({"rowIds": [f"P2:T1:R{number}"], "complexName": "탑석 센트럴 자이",
                                "housingType": label, "rentalDeposit": deposit}
                               for number, label, deposit in ((3, "49A", 1000), (4, "49B", 2000), (5, "49C", 3000))))

    assert readable(result.sheet)["cells"] == JOINED
    assert result.sheet["quotas"] == []


def test_shared_recruitment_count_written_as_the_entrant_reserve_sum_is_not_the_recruitment_count():
    # 모델이 세 행의 공통 수량으로 낸 70은 입주자·예비자를 합한 계라 모집수가 아니다. 모집수는 입주자 칸 14다.
    result = dasan(table_pages(SHARED_COUNT_TABLE, page=2), *(
        {"rowIds": [f"P2:T1:R{number}"], "complexName": "탑석 센트럴 자이", "housingType": label}
        for number, label in ((3, "49A"), (4, "49B"), (5, "49C"))),
        shared=[{"rowIndexes": [0, 1, 2], "field": "supplyHouseholdCount", "count": 70, "rowIds": ["P2:T1:R3"]}])

    assert readable(result.sheet)["quotas"] == [("WINNER", 14, JOINED), ("RESERVE", 56, JOINED)]


def test_partly_merged_count_cells_are_summed_once_in_the_joined_quota():
    # 당첨자 수는 행마다, 예비자만 세 행에 병합됐다. 묶은 모집수는 5 + 4 + 3이고 예비자 56은 한 번만 센다.
    table = [["단지명", "주택형", "당첨자 수", "예비자"], ["Test", "49A", "5", "56"], [None, "49B", "4", None],
             [None, "49C", "3", None]]
    result = supplied(table_pages(table, page=2), *(
        {"rowIds": [f"P2:T1:R{number}"], "complexName": "Test", "housingType": label, "target": "일반"}
        for number, label in ((2, "49A"), (3, "49B"), (4, "49C"))))

    assert readable(result.sheet)["quotas"] == [("WINNER", 12, JOINED), ("RESERVE", 56, JOINED)]


def test_target_values_without_a_target_name_keep_one_cell():
    # 대상 열이 없는 표에서 모델이 target을 빠뜨리고 예비자 수·보증금만 냈다. 대상을 버리면 그 값이 사라진다.
    result = supplied(table_pages(SPLIT_COUNT_TABLE), {
        "rowIds": ["P5:T1:R5"], "complexName": "다산 진건 데시앙", "housingType": "84B", "reserveCount": 13,
        "rentalDeposit": 288550000})

    assert readable(result.sheet)["cells"] == ["84B/전체"]
    assert ("RESERVE", 13, ["84B/전체"]) in readable(result.sheet)["quotas"]


def test_housing_type_row_with_several_targets_does_not_confirm_one_house_type_count_per_target():
    # 합(54)을 대상별로 나눌 근거가 없다. 84A 한 칸(41)과 맞는 대상 수량도 확인된 값이 아니다.
    result = dasan(table_pages(SPLIT_COUNT_TABLE),
                   {"rowIds": ["P5:T1:R4", "P5:T1:R5"], "housingType": "84", "target": "일반",
                    "totalSupplyHouseholdCount": 54},
                   {"rowIds": ["P5:T1:R4", "P5:T1:R5"], "housingType": "84", "target": "우선",
                    "supplyHouseholdCount": 41, "reserveCount": 41})

    # 확인한 주택형 모집수 54와 맞지 않는 대상 모집수 41은 두지 않는다. 54만 두 칸이 함께 쓰는 수량으로 남고, 견줄 확인된 수가
    # 없는 예비자 수 41은 미확인으로 남는다.
    assert [(kind, count, len(members)) for kind, count, members in readable(result.sheet)["quotas"]] == [
        ("RESERVE", 41, 1), ("WINNER", 54, 2)]
    assert {"cells[1].winner", "quotas[0].count"} <= result.unresolved()


# 임대조건표의 전환가능 보증금 한도액 칸(삼척도계). 증액(+)·감액(-) 한도가 위아래 줄이고, 옆 열은 전환 뒤 총액이다.
SAMCHEOK_CONVERSION_TABLE = [
    ["단지명", "주 택 형", "임대조건", None, None, None, "전환가능 보증금 한도액(원)", "최대전환시 임대조건", None],
    [None, None, "임대보증금(원)", None, None, "월임대료 (원)", None, None, None],
    [None, None, None, None, None, None, None, "보증금 (원)", "월임대료 (원)"],
    [None, None, "계", "계약금", "잔금", None, None, None, None],
    ["삼척도계", "46", "24,546,000", "1,200,000", "23,346,000", "92,720", "(+) 6,000,000", "30,546,000", "62,720"],
    [None, None, None, None, None, None, "(-) 20,000,000", "4,546,000", "151,050"],
]


@pytest.mark.parametrize(("converted", "expected"), [
    (6000000, 6000000),
    (20000000, None),  # 감액 한도
    (30546000, None),  # 최대전환 시 보증금(전환 뒤 총액)
])
def test_converted_deposit_is_confirmed_only_against_the_increase_limit_cell(converted, expected):
    result = supplied(table_pages(SAMCHEOK_CONVERSION_TABLE, page=2), {
        "rowIds": ["P2:T1:R5", "P2:T1:R6"], "complexName": "삼척도계", "housingType": "46", "target": "일반",
        "rentalDeposit": 24546000, "monthlyRent": 92720, "convertedDeposit": converted})

    [lease] = result.sheet["leaseTerms"]
    assert (lease["rentalDeposit"], lease["monthlyRent"], lease["convertedDeposit"]) == (24546000, 92720, expected)
    assert ("leaseTerms[0].convertedDeposit" in result.unresolved()) == (expected is None)


@pytest.mark.parametrize(("converted", "expected"), [
    (69000000, 69000000),
    (32000000, None),  # 59B 줄에 적힌 감액 한도
])
def test_increase_limit_of_types_sharing_a_deposit_is_confirmed_when_only_the_first_type_row_is_cited(converted, expected):
    # 59A와 59B는 보증금 칸을 함께 쓰고, 한도 칸은 59A 줄에 증액, 59B 줄에 감액으로 나뉘어 있다. 모델은 59B의 근거로 59A 줄만 대기도 한다.
    selected = two_tables(
        [["단지명", "주택형", "모집호수"], ["호정", "59A", "31"], [None, "59B", "12"]],
        SAMCHEOK_CONVERSION_TABLE[:4] + [
            ["호정", "59A", "46,415,000", "9,200,000", "37,215,000", "485,740", "(+) 69,000,000", "115,415,000", "198,240"],
            [None, "59B", None, None, None, None, "(-) 32,000,000", "14,415,000", "579,070"],
        ])
    amounts = {"complexName": "호정", "target": "일반", "rentalDeposit": 46415000, "monthlyRent": 485740}
    result = supplied(selected,
                      {"rowIds": ["P2:T1:R2", "P3:T1:R5"], "housingType": "59A", "convertedDeposit": 69000000, **amounts},
                      {"rowIds": ["P2:T1:R3", "P3:T1:R5"], "housingType": "59B", "convertedDeposit": converted, **amounts})

    assert limits(result) == {"59A": 69000000, "59B": expected}


@pytest.mark.parametrize(("second_deposit", "confirmed"), [
    ("11,801,000", True),
    ("12,900,000", False),  # 되풀이한 줄의 금액이 다르면 어느 줄이 주거약자형인지 알 수 없다.
])
def test_amounts_of_a_qualified_type_are_confirmed_by_rent_rows_repeating_its_plain_name(second_deposit, confirmed):
    # 대구신서13: 공급표는 26A와 26A (주거약자)로, 임대조건표는 26A를 두 번 적었다.
    selected = two_tables(
        [["단지명", "주택형", "모집호수"], ["대구신서13", "26A", "22"], [None, "26A (주거약자)", "8"], [None, "33A", "34"]],
        SAMCHEOK_CONVERSION_TABLE[:4] + [
            ["대구신서13", "26A", "11,801,000", "500,000", "11,301,000", "163,600", "(+) 18,000,000", "29,801,000", "73,600"],
            [None, None, None, None, None, None, "(-) 7,000,000", "4,801,000", "184,010"],
            [None, "26A", second_deposit, "500,000", "11,301,000", "163,600", "(+) 18,000,000", "29,801,000", "73,600"],
            [None, "33A", "14,886,000", "500,000", "14,386,000", "195,140", "(+) 22,000,000", "36,886,000", "85,140"],
        ])
    deposit = int(second_deposit.replace(",", ""))
    common = {"complexName": "대구신서13", "target": "일반", "monthlyRent": 163600, "convertedDeposit": 18000000}
    result = supplied(selected,
                      {"rowIds": ["P2:T1:R2", "P3:T1:R5"], "housingType": "26A", "rentalDeposit": 11801000, **common},
                      {"rowIds": ["P2:T1:R3", "P3:T1:R7"], "housingType": "26A (주거약자)", "rentalDeposit": deposit, **common})

    assert limits(result) == {"26A": 18000000, "26A (주거약자)": 18000000 if confirmed else None}
    assert ("rentalDeposit" not in unresolved_names(result)) == confirmed


def test_amounts_of_another_type_do_not_confirm_a_qualified_type():
    # 주거약자형의 금액으로 되풀이하지 않는 33A 줄을 가리켰다.
    selected = two_tables(
        [["단지명", "주택형", "모집호수"], ["대구신서13", "26A", "22"], [None, "26A (주거약자)", "8"], [None, "33A", "34"]],
        [["단지명", "주택형", "임대보증금(원)", "월임대료(원)"], ["대구신서13", "26A", "11,801,000", "163,600"],
         [None, "26A", "11,801,000", "163,600"], [None, "33A", "14,886,000", "195,140"]])
    result = supplied(selected, {"rowIds": ["P2:T1:R3", "P3:T1:R4"], "complexName": "대구신서13", "housingType": "26A (주거약자)",
                                 "target": "일반", "rentalDeposit": 14886000, "monthlyRent": 195140},
                      {"rowIds": ["P2:T1:R4"], "complexName": "대구신서13", "housingType": "33A", "target": "일반"})

    assert "rentalDeposit" in unresolved_names(result)


def limits(result) -> dict[str, int | None]:
    """주택형마다의 전환보증금. 금액이 같은 주택형들은 임대조건 한 줄이 함께 가리킨다."""
    names = {housing["key"]: housing["name"] for housing in result.sheet["housingTypes"]}
    return {names[member["housingType"]]: lease["convertedDeposit"] for lease in result.sheet["leaseTerms"] for member in lease["members"]}


@pytest.mark.parametrize(("complexes", "areas", "expected"), [
    (["익산"], [("16", 16.85), ("26", 26.65)], 16.85),
    (["익산"], [("16", 16.85), ("16", 16.98)], None),  # 같은 이름의 면적이 둘이면 어느 것인지 모른다.
    (["익산", "군산"], [("16", 16.85)], None),  # 현황표에는 단지 이름이 없어 어느 단지의 것인지 모른다.
])
def test_area_missing_from_the_recruitment_table_comes_from_the_complex_overview(complexes, areas, expected):
    selected = table_pages([["단지명", "주택형", "공급대상", "금회모집 예비자수"], *([name, "16", "대학생", "180"] for name in complexes)], page=2)
    selected = dataclasses.replace(selected, type_areas=[tables.TypeArea(name, area, 3, f"{name}\t{area}") for name, area in areas])

    result = supplied(selected, *({"rowIds": [f"P2:T1:R{row}"], "complexName": name, "housingType": "16", "target": "대학생", "reserveCount": 180}
                                  for row, name in enumerate(complexes, 2)))

    assert [housing["exclusiveArea"] for housing in result.sheet["housingTypes"]] == [expected] * len(complexes)
    assert "housingTypes[0].exclusiveArea" not in result.unresolved()
    pages_cited = [cite["page"] for cite in result.sheet["evidence"] if cite["path"] == "housingTypes[0].exclusiveArea"]
    assert pages_cited == ([3] if expected else [])


def test_area_of_another_complex_in_the_overview_is_not_taken():
    overview = [["단지명", "공급형별", "건설호수", "주거전용"], ["군산", "16", "100", "16.99"], ["익산", "26", "86", "26.65"], [None, "36", "40", "36.74"]]
    selected = table_pages([["단지명", "주택형", "공급대상", "금회모집 예비자수"], ["익산", "16", "대학생", "180"], ["익산", "36", "대학생", "20"]], page=2)
    selected = dataclasses.replace(selected, type_areas=tables._type_areas(overview, 3))

    result = supplied(selected, *({"rowIds": [f"P2:T1:R{row}"], "complexName": "익산", "housingType": name, "target": "대학생", "reserveCount": count}
                                  for row, name, count in ((2, "16", 180), (3, "36", 20))))

    assert {housing["name"]: housing["exclusiveArea"] for housing in result.sheet["housingTypes"]} == {"16": None, "36": 36.74}


# 인천석남 어울림을 줄인 표. 공급호수를 우선·일반 공급으로 나눴고, 대학생·청년의 일반 공급 28은 두 대상 행에 병합된 칸이다.
PRIORITY_GENERAL_TABLE = [
    ["단지명", "주택형", "공급대상", "공급호수", None], [None, None, None, "우선 공급", "일반 공급"],
    ["석남", "21A", "대학생", "5", "28"], [None, None, "청년", "23", None], [None, None, "주거급여 수급자", "3", "3"],
    [None, "26A", "청년", "5", "-"],
]


def seoknam(*targets, table=PRIORITY_GENERAL_TABLE, first_row=3, housing_type="21A", **values):
    return supplied(table_pages(table, page=3), *(
        {"rowIds": [f"P3:T1:R{first_row + offset}"], "complexName": "석남", "housingType": housing_type, "target": target,
         **values.get(target, {})} for offset, target in enumerate(targets)))


def test_recruitment_count_is_priority_plus_general_and_a_general_cell_shared_by_targets_is_one_shared_quota():
    selected = table_pages(PRIORITY_GENERAL_TABLE, page=3)
    items = [{"rowIds": [f"P3:T1:R{number}"], "complexName": "석남", "housingType": housing_type, "target": target}
             for number, housing_type, target in ((3, "21A", "대학생"), (4, "21A", "청년"), (5, "21A", "주거급여 수급자"),
                                                  (6, "26A", "청년"))]

    result = supplied(selected, *items)

    # 대학생 5 + 청년 23 + 함께 쓰는 일반 28 = 56은 나누지 않고 두 칸이 함께 쓰는 수량이다. 주거급여 3 + 3, '-'는 0이다.
    assert readable(result.sheet)["quotas"] == [("WINNER", 56, ["21A/대학생", "21A/청년"]),
                                                ("WINNER", 6, ["21A/주거급여 수급자"]), ("WINNER", 5, ["26A/청년"])]
    assert not [path for path in result.unresolved() if path.endswith(".winner")]


def test_targets_split_by_income_tier_share_their_one_count_row_as_one_shared_quota():
    # 임대조건표만 청년을 소득(×)·소득(○) 금액 구간으로 나눈다. 공급표의 청년 행(우선 23)은 두 구간 대상이 함께 쓴다.
    selected = table_pages(PRIORITY_GENERAL_TABLE, page=3)
    items = [{"rowIds": [f"P3:T1:R{number}"], "complexName": "석남", "housingType": "21A", "target": target, **condition}
             for number, target, condition in ((3, "대학생", {}), (4, "청년", {"applicationCondition": "소득(×)"}),
                                               (4, "청년", {"applicationCondition": "소득(○)"}), (5, "주거급여 수급자", {}))]

    result = supplied(selected, *items)

    assert [(item["label"], item["applicationCondition"]) for item in result.sheet["targets"]] == [
        ("대학생", None), ("청년", "소득(×)"), ("청년", "소득(○)"), ("주거급여 수급자", None)]
    assert readable(result.sheet)["quotas"] == [("WINNER", 56, ["21A/대학생", "21A/청년", "21A/청년"]),
                                                ("WINNER", 6, ["21A/주거급여 수급자"])]


def test_priority_and_general_columns_are_not_read_from_amount_or_reserve_headers():
    # 우선·일반 공급 아래 예비자·보증금 열은 모집수 칸이 아니다. 둘 다 있을 때만 모집수 칸으로 본다.
    for header in (["일반 공급 예비자", "우선 공급 예비자"], ["우선 공급 보증금", "일반 공급 보증금"], ["우선 공급", "비고"],
                   ["공급호수 우선순위", "공급호수 일반순위"]):
        table = tables.SupplyTable.of(1, 1, [["주택형", "공급대상", *header], ["21A", "청년", "5", "28"]], None, False)
        assert not {"priorityCount", "generalCount"} & table.columns.keys(), header


def test_supply_count_split_into_bare_priority_and_general_subheaders_is_the_recruitment_count():
    # 구리갈매 A-1BL 행복주택 공급표는 '공급호수' 아래 하위 머리글을 '우선'·'일반'으로만 적는다. 모집수는 둘의 합이다(13+20).
    table = [["공급형별", "공급대상", "공급호수", None, "세대당 계약면적(㎡)", None],
             [None, None, "우선", "일반", "주거전용", "기타공용"],
             ["46A-1", "신혼부부 한부모가족·기존거주자", "13", "20", "46.94", "33.3824"]]
    selected = table_pages(table, page=2)
    result = supplied(selected, {"rowIds": ["P2:T1:R3"], "housingType": "46A-1", "target": "신혼부부 한부모가족·기존거주자"})

    assert readable(result.sheet)["quotas"] == [("WINNER", 33, ["46A-1/신혼부부 한부모가족·기존거주자"])]


@pytest.mark.parametrize("change", ["target name", "unreadable cell"])
def test_target_counts_are_left_empty_when_a_target_or_a_cell_cannot_be_matched(change):
    # 대상과 수량 행을 하나씩 맞추지 못하거나 읽지 못한 칸이 있으면 대상별 수도, 공통 모집수도, 주택형 합계도 정하지 않는다.
    table = [list(row) for row in PRIORITY_GENERAL_TABLE[:5]]
    targets = ["대학생", "청년", "주거급여 수급자"]
    if change == "target name":
        targets[1] = "청년층"
    else:
        table[3][3] = "확인"
    assert seoknam(*targets, table=table).sheet["quotas"] == []


def test_target_counts_are_read_from_a_recruitment_total_column():
    table = [["단지명", "주택형", "공급대상", "모집호수"], ["석남", "21A", "대학생", "5"], [None, None, "청년", "23"],
             [None, None, "주거급여 수급자", "6"]]
    assert readable(seoknam("대학생", "청년", "주거급여 수급자", table=table, first_row=2).sheet)["quotas"] == [
        ("WINNER", 5, ["21A/대학생"]), ("WINNER", 23, ["21A/청년"]), ("WINNER", 6, ["21A/주거급여 수급자"])]


@pytest.mark.parametrize("header, cells, expected", [
    # 예비입주자 모집 공고: 입주자 열 없이 '금회 모집 예비자'만 적으면 예비자 수가 모집수다.
    (["주택형", "공급대상", "금회 모집 예비자"], ["26", "청년", "110"], own("26", "청년", 110, 110)),
    # '모집'이 없는 예비자 열은 이미 대기 중인 예비자일 수 있어 모집수로 보지 않는다.
    (["주택형", "공급대상", "예비자"], ["26", "청년", "110"], [("RESERVE", 110, ["26/청년"])]),
    # 다른 수량 열(당첨자)이 있는데 읽지 못하면 예비자 수만으로 모집수를 정하지 않는다.
    (["주택형", "공급대상", "당첨자 수", "금회 모집 예비자"], ["26", "청년", "", "110"], [("RESERVE", 110, ["26/청년"])]),
])
def test_reserve_count_is_the_recruitment_count_only_in_a_reserve_only_recruitment_table(header, cells, expected):
    result = dasan(table_pages([header, cells], page=1), {"rowIds": ["P1:T1:R2"], "housingType": "26", "target": "청년"})
    assert readable(result.sheet)["quotas"] == expected


def test_row_without_a_target_gets_its_recruitment_count_on_an_everyone_cell():
    # 모델이 대상을 빠뜨리고 대상 값도 내지 않은 행이다. 멤버 없는 수량을 만들면 추출 결과 전체를 읽지 못한다.
    result = supplied(table_pages([["단지명", "주택형", "모집호수"], ["Test", "49A", "10"]], page=2),
                      {"rowIds": ["P2:T1:R2"], "complexName": "Test", "housingType": "49A"})
    assert readable(result.sheet)["quotas"] == [("WINNER", 10, ["49A/전체"])]


@pytest.mark.parametrize("targets", [["대학생"], ["대학생", "청년층"]])
# 모델이 주택형을 원문 칸과 다르게 적어도(21A형) 같다.
@pytest.mark.parametrize("housing_type", ["21A", "21A형"])
def test_a_count_cell_merged_over_other_targets_does_not_confirm_one_targets_count(targets, housing_type):
    # 대학생 행에서 시작해 청년 행까지 병합된 일반 공급 28은 둘의 공통 수량이다. 코드가 대상별 수를 정하지 못했을 때
    # 모델이 대학생 몫으로 낸 5 + 28은 원문 칸 합과 같아도 확인된 값으로 보지 않는다.
    result = seoknam(*targets, housing_type=housing_type, **{"대학생": {"supplyHouseholdCount": 33}})

    own = [f"quotas[{at}].count" for at, quota in enumerate(readable(result.sheet)["quotas"])
           if quota[1] == 33 and len(quota[2]) == 1 and quota[2][0].endswith("/대학생")]
    assert set(own or ["cells[0].winner"]) <= result.unresolved()


def test_reserve_count_read_for_a_joined_quota_is_not_left_as_unconfirmed():
    table = [["단지명", "주택형", "공급대상", "당첨자 수", "예비자"], ["Test", "49A", "청년", "5", "56"],
             [None, "49B", "청년", "4", None], [None, "49C", "청년", "3", None]]
    result = supplied(table_pages(table, page=2), *(
        {"rowIds": [f"P2:T1:R{number}"], "complexName": "Test", "housingType": label, "target": "청년"}
        for number, label in ((2, "49A"), (3, "49B"), (4, "49C"))))

    joined = ["49A/청년", "49B/청년", "49C/청년"]
    assert readable(result.sheet)["quotas"] == [("WINNER", 12, joined), ("RESERVE", 56, joined)]
    assert result.sheet["unresolvedFields"] == []


def test_an_unconfirmed_value_of_each_joined_type_moves_once_to_the_joined_target():
    # 묶기 전 주택형마다 단 '원문에 없는 대상명' 미확인은 묶은 단위의 대상 하나로 한 번만 옮겨지고, 묶음 수량은 그대로다.
    table = [["단지명", "주택형", "공급대상", "당첨자 수", "예비자"], ["Test", "49A", "청년", "5", "56"],
             [None, "49B", "청년", "4", None], [None, "49C", "청년", "3", None]]
    result = supplied(table_pages(table, page=2), *(
        {"rowIds": [f"P2:T1:R{number}"], "complexName": "Test", "housingType": label, "target": "신혼부부"}
        for number, label in ((2, "49A"), (3, "49B"), (4, "49C"))))

    joined = ["49A/신혼부부", "49B/신혼부부", "49C/신혼부부"]
    assert readable(result.sheet)["quotas"] == [("WINNER", 12, joined), ("RESERVE", 56, joined)]
    assert result.sheet["unresolvedFields"] == [
        {"path": "targets[0].label", "reason": "추출한 값이 같은 의미의 원문 표 열에서 확인되지 않음"}]


def test_a_sheet_answer_with_split_columns_and_income_tiers_reaches_one_shared_quota():
    # 공급 단계 모델의 공급표 모양 답(우선·일반 열마다 수량 칸, 청년 소득 구간 둘)을 그대로 통과시킨다.
    targets = [{"key": "t1", "label": "대학생"}, {"key": "t2", "label": "청년", "applicationCondition": "소득(×)"},
               {"key": "t3", "label": "청년", "applicationCondition": "소득(○)"}, {"key": "t4", "label": "주거급여 수급자"}]
    answer = {"data": {"housingTypes": [{"key": "h1", "complexName": "석남", "name": "21A", "rowIds": ["P3:T1:R3"],
                                         "targets": ["t1", "t2", "t3", "t4"]}], "targets": targets, "quotas": [
        {"kind": "WINNER", "count": 5, "members": [["h1", "t1"]], "rowIds": ["P3:T1:R3"]},
        {"kind": "WINNER", "count": 28, "members": [["h1", "t1"], ["h1", "t2"], ["h1", "t3"]], "rowIds": ["P3:T1:R3"]},
        {"kind": "WINNER", "count": 23, "members": [["h1", "t2"], ["h1", "t3"]], "rowIds": ["P3:T1:R4"]},
        {"kind": "WINNER", "count": 3, "members": [["h1", "t4"]], "rowIds": ["P3:T1:R5"]},
        {"kind": "WINNER", "count": 3, "members": [["h1", "t4"]], "rowIds": ["P3:T1:R5"]}], "leaseTerms": []}}

    result = model_supply(table_pages(PRIORITY_GENERAL_TABLE, page=3), answer)

    # 청년 이름은 청년 행(R4)에서 확인되어 남고, 5 + 23 + 28 = 56은 대학생·청년 구간 둘이 함께 쓰는 수, 주거급여는 3 + 3이다.
    assert [target["label"] for target in result.sheet["targets"]] == ["대학생", "청년", "청년", "주거급여 수급자"]
    assert readable(result.sheet)["quotas"] == [("WINNER", 56, ["21A/대학생", "21A/청년", "21A/청년"]),
                                                ("WINNER", 6, ["21A/주거급여 수급자"])]
    # 표에는 있는데 이 답에 없는 26A 줄은 관리자에게 알린다.
    assert result.warnings == ["원본 3쪽 표의 모집 줄이 추출 결과에 없을 수 있음: 석남 26A 청년"]


def test_a_reserve_only_sheet_answer_takes_the_reserve_count_as_the_recruitment_count():
    # 예비입주자 모집 공고(15번 모양): 모델은 예비자 수만 답하고, '금회 모집 예비자'가 모집수로도 읽힌다.
    answer = {"data": {"housingTypes": [{"key": "h1", "complexName": "충북혁신", "name": "26", "rowIds": ["P3:T1:R2"],
                                         "targets": ["t1"]}], "targets": [{"key": "t1", "label": "청년"}],
                       "quotas": [{"kind": "RESERVE", "count": 110, "members": [["h1", "t1"]], "rowIds": ["P3:T1:R2"]}]}}

    result = model_supply(table_pages([["단지명", "주택형", "공급대상", "금회 모집 예비자"], ["충북혁신", "26", "청년", "110"]],
                                      page=3), answer)

    assert readable(result.sheet)["quotas"] == own("26", "청년", 110, 110)


@pytest.mark.parametrize("answered", ["WINNER", "RESERVE"])
def test_a_shared_count_of_a_reserve_only_table_is_both_the_recruitment_and_the_reserve_count(answered):
    # 양산사송 A-2 55B·55BH: 두 주택형이 함께 쓰는 예비자 칸을 모델이 한쪽 수로만 옮기면 다른 쪽이 비었다. 면적이 달라 한 단위로 묶이지
    # 않게 임대조건을 다르게 둔다.
    table = [["주택형", "공급대상", "주거전용", "금회 모집 예비자"], ["55B", "신혼부부", "55.91", "5"], ["55BH", "신혼부부", "55.96", None]]
    answer = {"data": {"housingTypes": [{"key": f"h{row}", "name": name, "rowIds": [f"P3:T1:R{row}"], "targets": ["t1"]}
                                        for row, name in ((2, "55B"), (3, "55BH"))], "targets": [{"key": "t1", "label": "신혼부부"}],
                       "leaseTerms": [{"members": [[f"h{row}", "t1"]], "monthlyRent": row, "rowIds": [f"P3:T1:R{row}"]} for row in (2, 3)],
                       "quotas": [{"kind": answered, "count": 5, "members": [["h2", "t1"], ["h3", "t1"]], "rowIds": ["P3:T1:R2"]}]}}

    result = model_supply(table_pages(table, page=3), answer)

    both = ["55B/신혼부부", "55BH/신혼부부"]
    assert sorted(readable(result.sheet)["quotas"]) == [("RESERVE", 5, both), ("WINNER", 5, both)]
    assert not {path for path in result.unresolved() if path.endswith((".winner", ".reserve"))}


def test_a_shared_count_outside_a_reserve_only_table_stays_the_kind_it_was_answered_as():
    # 입주자·예비자 열이 따로 있는 표에서는 모집수를 예비자 수로 베끼지 않는다.
    table = [["주택형", "공급대상", "주거전용", "입주자", "예비자"], ["55B", "신혼부부", "55.91", "5", None], ["55BH", "신혼부부", "55.96", None, None]]
    answer = {"data": {"housingTypes": [{"key": f"h{row}", "name": name, "rowIds": [f"P3:T1:R{row}"], "targets": ["t1"]}
                                        for row, name in ((2, "55B"), (3, "55BH"))], "targets": [{"key": "t1", "label": "신혼부부"}],
                       "leaseTerms": [{"members": [[f"h{row}", "t1"]], "monthlyRent": row, "rowIds": [f"P3:T1:R{row}"]} for row in (2, 3)],
                       "quotas": [{"kind": "WINNER", "count": 5, "members": [["h2", "t1"], ["h3", "t1"]], "rowIds": ["P3:T1:R2"]}]}}

    result = model_supply(table_pages(table, page=3), answer)

    assert [quota[:2] for quota in readable(result.sheet)["quotas"]] == [("WINNER", 5)]


def test_same_name_targets_without_different_conditions_do_not_share_a_count_row():
    # 금액 구간이 아닌 같은 이름 대상 둘(조건이 같거나 없음)은 어느 대상의 수인지 정할 수 없어 대상별 수를 정하지 않는다.
    selected = table_pages(PRIORITY_GENERAL_TABLE, page=3)
    items = [{"rowIds": [f"P3:T1:R{number}"], "complexName": "석남", "housingType": "21A", "target": target, **extra}
             for number, target, extra in ((3, "대학생", {}), (4, "청년", {"monthlyRent": 1}), (4, "청년", {"monthlyRent": 2}),
                                          (5, "주거급여 수급자", {}))]

    assert supplied(selected, *items).sheet["quotas"] == []


def test_units_with_the_same_name_are_told_apart_in_warnings_by_their_first_source_row():
    # 원문 칸은 다른 단지인데 모델이 두 행에 같은 단지명을 쓰면, 확인하지 못한 그 이름이 남아 같은 경고 문구가 두 번 나온다.
    selected = table_pages([["단지명", "주택형", "공급대상", "모집호수"], ["가단지", "26.37", "청년", "3"],
                            ["나단지", "26.37", "고령자", "4"]], page=2)

    def area_only_warnings(second_rows):
        supply = model_stage(selected, {"data": {"targets": [], "quotas": [], "leaseTerms": [], "housingTypes": [
            {"key": key, "complexName": "다단지", "name": "26.37", "rowIds": row_ids, "targets": []}
            for key, row_ids in (("h1", ["P2:T1:R2"]), ("h2", second_rows))]}})
        supply.tree["data"]["announcement"] = {}
        warnings = checks.review(supply.tree, supply.sheet, [1, 2], ["", ""], 0)
        return [warning for warning in warnings if "면적 숫자만" in warning]

    expected = ["다단지 26.37(원본 2쪽 표 1의 2행) 주택형 이름: 면적 숫자만 있음(26.37)",
                "다단지 26.37(원본 2쪽 표 1의 3행) 주택형 이름: 면적 숫자만 있음(26.37)"]
    assert area_only_warnings(["P2:T1:R3"]) == expected
    # 두 단위가 함께 가진 첫 행(면적을 물려준 위 행 등)은 그 단위만의 행이 있으면 자리로 쓰지 않는다.
    assert area_only_warnings(["P2:T1:R2", "P2:T1:R3"]) == expected


def several_tables_pages(*tables_):
    """여러 표(공급표·임대조건표)를 표 판독기로 읽은 입력."""
    rows = [row for table in tables_ for row in table.rows]
    return pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=sorted({table.page for table in tables_}),
        supply_row_ids=frozenset(row.id for row in rows), supply_row_text={row.id: row.text for row in rows},
        notice_text="body", notice_pages=[1], complex_candidates=[], table_structure_fallback=False,
        ambiguous_supply_tables=False, supply_row_values={row.id: row.values for row in rows},
        supply_row_subtypes={row.id: row.subtypes for row in rows if row.subtypes}, supply_tables=list(tables_))


# 인천논현4 1블록 창업지원주택 공급표. 25B/B1 (주거약자용) 행의 면적 칸은 25A/A1 행과 세로로 병합된 칸이다.
NONHYEON_SUPPLY = [
    ["공급 형별", "공급대상", "건설호수", "금회 모집호수", "세대당 계약면적(㎡)", None, None, None, None, "구조 및 난방"],
    [None, None, None, None, "주거 전용", "주거 공용", "그 밖의 공용면적", None, "합계", None],
    [None, None, None, None, None, None, "기타 공용", "주차장", None, None],
    ["25A/A1", "청년 창업인", "194", "49", "25.77", "11.96", "10.0029", "10.4914", "58.2243", "철근 콘크리트 / 지역난방"],
    ["25B/B1 (주거약자용)", "청년 창업인 중 주거약자", "20", "5", None, None, None, None, None, None],
    ["44A", "청년 창업인", "24", "1", "44.51", "20.6574", "17.2771", "18.1209", "100.5654", None],
]


@pytest.mark.parametrize("model_area", [{"exclusiveArea": 25.77, "commonArea": 11.96}, {}])
def test_type_row_under_a_merged_area_cell_has_the_area_of_the_row_above(model_area):
    # 모델이 25B/B1 행만 가리키면 그 행의 면적 칸은 비어 있어(병합) 25.77이 확인되지 않았다.
    selected = table_pages(NONHYEON_SUPPLY, page=4)
    rows = [{"rowIds": ["P4:T1:R4"], "housingType": "25A/A1", "target": "청년 창업인", "totalSupplyHouseholdCount": 49,
             "exclusiveArea": 25.77, "commonArea": 11.96, "constructedHouseholdCount": 194},
            {"rowIds": ["P4:T1:R5"], "housingType": "25B/B1 (주거약자용)", "target": "청년 창업인 중 주거약자",
             "totalSupplyHouseholdCount": 5, "constructedHouseholdCount": 20, **model_area},
            {"rowIds": ["P4:T1:R6"], "housingType": "44A", "target": "청년 창업인", "totalSupplyHouseholdCount": 1,
             "exclusiveArea": 44.51}]
    result = model_supply(selected, rows=rows)

    assert [(item["name"], item["exclusiveArea"], item["commonArea"]) for item in result.sheet["housingTypes"]] == [
        ("25A/A1", 25.77, 11.96), ("25B/B1 (주거약자용)", 25.77, 11.96 if model_area else None), ("44A", 44.51, None)]
    assert not [path for path in result.unresolved() if "Area" in path]
    # 윗행을 근거 행에 넣지 않아 윗행의 모집수(49)가 25B/B1의 수로 확인되지 않는다.
    assert [count for _, count, _ in readable(result.sheet)["quotas"]] == [49, 5, 1]


def test_merged_area_cell_is_not_inherited_from_a_row_of_another_complex():
    # 단지명 칸이 새로 시작하는 행은 다른 단지다. 그 행의 비어 있는 면적 칸을 윗단지 면적으로 채우지 않는다.
    cells = [["단지명", "주택형", "공급대상", "모집호수", "주거전용"],
             ["가단지", "26A", "청년", "10", "26.71"],
             ["나단지", "26A", "청년", "5", None]]

    values = tables.SupplyTable.of(4, 1, cells, None, False).rows[2].values

    assert "exclusiveArea" not in values


# 수원당수 2단지 공급표. 주택형 26B/C가 세부 타입 26B·26C를 묶고 면적 칸마다 그 순서대로 값을 '/'로 나눠 적는다.
DANGSU_SUPPLY = [
    ["단지", "공급 형별", "공급대상 (계층)", "건설 호수 (호)", "금회모집 호수", "세대당 계약면적(㎡)", None, None, None, None],
    [None, None, None, None, None, "주거 전용", "주거 공용", "그 밖의 공용면적", None, "합계"],
    [None, None, None, None, None, None, None, "기타공용", "주차장", None],
    ["수원 당수 2단지", "14", "대학생, 청년, 주거급여 수급자", "288", "68", "14.88", "8.6635", "1.6589", "6.7491", "31.9515"],
    [None, "26B/C", None, "142", "17", "26.70/ 26.71", "14.3445/ 13.9885", "2.9766/ 2.9777", "12.1104/ 12.1149",
     "56.1315/ 55.7911"],
]


@pytest.mark.parametrize("model_house_types", [
    [{"name": "26B", "exclusiveArea": 26.70, "commonArea": 14.3445}, {"name": "26C", "exclusiveArea": 26.71}], []])
def test_house_types_written_with_slashes_in_one_type_cell_take_their_areas_in_order(model_house_types):
    # 세부 타입 26C는 칸에 'C'로만 적혀 있고 면적 칸은 두 값을 함께 적어, 모델이 낸 세부 타입이 모두 미확인이었다.
    selected = table_pages(DANGSU_SUPPLY, page=4)
    rows = [{"rowIds": ["P4:T1:R5"], "complexName": "수원 당수 2단지", "housingType": "26B/C",
             "target": "대학생, 청년, 주거급여 수급자", "totalSupplyHouseholdCount": 17, "subtypes": model_house_types}]
    result = model_supply(selected, rows=rows)

    [housing_type] = result.sheet["housingTypes"]
    assert [(item["name"], item["exclusiveArea"], item["commonArea"]) for item in housing_type["houseTypes"]] == [
        ("26B", 26.70, 14.3445), ("26C", 26.71, 13.9885)]
    assert housing_type["exclusiveArea"] == 26.70
    assert not [path for path in result.unresolved() if "housingTypes" in path]


@pytest.mark.parametrize("model_area, confirmed", [(26.70, True), (26.71, False)])
def test_type_area_of_a_slash_area_cell_is_its_first_value(model_area, confirmed):
    selected = table_pages(DANGSU_SUPPLY, page=4)
    result = supplied(selected, {"rowIds": ["P4:T1:R5"], "complexName": "수원 당수 2단지", "housingType": "26B/C",
                                 "target": "대학생, 청년, 주거급여 수급자", "exclusiveArea": model_area})

    assert result.sheet["housingTypes"][0]["exclusiveArea"] == model_area
    assert ("housingTypes[0].exclusiveArea" in result.unresolved()) is not confirmed


@pytest.mark.parametrize("type_cell, area_cell", [("26B/C", "26.70"), ("26B/C", "26.70/ 26.71/ 26.72"), ("26B", "26.70/ 26.71")])
def test_slash_house_types_need_one_area_per_name(type_cell, area_cell):
    cells = [row[:] for row in DANGSU_SUPPLY]
    cells[4][1], cells[4][5] = type_cell, area_cell

    assert tables.SupplyTable.of(4, 1, cells, None, False).rows[4].subtypes == ()


# 수원당수 임대조건표. 공급표는 대상을 '대학생, 청년, 주거급여 수급자' 한 칸에 적고, 임대조건표는 소득 유무로 나눠 적는다.
DANGSU_RENT = [
    ["단지", "공급 형별", "공급대상(계층)", "임대조건", None, None, None, "전환가능 보증금 한도액(천원)"],
    [None, None, None, "임대보증금(천원)", None, None, "월임대료 (원)", None],
    [None, None, None, "계", "계약금", "잔금", None, None],
    ["수원당수 2단지", "14", "대학생, 청년(소득無)", "23,120", "1,000", "22,120", "102,110", "+ 8,000"],
    [None, None, "청년(소득有)", "24,480", None, "23,480", "108,120", "+ 9,000"],
    [None, None, "주거급여수급자", "37,200", None, "36,200", "164,300", "+ 19,000"],
]


def dangsu_targets(*targets):
    """수원당수 2단지 14형 공급표 행과 임대조건표 행을 함께 가리킨 대상들(이름, 신청 조건, 임대조건표 행 번호)."""
    selected = several_tables_pages(tables.SupplyTable.of(4, 1, DANGSU_SUPPLY[:4], None, False),
                                    tables.SupplyTable.of(5, 1, DANGSU_RENT, None, False))
    amounts = {4: (23120000, 102110), 5: (24480000, 108120), 6: (37200000, 164300)}
    return supplied(selected, *({"rowIds": ["P4:T1:R4", f"P5:T1:R{row}"], "complexName": "수원 당수 2단지",
                                 "housingType": "14", "target": label, "applicationCondition": condition,
                                 "rentalDeposit": amounts[row][0], "monthlyRent": amounts[row][1]}
                                for label, condition, row in targets))


@pytest.mark.parametrize("targets", [
    # 임대조건표 칸 그대로
    [("대학생, 청년(소득無)", None, 4), ("청년(소득有)", None, 5), ("주거급여수급자", None, 6)],
    # 공급 단계가 소득 구간을 이름 대신 신청 조건에 적은 모양(프롬프트: 같은 label, applicationCondition에 구간)
    [("대학생·청년", "소득無", 4), ("청년", "소득有", 5), ("주거급여수급자", None, 6)],
    [("대학생·청년(소득 없음)", "소득 없음", 4), ("청년(소득 있음)", "소득 있음", 5), ("주거급여 수급자", None, 6)],
])
def test_targets_listed_in_one_cell_or_split_by_income_in_the_rent_table_are_confirmed(targets):
    # 수원당수: 모델이 낸 이름이 원문 칸 '대학생, 청년(소득無)'과 쉼표·가운뎃점·소득 표기만 달라 모두 미확인이었다.
    # 확인한 이름은 원문 칸의 이름(소득 구분 포함)이라 소득 유무로 나뉜 두 대상이 이름으로도 갈린다.
    result = dangsu_targets(*targets)

    assert [target["label"] for target in result.sheet["targets"]][:2] == ["대학생, 청년(소득 없음)", "청년(소득 있음)"]
    assert result.sheet["targets"][2]["label"].replace(" ", "") == "주거급여수급자"
    assert not [path for path in result.unresolved() if path.endswith(".label")]


def test_a_name_split_from_a_listed_cell_is_not_an_income_split_targets_name():
    # 소득 유무로 보증금이 나뉘면 대상이 둘이다(사용자 결정). 가리킨 임대조건표 칸이 청년을 소득으로 나눴으면, 공급표 나열 칸
    # '대학생, 청년, 주거급여 수급자'에서 쪼갠 '청년'은 소득 구분 없는 이름의 근거가 아니다. 나뉘지 않은 '대학생'은 칸에 적힌 이름이다.
    result = dangsu_targets(("대학생", None, 4), ("청년", None, 5))

    unresolved = {target["label"] for at, target in enumerate(result.sheet["targets"]) if f"targets[{at}].label" in result.unresolved()}
    assert {target["label"] for target in result.sheet["targets"]} == {"대학생", "청년"}
    assert unresolved == {"청년"}


@pytest.mark.parametrize("label, condition", [
    ("취업준비생", None), ("청년(소득 있음)", None), ("대학생·청년", None), ("청년", "소득有"), ("대학생·청년", "소득 있음"),
])
def test_target_not_written_in_the_cited_cells_stays_unconfirmed(label, condition):
    # 원문에 없는 이름(취업준비생), 가리킨 행과 다른 소득 구분(이름이나 신청 조건), 쉼표로 나열한 이름을 이어 붙였지만 칸에 적힌
    # 소득 구분을 뺀 이름은 확인된 이름이 아니다.
    selected = several_tables_pages(tables.SupplyTable.of(5, 1, DANGSU_RENT, None, False))

    result = supplied(selected, {"rowIds": ["P5:T1:R4"], "complexName": "수원당수 2단지", "housingType": "14",
                                 "target": label, "applicationCondition": condition})

    assert [target["label"] for target in result.sheet["targets"]] == [label]
    assert "targets[0].label" in result.unresolved()


def cited_conditions(result):
    """근거 행이 달린 신청 조건: {(대상, 조건): 인용}. 관리자 화면은 근거가 없는 조건마다 공고문과 맞는지 묻는다."""
    targets = result.sheet["targets"]
    return {(targets[at]["label"], targets[at]["applicationCondition"]): item["quote"] for item in result.sheet["evidence"]
            for at in range(len(targets)) if item["path"] == f"targets[{at}].applicationCondition"}


# 통합공공임대: 소득 구간마다 한 줄이고 주택형과 공급대상 칸은 병합돼 있다.
INCOME_BANDS = [
    ["주택형", "공급대상", "소득구간", "임대보증금(원)", "월임대료(원)"],
    ["31A", "청년", "1구간", "12,920,000", "119,970"],
    [None, None, "2구간", "14,765,000", "137,110"],
    ["44A", "청년", "1구간", "18,200,000", "168,990"],
    [None, None, "2구간", "20,800,000", "193,130"],
]


def band_targets(*cells):
    """표의 행 번호와 모델이 적은 신청 조건. 금액은 그 행의 것이다."""
    amounts = {2: ("31A", 12920000, 119970), 3: ("31A", 14765000, 137110), 4: ("44A", 18200000, 168990), 5: ("44A", 20800000, 193130)}
    return supplied(table_pages(INCOME_BANDS, page=3), *(
        {"rowIds": [f"P3:T1:R{row}"], "housingType": amounts[row][0], "target": "청년", "applicationCondition": condition,
         "rentalDeposit": amounts[row][1], "monthlyRent": amounts[row][2]} for row, condition in cells))


def test_condition_written_on_the_amount_row_is_cited_once_for_all_housing_types():
    result = band_targets((2, "소득 1구간"), (3, "소득 2구간"), (4, "소득 1구간"), (5, "소득 2구간"))

    cited = cited_conditions(result)
    assert set(cited) == {("청년", "소득 1구간"), ("청년", "소득 2구간")}
    assert "1구간" in cited["청년", "소득 1구간"] and "2구간" in cited["청년", "소득 2구간"]


def test_condition_is_not_cited_when_any_housing_type_has_another_conditions_amount():
    # 44A의 1구간 금액을 2구간으로 적었다. 31A의 2구간이 맞아도 한 대상이라, 근거를 달면 틀린 44A를 아무도 확인하지 않는다.
    result = band_targets((2, "소득 1구간"), (3, "소득 2구간"), (4, "소득 2구간"))

    assert set(cited_conditions(result)) == {("청년", "소득 1구간")}


@pytest.mark.parametrize("condition, cited", [("소득有", True), ("소득 있음", True), ("소득(○)", True), ("소득無", False), ("65세 이상", False)])
def test_income_condition_is_cited_by_meaning_from_the_target_cell(condition, cited):
    assert bool(cited_conditions(dangsu_targets(("청년", condition, 5)))) is cited


@pytest.mark.parametrize("label, condition, deposit, rent, cited", [
    ("가군", "생계·의료급여수급자 등", 2603000, 51760, True), ("나군", "일반 등", 4431000, 82270, True),
    ("가군", "일반 등", 2603000, 51760, False), ("가군", "생계·의료급여수급자 등", 4431000, 82270, False),
])
def test_condition_in_the_amount_column_heading_is_cited_only_for_its_own_amounts(label, condition, deposit, rent, cited):
    # 전주평화 영구임대: 금액 열 머리글 하나에 대상 이름과 신청 조건을 함께 적었다.
    rows = [["모집 단지", "공급 형별 (㎡)", "가군(생계·의료급여수급자 등)", None, None, None, "나군(일반 등)", None, None, None],
            [None, None, "임대보증금(원)", None, None, "월 임대료 (원)", "임대보증금(원)", None, None, "월 임대료 (원)"],
            [None, None, "계", "계약금 (계약 시)", "잔금 (입주 시)", None, "계", "계약금 (계약 시)", "잔금 (입주 시)", None],
            ["전주평화 1단지", "26.37", "2,603,000", "130,150", "2,472,850", "51,760", "4,431,000", "221,550", "4,209,450", "82,270"]]
    selected = table_pages(rows, page=2)
    selected = dataclasses.replace(selected, supply_row_target_values={row.id: row.target_values for row in selected.supply_tables[0].rows})
    result = supplied(selected, {"rowIds": ["P2:T1:R4"], "complexName": "전주평화 1단지", "housingType": "26.37",
                                                  "target": label, "applicationCondition": condition, "rentalDeposit": deposit, "monthlyRent": rent})

    assert bool(cited_conditions(result)) is cited


@pytest.mark.parametrize("heading, condition, cited", [
    ("소득 50% 이하", "50% 이하", True), ("소득 50% 초과 ~ 소득 100% 이하", "50% 초과 ~ 100% 이하", True),
    # 머리글에 없는 말이 더 있으면 조건 전체가 확인된 것이 아니다.
    ("소득 50% 이하", "소득 50% 이하, 자산 3억 이하, 65세 이상 독거", False), ("소득 50% 이하", "소득 50% 이하, 자산 기준 충족", False),
    ("소득 50% 이하", "소득 50% 이하 및 무주택세대구성원으로 장애인", False),
    ("생계·의료급여 수급자 등", "65세 이상, 생계·의료급여 수급자 등", False), ("일반", "일반, 65세 이상", False),
])
def test_condition_is_cited_only_when_the_heading_writes_all_of_it(heading, condition, cited):
    rows = [["주택형", heading, None, "그 밖의 신청자", None],
            [None, "임대보증금(원)", "월임대료(원)", "임대보증금(원)", "월임대료(원)"],
            ["26A", "2,603,000", "51,760", "4,431,000", "82,270"]]
    selected = table_pages(rows, page=2)
    selected = dataclasses.replace(selected, supply_row_target_values={row.id: row.target_values for row in selected.supply_tables[0].rows})
    assert heading in selected.supply_row_target_values["P2:T1:R3"]
    result = supplied(selected, {"rowIds": ["P2:T1:R3"], "housingType": "26A", "target": "일반", "applicationCondition": condition,
                                 "rentalDeposit": 2603000, "monthlyRent": 51760})

    assert bool(cited_conditions(result)) is cited


def test_commas_inside_parentheses_do_not_split_a_target_name():
    # 영구임대 '가군(생계·의료급여 수급자, 국가유공자 등)'의 괄호 안 쉼표는 대상 나열이 아니다. 괄호 안 조각은 대상 이름이 아니다.
    rows = [["주택형", "공급대상", "모집호수"], ["26A", "가군(생계·의료급여 수급자, 국가유공자 등), 나군", "10"]]
    selected = table_pages(rows, page=2)

    def label(target):
        result = supplied(selected, {"rowIds": ["P2:T1:R2"], "housingType": "26A", "target": target})
        return None if "targets[0].label" in result.unresolved() else result.sheet["targets"][0]["label"]

    assert label("가군(생계·의료급여 수급자, 국가유공자 등)") == "가군(생계·의료급여 수급자, 국가유공자 등)"
    assert label("나군") == "나군"
    assert label("국가유공자 등)") is None


def test_count_of_a_listed_target_cell_is_not_multiplied_by_its_targets():
    # 수원당수 2단지 14형의 모집 68은 '대학생, 청년, 주거급여 수급자' 칸 하나의 수다. 대상 셋이 같은 행을 가리켜도 68은 한 번만 센다.
    selected = table_pages(DANGSU_SUPPLY[:4], page=4)
    result = supplied(selected, *({"rowIds": ["P4:T1:R4"], "complexName": "수원 당수 2단지", "housingType": "14",
                                   "target": label} for label in ("대학생", "청년", "주거급여 수급자")))

    assert result.sheet["housingTypes"][0]["exclusiveArea"] == 14.88
    assert sum(count for kind, count, _ in readable(result.sheet)["quotas"] if kind == "WINNER") == 68


# 인천논현 영구·국민임대 예비자 모집표(328번 공고 4쪽 표)의 머리글과 서창14단지 행을 표 판독기가 읽은 셀 그대로 옮겼다.
# 단지 칸은 글자마다 띄어 읽히고, 대상 칸이 소득 유무를 '(소득無)'로 적으며, 대상 행마다 전환 감액 줄 '(-)23,000'이 끼어 있다.
NONHYEON_RESERVE = [
    ["단 지", "공급 형별", "공급 대상", "대기 중인 예비 자수", "모집 예비 자수 (60)", "세대당 계약면적(㎡)", None, None, None, None,
     "임대조건", None, None, None, "전환가능 보증금 한도액 (천원)", "최대전환 시 임대조건", None, "최대 거주 기간 (년)"],
    [None, None, None, None, None, "주거 전용", "주거 공용", "그 밖의 공용면적", None, "합계", "임대보증금(천원)", None, None,
     "월 임대료 (원)", None, None, None, None],
    [None, None, None, None, None, None, None, "기타 공용", "주차장", None, "계", "계약 금 (5%)", "잔금 (95%)", None, None,
     "임대 보증금 (천원)", "월 임대료 (원)", None],
    ["서 창 14 단 지", "26A", "대학생· 청년 (소득無)", "16", "20", "26.8", "13.5268", "2.4296", "10.2734", "53.0298", "28,220",
     "1,411", "26,809", "131,690", "(+)14,000", "42,220", "61,690", "10"],
    [None, None, None, None, None, None, None, None, None, None, None, None, None, None, "(-)23,000", "5,220", "198,770", None],
    [None, None, "청년 (소득有)", None, None, None, None, None, None, None, "29,880", "1,494", "28,386", "139,440", "(+)15,000",
     "44,880", "64,440", None],
    [None, None, None, None, None, None, None, None, None, None, None, None, None, None, "(-)24,000", "5,880", "209,440", None],
]


@pytest.mark.parametrize("targets", [
    # 원문 그대로, 소득 표기를 맞춘 이름, 공급 단계 프롬프트대로 소득 구간을 신청 조건에 적은 이름
    [("대학생· 청년 (소득無)", None), ("청년 (소득有)", None)],
    [("대학생·청년(소득 없음)", None), ("청년(소득 있음)", None)],
    [("대학생·청년", "소득無"), ("청년", "소득有")],
    [("대학생· 청년", "소득 없음"), ("청년", "소득 있음")],
])
def test_income_marked_targets_of_one_table_keep_their_confirmed_name(targets):
    # 인천논현(328): 확인 뒤 '대학생·청년(소득 없음)'으로 바뀐 이름이 원문 대조에서 다시 지워졌고, 재추출에서는 모델이 소득 구간을
    # 신청 조건(소득無·소득有)에 적고 이름에서 빼 원문 칸 '대학생· 청년 (소득無)'과 맞지 않았다.
    selected = table_pages(NONHYEON_RESERVE, page=4)
    items = [{"rowIds": ["P4:T1:R4", "P4:T1:R5", "P4:T1:R6", "P4:T1:R7"], "complexName": "서 창 14 단 지",
              "housingType": "26A", "target": label, "applicationCondition": condition,
              "rentalDeposit": deposit, "monthlyRent": rent}
             for (label, condition), deposit, rent in zip(targets, (28220000, 29880000), (131690, 139440))]

    result = supplied(selected, *items, shared=[
        {"rowIndexes": [0, 1], "field": "reserveCount", "count": 20, "rowIds": ["P4:T1:R4"]}])

    assert [target["label"] for target in result.sheet["targets"]] == ["대학생·청년(소득 없음)", "청년(소득 있음)"]
    assert not [path for path in result.unresolved() if path.endswith(".label")]


def test_income_tier_in_the_condition_must_be_the_one_written_in_the_cited_cell():
    # 같은 이름에 다른 소득 구분을 붙인 대상(대학생·청년 소득有)은 원문에 없는 이름이다.
    result = supplied(table_pages(NONHYEON_RESERVE, page=4),
                      {"rowIds": ["P4:T1:R4", "P4:T1:R6"], "complexName": "서 창 14 단 지", "housingType": "26A",
                       "target": "대학생·청년", "applicationCondition": "소득有"})

    assert "targets[0].label" in result.unresolved()


@pytest.mark.parametrize("cell, expected", [
    ("서 창 14 단 지", "서창14단지"), ("논 현 4 단 지", "논현4단지"), ("수원 당수 1단지", "수원 당수 1단지"),
    ("A 1 블록", "A 1 블록"),
])
def test_complex_name_read_letter_by_letter_is_joined(cell, expected):
    # 좁은 단지 칸의 이름은 글자 사이 공백과 함께 읽힌다. 띄어 쓴 낱말은 그대로 둔다.
    cells = [row[:] for row in NONHYEON_RESERVE]
    cells[3][0] = cell
    selected = table_pages(cells, page=4)

    result = supplied(selected, {"rowIds": ["P4:T1:R4"], "complexName": cell, "housingType": "26A",
                                 "target": "대학생·청년(소득 없음)", "reserveCount": 20})

    assert result.sheet["housingTypes"][0]["complexName"] == expected
    assert [item["sourceComplexName"] for item in result.tree["data"]["complexes"]] == [expected]
    assert "housingTypes[0].complexName" not in result.unresolved()


# 학익 SK VIEW 재개발임대 공급표. 모집 열 없이 '공급 호수'가 이번 공고 모집수다.
HAGIK_SUPPLY = [
    ["주택유형", "주택형", "공급 호수", "호별 주택면적 (㎡)", None, None, None, None],
    [None, None, None, "주거전용", "주거공용", "그 밖의 공용면적", None, "계약면적"],
    [None, None, None, None, None, "기타공용", "주차장", None],
    ["국민임대 (재개발임대주택)", "38", "80", "38.9945", "13.6271", "1.2892", "22.6416", "76.5524"],
]


def test_supply_count_column_without_a_recruitment_column_is_the_recruitment_count():
    # 학익: '공급 호수' 열을 모집수 열로 읽지 못해 모델이 낸 모집수 80이 미확인이었다.
    result = supplied(table_pages(HAGIK_SUPPLY, page=1),
                      {"rowIds": ["P1:T1:R4"], "complexName": "", "housingType": "38", "target": "전체",
                       "supplyHouseholdCount": 80})

    assert readable(result.sheet)["quotas"] == [("WINNER", 80, ["38/전체"])]
    assert not [path for path in result.unresolved() if path.startswith("cells")]



def test_household_count_written_with_a_slash_is_not_confirmed_as_its_first_value():
    # 첫 값 규칙은 세부 타입 면적 칸만이다. 건설호수 '142/ 42'의 142는 확인된 건설호수가 아니다.
    cells = [row[:] for row in DANGSU_SUPPLY]
    cells[4][3] = "142/ 42"
    result = supplied(table_pages(cells, page=4),
                      {"rowIds": ["P4:T1:R5"], "complexName": "수원 당수 2단지", "housingType": "26B/C",
                       "target": "대학생, 청년, 주거급여 수급자", "constructedHouseholdCount": 142, "exclusiveArea": 26.70})

    assert "housingTypes[0].constructedHouseholdCount" in result.unresolved()
    assert result.sheet["housingTypes"][0]["exclusiveArea"] == 26.70


def test_income_tier_in_the_condition_prefers_the_income_marked_cell_over_a_whole_cell_of_the_same_name():
    # 공급표 대상 칸이 통째로 '청년'이고 임대조건표가 '청년(소득有)'이면, 소득有 구간 대상은 청년(소득 있음)이다.
    supply = tables.SupplyTable.of(4, 1, [["주택형", "공급대상", "모집호수"], ["14", "청년", "68"]], None, False)
    rent = tables.SupplyTable.of(5, 1, [["주택형", "공급대상", "임대보증금(천원)"], ["14", "청년(소득有)", "24,480"]], None, False)
    result = supplied(several_tables_pages(supply, rent),
                      {"rowIds": ["P4:T1:R2", "P5:T1:R2"], "housingType": "14", "target": "청년",
                       "applicationCondition": "소득有", "rentalDeposit": 24480000})

    assert [target["label"] for target in result.sheet["targets"]] == ["청년(소득 있음)"]


# 머리글(형별·전용·신청유형·보증금·임대료)을 읽지 못하는 공급표. 한 주택형이 일반·주거약자 두 줄이다.
UNREAD_HEADER_TABLE = [["지구", "형별", "전용", "신청유형", "공급호수", "보증금(천원)", "임대료(원)"],
                       ["세곡", "84", "84.95", "일반", "13", "418,080", "1,254,200"],
                       [None, None, None, "주거약자", "4", "418,080", "1,254,200"]]


def unread_header_supply():
    def row(number, target, count):
        return {"rowIds": ["P3:T1:R2", f"P3:T1:R{number}"], "complexName": "세곡", "housingType": "84", "exclusiveArea": 84.95,
                "target": target, "supplyHouseholdCount": count, "rentalDeposit": 418080000, "monthlyRent": 1254200}
    return supplied(table_pages(UNREAD_HEADER_TABLE, page=3), row(2, "일반", 13), row(3, "주거약자", 4))


def test_values_of_a_table_with_unread_headers_are_kept_and_marked_unresolved():
    # 값을 지우면 관리자가 모두 다시 적어야 했다. 맞는지 확인하지 못한 값이라 미확인 표시는 그대로 남아야 한다.
    result = unread_header_supply()

    [housing_type] = result.sheet["housingTypes"]
    assert (housing_type["complexName"], housing_type["name"], housing_type["exclusiveArea"]) == ("세곡", "84", 84.95)
    assert {(deposit, rent) for deposit, rent, _ in readable(result.sheet)["leaseTerms"]} == {(418080000, 1254200)}
    assert {"housingTypes[0].name", "housingTypes[0].exclusiveArea", "targets[0].label", "targets[1].label",
            "leaseTerms[0].rentalDeposit", "leaseTerms[0].monthlyRent"} <= result.unresolved()


def test_targets_whose_names_are_not_confirmed_are_not_added_into_one():
    # 두 이름을 모두 지우면 이름 없는 대상 하나가 되어 모집수가 17로 더해졌다(세곡 84 = 일반 13 + 주거약자 4).
    quotas = readable(unread_header_supply().sheet)["quotas"]

    assert quotas == [("WINNER", 13, ["84/일반"]), ("WINNER", 4, ["84/주거약자"])]


def test_unconfirmed_unit_count_that_disagrees_with_confirmed_target_counts_is_left_empty():
    # 확인한 대상 모집수 3 + 4와 다른 모델의 주택형 모집수 20을 함께 두면 원문에 없는 나머지 13이 생긴다.
    table = [["단지명", "주택형", "공급대상", "당첨자 수"], ["Test", "26A", "청년", "3"], [None, None, "고령자", "4"]]
    result = supplied(table_pages(table), *(
        {"rowIds": [f"P5:T1:R{number}"], "complexName": "Test", "housingType": "26A", "target": target,
         "supplyHouseholdCount": count, "totalSupplyHouseholdCount": 20}
        for number, target, count in ((2, "청년", 3), (3, "고령자", 4))))

    assert readable(result.sheet)["quotas"] == [("WINNER", 3, ["26A/청년"]), ("WINNER", 4, ["26A/고령자"])]


@pytest.mark.parametrize(("supply_names", "notice_names", "expected"), [
    # 단지 열이 없는 단일 단지 공고: 모델이 제목에서 옮긴 이름 하나는 비워 서버가 공고 단지로 채운다.
    (("행복주택", "행복주택"), ("서울강일 1단지",), ["", ""]),
    # 이름이 둘 이상이거나 공고 단지가 여럿이면 어느 단지인지 가릴 유일한 정보라 남긴다.
    (("가건물", "나건물"), ("서울강일 1단지",), ["가건물", "나건물"]),
    (("행복주택", "행복주택"), ("서울강일 1단지", "서울강일 2단지"), ["행복주택", "행복주택"]),
    # 주택형 표기를 단지명으로 잘못 옮겼거나 일부 주택형에서 빠뜨려도 단지 하나다.
    (("26A", "36A"), ("서울강일 1단지",), ["", ""]),
    (("행복주택", None), ("서울강일 1단지",), ["", ""]),
])
def test_an_unconfirmed_complex_name_is_blanked_only_when_the_notice_has_one_complex(supply_names, notice_names, expected):
    table = [["주택형", "공급대상", "모집호수"], ["26A", "청년", "3"], ["36A", "청년", "4"]]
    supply = model_stage(table_pages(table), sheet_answer({"data": {"rows": [
        {"rowIds": [f"P5:T1:R{number}"], "complexName": name, "housingType": housing_type, "target": "청년"}
        for number, name, housing_type in ((2, supply_names[0], "26A"), (3, supply_names[1], "36A"))]}}))
    notice = {"data": {"announcement": {}, "receptionPlaces": [], "schedules": [], "unresolvedFields": [],
                       "complexes": [{"sourceComplexName": name} for name in notice_names]},
              "notApplicable": [], "evidence": []}

    merge.merge(supply.tree, supply.sheet, notice)

    assert [unit.complex_name for unit in supply.sheet.units] == expected


@pytest.mark.parametrize("written", ["신혼부부", ""])
def test_a_row_given_another_targets_name_keeps_its_own_count_and_amount(written):
    # 신혼부부 행(이나 대상 칸이 빈 행)에 모델이 청년을 쓰면 확인된 청년과 같은 칸이 되어 모집수가 12로 더해지고 보증금 2000이 사라진다.
    table = [["단지명", "주택형", "공급대상", "당첨자 수", "임대보증금(원)"], ["Test", "26A", "청년", "5", "1000"],
             ["Test", "26A", written, "7", "2000"]]
    result = supplied(table_pages(table), *(
        {"rowIds": [f"P5:T1:R{number}"], "complexName": "Test", "housingType": "26A", "target": "청년",
         "supplyHouseholdCount": count, "rentalDeposit": deposit} for number, count, deposit in ((2, 5, 1000), (3, 7, 2000))))

    sheet = readable(result.sheet)
    assert sheet["quotas"] == [("WINNER", 5, ["26A/청년"]), ("WINNER", 7, ["26A/"])]
    assert sheet["leaseTerms"] == [(1000, None, ["26A/청년"]), (2000, None, ["26A/"])]
    assert "targets[1].label" in result.unresolved()


def shared_count_supply(table, *quotas):
    """한 주택형의 대상 셋 가운데 앞 둘이 수량 하나를 함께 쓴다는 모델 답."""
    names = ["청년", "신혼부부", "고령자"]
    return model_supply(table_pages(table), {"data": {
        "housingTypes": [{"key": "h1", "complexName": "Test", "name": "26A", "rowIds": ["P5:T1:R2"], "targets": ["t0", "t1", "t2"]}],
        "targets": [{"key": f"t{at}", "label": name} for at, name in enumerate(names)], "leaseTerms": [],
        "quotas": [{"kind": "WINNER", "count": count, "members": [["h1", f"t{at}"] for at in members] or [["h1"]],
                    "rowIds": ["P5:T1:R2"]} for count, members in quotas]}})


@pytest.mark.parametrize("count", [28, 40])
def test_an_unconfirmed_shared_count_does_not_change_the_confirmed_housing_type_count(count):
    # 28을 두면 원문에 없는 나머지 2가 생기고, 40을 두면 확인한 30이 버려진다.
    table = [["단지명", "주택형", "공급대상", "모집호수"], ["Test", "26A", "청년", "30"],
             ["Test", "26A", "신혼부부", None], ["Test", "26A", "고령자", None]]
    result = shared_count_supply(table, (30, ()), (count, (0, 1)))

    assert readable(result.sheet)["quotas"] == [("WINNER", 30, ["26A/청년", "26A/신혼부부", "26A/고령자"])]
    assert {"cells[0].winner", "cells[1].winner"} <= result.unresolved()


def test_an_unconfirmed_shared_count_is_marked_on_the_count_itself():
    # 화면은 함께 쓰는 수의 미확인을 quotas[n].count에서만 찾는다. 칸에만 달면 확인하지 못한 수가 확인된 값처럼 골라진다.
    table = [["단지명", "주택형", "공급대상", "세대"], ["Test", "26A", "청년", "28"],
             ["Test", "26A", "신혼부부", None], ["Test", "26A", "고령자", None]]
    result = shared_count_supply(table, (28, (0, 1)))

    assert readable(result.sheet)["quotas"] == [("WINNER", 28, ["26A/청년", "26A/신혼부부"])]
    assert "quotas[0].count" in result.unresolved()


def test_recruitment_counts_that_add_the_reserves_are_left_empty_when_shared_or_summed():
    # 모집수에 예비자를 넣지 않는다(사용자 결정). 공통 수량 70 = 14 + 56, 주택타입 행 합 45 = (10 + 5) + (20 + 10).
    table = [["단지명", "주택형", "공급대상", "모집호수 계", "당첨자 수", "예비자 수"], ["Test", "26A", "청년", "70", "14", "56"],
             ["Test", "26A", "신혼부부", None, None, None], ["Test", "26A", "고령자", "9", "3", "6"]]
    shared = shared_count_supply(table, (70, (0, 1)))
    assert shared.sheet["quotas"] == [] and {"cells[0].winner", "cells[1].winner"} <= shared.unresolved()

    table = [["주택형", "주택 타입", "공급대상", "당첨자", "예비자", "주거 전용"], ["84", "84A", "일반", "10", "20", "84.95"],
             [None, "84B", None, "5", "10", "84.96"]]
    summed = supplied(table_pages(table), {"rowIds": ["P5:T1:R2", "P5:T1:R3"], "housingType": "84", "target": "일반",
                                           "supplyHouseholdCount": 45, "totalSupplyHouseholdCount": 45, "reserveCount": 30})
    assert readable(summed.sheet)["quotas"] == [("RESERVE", 30, ["84/일반"])]
    assert "cells[0].winner" in summed.unresolved()


@pytest.mark.parametrize("cells, number", [
    ([["Test", "84", "주거약자용", "13"]], 2),
    # 둘째 행의 대상 칸은 위 행에서 병합돼 내려온다.
    ([["Test", "84", "주거약자", "13"], [None, "59", None, "4"]], 3),
])
def test_a_target_name_written_in_an_unread_column_is_kept_and_unresolved(cells, number):
    # '전체'로 바꾸고 미확인을 지우면 대상이 틀린 공급표가 확인 없이 공개될 수 있다.
    table = [["단지명", "주택형", "신청유형", "모집호수"], *cells]
    result = supplied(table_pages(table), {"rowIds": [f"P5:T1:R{number}"], "complexName": "Test",
                                           "housingType": cells[number - 2][1], "target": "주거약자"})

    assert [target["label"] for target in result.sheet["targets"]] == ["주거약자"]
    assert "targets[0].label" in result.unresolved()


def test_types_sharing_a_count_keep_it_when_their_names_were_copied_as_complex_names():
    table = [["주택형", "전용 넓이", "공급대상", "당첨자 수", "예비자 수"], ["49A", "49.1", "청년", "5", "56"],
             ["49B", "49.2", None, "4", None]]
    result = supplied(table_pages(table), *(
        {"rowIds": [f"P5:T1:R{number}"], "complexName": name, "housingType": name, "target": "청년", "exclusiveArea": area}
        for number, name, area in ((2, "49A", 49.1), (3, "49B", 77.7))))

    assert [(kind, count) for kind, count, _ in readable(result.sheet)["quotas"]] == [("WINNER", 9), ("RESERVE", 56)]
    assert [item["complexName"] for item in result.sheet["housingTypes"]] == ["", ""]
    # 면적 머리글을 읽지 못해 확인하지 못한 면적도 미확인으로 남는다.
    assert [item["exclusiveArea"] for item in result.sheet["housingTypes"]] == [49.1, 77.7]
    assert {"housingTypes[0].exclusiveArea", "housingTypes[1].exclusiveArea"} <= result.unresolved()


def merged_with_one_complex(table, *rows, complex_name="서울강일 1단지"):
    """본문 단계가 단지 하나를 읽은 공고로 합친 결과의 주택형별 단지명."""
    supply = model_stage(table_pages(table), sheet_answer({"data": {"rows": list(rows)}}))
    notice = {"data": {"announcement": {}, "receptionPlaces": [], "schedules": [], "unresolvedFields": [],
                       "complexes": [{"sourceComplexName": complex_name}]}, "notApplicable": [], "evidence": []}
    merge.merge(supply.tree, supply.sheet, notice)
    return [item["complexName"] for item in supply.sheet.emit(None)["housingTypes"]]


def test_two_building_names_are_kept_when_their_types_share_a_count():
    table = [["주택형", "공급대상", "당첨자 수", "예비자 수"], ["49A", "청년", "5", "56"], ["49B", None, "4", None]]
    names = merged_with_one_complex(table, *(
        {"rowIds": [f"P5:T1:R{number}"], "complexName": building, "housingType": name, "target": "청년"}
        for number, building, name in ((2, "가건물", "49A"), (3, "나건물", "49B"))))

    assert names == ["가건물", "나건물"]


def test_a_complex_name_read_from_the_table_is_not_blanked_because_one_row_was_misnamed():
    table = [["단지명", "주택형", "공급대상", "모집호수"], ["A단지", "26A", "청년", "3"], ["A단지", "26A", "고령자", "4"]]
    names = merged_with_one_complex(table, *(
        {"rowIds": [f"P5:T1:R{number}"], "complexName": name, "housingType": "26A", "target": target}
        for number, name, target in ((2, "A단지", "청년"), (3, "행복주택", "고령자"))), complex_name="A단지")

    assert set(names) == {"A단지"}


@pytest.mark.parametrize("target", ["전체", "일반"])
def test_a_remark_that_happens_to_contain_the_name_is_not_a_target_cell(target):
    # 대상 구분이 없는 LH 표다. 비고 글에 걸려 미확인이 남으면 공개가 보류된다.
    table = [["단지명", "주택형", "모집호수", "비고"], ["Test", "26A", "3", "단지 전체 금연, 일반 쓰레기 분리"]]
    result = supplied(table_pages(table), {"rowIds": ["P5:T1:R2"], "complexName": "Test", "housingType": "26A", "target": target})

    assert [item["label"] for item in result.sheet["targets"]] == ["전체"]
    assert "targets[0].label" not in result.unresolved()


def test_an_unconfirmed_count_shared_across_types_is_not_added_to_their_confirmed_counts():
    table = [["단지명", "주택형", "공급대상", "모집호수"], ["Test", "26A", "청년", "30"], ["Test", "36A", "청년", "20"]]
    result = model_supply(table_pages(table), {"data": {
        "housingTypes": [{"key": key, "complexName": "Test", "name": name, "rowIds": [row], "targets": ["t1"]}
                         for key, name, row in (("h1", "26A", "P5:T1:R2"), ("h2", "36A", "P5:T1:R3"))],
        "targets": [{"key": "t1", "label": "청년"}], "leaseTerms": [],
        "quotas": [{"kind": "WINNER", "count": 40, "members": [["h1", "t1"], ["h2", "t1"]], "rowIds": ["P5:T1:R2"]},
                   {"kind": "WINNER", "count": 30, "members": [["h1"]], "rowIds": ["P5:T1:R2"]},
                   {"kind": "WINNER", "count": 20, "members": [["h2"]], "rowIds": ["P5:T1:R3"]}]}})

    assert sorted(quota["count"] for quota in result.sheet["quotas"]) == [20, 30]
    assert {path for path in result.unresolved() if path.endswith((".winner", ".count"))}


# 마포구 공동체주택: 동마다 표가 따로 있고 표에는 호수만 있다. 동은 표 위 글에 있고 501호는 두 동에 모두 있다.
_WING_HEADER = [["호 수", "전용 면적", "소득 50%이하", None, "소득 50%초과 ~ 70%이하", None],
                [None, None, "임대보증금 (원)", "월임대료(원)", "임대보증금 (원)", "월임대료(원)"]]


def wing_pages(declared_total):
    first = tables.SupplyTable.of(2, 1, [*_WING_HEADER, ["501", "46.01", "43,000,000", "443,100", "71,670,000", "738,500"]], None, False)
    second = tables.SupplyTable.of(2, 2, [*_WING_HEADER, ["501 (청년)", "29.94", "30,230,000", "311,500", "50,400,000", "519,400"]], None, False)
    rows = [*first.rows, *second.rows]
    above = {row.id: "○ 가동(1세대)" for row in first.rows} | {row.id: "○ 가동(1세대)\n501\n○ 나동(1세대)" for row in second.rows}
    return pages.PromptPages(
        rental_rows=0, supply_text="table", supply_pages=[2], supply_row_ids=frozenset(row.id for row in rows),
        supply_row_text={row.id: row.text for row in rows}, notice_text="body", notice_pages=[1],
        complex_candidates=[], table_structure_fallback=False, ambiguous_supply_tables=False,
        supply_row_values={row.id: row.values for row in rows}, supply_tables=[first, second],
        supply_row_target_values={row.id: row.target_values for row in rows if row.target_values},
        supply_row_headings=above, declared_total=declared_total)


def wing_answer():
    bands = ["소득 50% 이하", "소득 50% 초과 ~ 70% 이하"]
    return {"data": {
        "housingTypes": [{"key": "h1", "name": "가동 501", "exclusiveArea": 46.01, "rowIds": ["P2:T1:R3"], "targets": ["t1", "t2"]},
                         {"key": "h2", "name": "나동 501", "exclusiveArea": 29.94, "rowIds": ["P2:T2:R3"], "targets": ["t3", "t4"]}],
        "targets": [{"key": f"t{at + 1}", "label": "전체" if at < 2 else "청년", "applicationCondition": bands[at % 2]} for at in range(4)],
        "quotas": [{"kind": "WINNER", "count": 1, "members": [["h1", "t1"], ["h1", "t2"]], "rowIds": ["P2:T1:R3"]},
                   {"kind": "WINNER", "count": 1, "members": [["h2", "t3"], ["h2", "t4"]], "rowIds": ["P2:T2:R3"]}],
        "leaseTerms": [{"members": [["h1", "t1"]], "rentalDeposit": 43000000, "monthlyRent": 443100, "rowIds": ["P2:T1:R3"]},
                       {"members": [["h1", "t2"]], "rentalDeposit": 71670000, "monthlyRent": 738500, "rowIds": ["P2:T1:R3"]},
                       {"members": [["h2", "t3"]], "rentalDeposit": 30230000, "monthlyRent": 311500, "rowIds": ["P2:T2:R3"]},
                       {"members": [["h2", "t4"]], "rentalDeposit": 50400000, "monthlyRent": 519400, "rowIds": ["P2:T2:R3"]}]}}


def unresolved_names(result):
    return {field["path"].rsplit(".", 1)[-1] for field in result.sheet["unresolvedFields"]}


def test_same_home_number_in_two_wings_stays_two_homes_confirmed_by_the_titles_and_the_stated_total():
    result = model_supply(wing_pages(declared_total=2), wing_answer())

    assert [housing_type["name"] for housing_type in result.sheet["housingTypes"]] == ["가동 501", "나동 501"]
    # 단지명은 표에 없어 미확인이다. 이름·모집수·금액·대상은 모두 확인됐다.
    assert unresolved_names(result) == {"complexName"}


@pytest.mark.parametrize("declared_total", [None, 6])
def test_one_household_per_home_stays_unconfirmed_unless_the_stated_total_matches(declared_total):
    result = model_supply(wing_pages(declared_total), wing_answer())

    assert [quota["count"] for quota in result.sheet["quotas"]] == [1, 1]
    assert unresolved_names(result) == {"complexName", "count"}


def test_applicant_named_by_a_count_column_keeps_its_name_when_it_is_the_only_one_recruited():
    # SH 영구임대 대치1: 모집호수를 일반·무장애 고령자 열로 나눈 표에서 일반만 뽑는 줄은 '전체'가 아니라 일반이다.
    table = tables.SupplyTable.of(2, 1, [
        ["단지", "주택형", "예비입주자 모집호수", None, "수급자 등", None, "일반 등", None],
        [None, None, "일반", "무장애 고령자", "임대보증금(원)", "월임대료(원)", "임대보증금(원)", "월임대료(원)"],
        ["대치1", "25", "150", "-", "1,810,000", "44,300", "4,430,000", "84,200"]], None, False)
    selected = dataclasses.replace(table_pages([["단지"]]), supply_row_ids=frozenset(row.id for row in table.rows),
                                   supply_row_text={row.id: row.text for row in table.rows}, supply_tables=[table],
                                   supply_row_values={row.id: row.values for row in table.rows},
                                   supply_row_target_values={row.id: row.target_values for row in table.rows if row.target_values})
    row = ["P2:T1:R3"]

    result = model_supply(selected, {"data": {
        "housingTypes": [{"key": "h1", "complexName": "대치1", "name": "25", "rowIds": row, "targets": ["t1", "t2"]}],
        "targets": [{"key": "t1", "label": "일반", "applicationCondition": "수급자 등"},
                    {"key": "t2", "label": "일반", "applicationCondition": "일반 등"}],
        "quotas": [{"kind": "RESERVE", "count": 150, "members": [["h1", "t1"], ["h1", "t2"]], "rowIds": row}],
        "leaseTerms": [{"members": [["h1", "t1"]], "rentalDeposit": 1810000, "monthlyRent": 44300, "rowIds": row},
                       {"members": [["h1", "t2"]], "rentalDeposit": 4430000, "monthlyRent": 84200, "rowIds": row}]}})

    assert [target["label"] for target in result.sheet["targets"]] == ["일반", "일반"]


def test_home_named_after_the_wing_of_the_other_table_is_not_confirmed():
    answer = wing_answer()
    answer["data"]["housingTypes"][1]["name"] = "가동 501"
    answer["data"]["housingTypes"][0]["name"] = "나동 501"

    result = model_supply(wing_pages(declared_total=2), answer)

    assert "name" in unresolved_names(result)


def split_pages(cells, declared_total=None):
    """표 하나짜리 입력. 대상별 묶음(target_values)까지 prompt_pages처럼 싣는다."""
    table = tables.SupplyTable.of(2, 1, cells, None, False)
    return dataclasses.replace(table_pages(cells, page=2), supply_tables=[table], declared_total=declared_total,
                               supply_row_target_values={row.id: row.target_values for row in table.rows if row.target_values})


def split_answer(row, name, counts, **values):
    """counts는 (수량 종류, 대상, 수). 대상마다 수 하나씩 낸 모델 답이다."""
    labels = list(dict.fromkeys(label for _, label, _ in counts))
    return {"data": {
        "housingTypes": [{"key": "h1", "complexName": "가람", "name": name, "rowIds": [row],
                          "targets": [f"t{at}" for at in range(len(labels))]}],
        "targets": [{"key": f"t{at}", "label": label, **values.get("condition", {})} for at, label in enumerate(labels)],
        "quotas": [{"kind": kind, "count": count, "members": [["h1", f"t{labels.index(label)}"]], "rowIds": [row]}
                   for kind, label, count in counts],
        "leaseTerms": [{"members": [["h1", f"t{labels.index(label)}"]], "rentalDeposit": deposit, "monthlyRent": rent, "rowIds": [row]}
                       for label, deposit, rent in values.get("lease", ())]}}


def counts_by_label(result):
    labels = {target["key"]: target["label"] for target in result.sheet["targets"]}
    return {(quota["kind"], *(labels[member["target"]] for member in quota["members"])): quota["count"] for quota in result.sheet["quotas"]}


@pytest.mark.parametrize("header, sub_headers, cells", [
    ("모집호수", ["신혼부부", "청년"], ["6", "2"]),
    ("모집세대수", ["신혼부부", "청년"], ["6", "2"]),
    ("모집호수", ["계", "신혼부부", "청년"], ["8", "6", "2"]),
    ("공급호수", ["계", "신혼부부", "청년"], ["8", "6", "2"]),
])
def test_each_applicant_keeps_the_count_of_its_own_column(header, sub_headers, cells):
    selected = split_pages([["단지명", "주택형", header, *[None] * (len(cells) - 1)], [None, None, *sub_headers], ["가람", "26A", *cells]])

    result = model_supply(selected, split_answer("P2:T1:R3", "26A", [("WINNER", "신혼부부", 6), ("WINNER", "청년", 2)]))

    assert counts_by_label(result) == {("WINNER", "신혼부부"): 6, ("WINNER", "청년"): 2}
    assert unresolved_names(result) <= {"reserve"}


@pytest.mark.parametrize("header_rows, cells, counts", [
    # 부산모라 1블록·대구연호 A-2BL 통합공공임대: 우선공급 아래가 공급대상이고 일반공급·주거약자는 대상 하나씩이다. '철거민 등'의 1은
    # 우선공급 합계가 아니다.
    ([["단지명", "주택형", "계", "우선공급", None, None, "일반 공급", "주거 약자"], [None, None, None, "철거민 등", "국가 유공자 등", "청년", None, None],
      [None, None, None, "", "(*1)", "(*6)", "(*8)", ""]],
     ["45", "1", "3", "5", "36", "-"], {"철거민 등": 1, "국가유공자 등": 3, "청년": 5, "일반공급": 36}),
    ([["단지명", "주택형", "우선공급", None, None, "일반 공급"], [None, None, "계", "철거민 등", "청년", None]],
     ["6", "1", "5", "18"], {"철거민 등": 1, "청년": 5, "일반공급": 18}),
    # 익산부송 분양전환: 수량 머리글이 세 단이다. 모델은 일반공급을 '일반'으로도 적는다.
    ([["단지명", "주택형", "공급세대수", None, None, None, None, "최고 층수"], [None, None, "계", "금회공급", None, None, None, None],
      [None, None, None, "특별공급", None, None, "일반 공급", None],
      [None, None, None, "기관 추천\u2027국 가유공자", "다자녀 가 구", "신혼 부부", None, None]],
     ["41", "16", "8", "8", "9", "20"], {"기관추천\u2027국가유공자": 16, "다자녀가구": 8, "신혼부부": 8, "일반": 9}),
])
def test_applicants_under_a_two_level_count_header_keep_their_own_counts(header_rows, cells, counts):
    selected = split_pages([*header_rows, ["가람", "26A", *cells]])

    result = model_supply(selected, split_answer(f"P2:T1:R{len(header_rows) + 1}", "26A",
                                                 [("WINNER", label, count) for label, count in counts.items()]))

    assert counts_by_label(result) == {("WINNER", label.replace("\u2027", "·")): count for label, count in counts.items()}
    assert unresolved_names(result) <= {"reserve"}

    # 옆 대상의 수를 옮긴 답은 확인된 값이 되지 않는다.
    first, second = list(counts)[:2]
    wrong = model_supply(selected, split_answer(f"P2:T1:R{len(header_rows) + 1}", "26A", [("WINNER", first, counts[second])]))
    assert unresolved_names(wrong) & {"winner", "count"}


def test_applicants_under_entrant_and_reserve_headers_keep_both_counts():
    # 전주동서학 일자리연계형: 공급호수 > 입주자 | 예비자 > 계 | 일자리 연계형 | 주거약자용
    selected = split_pages([["단지명", "주택형", "공급호수", *[None] * 5, "주차 대수", "입주 예정"],
                            [None, None, "입주자", None, None, "예비자", None, None, None, None],
                            [None, None, *["계", "일자리 연계형", "주 거 약자용"] * 2, None, None],
                            ["가람", "31A", "16", "11", "5", "9", "6", "3", "69대", "27.08"]])
    counts = [("WINNER", "일자리 연계형", 11), ("RESERVE", "일자리 연계형", 6), ("WINNER", "주거약자용", 5), ("RESERVE", "주거약자용", 3)]

    result = model_supply(selected, split_answer("P2:T1:R4", "31A", counts))

    assert counts_by_label(result) == {(kind, label): count for kind, label, count in counts}
    assert unresolved_names(result) == set()
    swapped = model_supply(selected, split_answer("P2:T1:R4", "31A", [("WINNER", "일자리 연계형", 6), ("RESERVE", "일자리 연계형", 11)]))
    assert unresolved_names(swapped) & {"winner", "count"}


@pytest.mark.parametrize("sub_headers", [["1순위", "2순위"], ["임대보증금", "월임대료"], ["50㎡ 미만", "50㎡ 이상"]])
def test_priority_supply_divided_by_something_else_is_not_divided_by_applicant(sub_headers):
    table = tables.SupplyTable.of(2, 1, [["단지명", "주택형", "우선공급", None, "일반공급"], [None, None, *sub_headers, None],
                                         ["가람", "26A", "3", "5", "7"]], None, False)

    assert not any(row.target_values for row in table.rows)


@pytest.mark.parametrize("header_rows, cells, counts", [
    # 대상 아래가 우선·일반이나 입주자·예비자로 한 층 더 나뉜 표: 첫 하위 열 하나는 그 대상의 모집수가 아니다.
    ([["단지명", "주택형", "모집호수", None, None, None], [None, None, "청년", None, "신혼부부", None],
      [None, None, "우선", "일반", "우선", "일반"]], ["3", "5", "2", "4"], (3, 2)),
    ([["단지명", "주택형", "모집호수", *[None] * 5], [None, None, "청년", None, None, "신혼부부", None, None],
      [None, None, "계", "입주자", "예비자", "계", "입주자", "예비자"]], ["8", "3", "5", "6", "2", "4"], (8, 6)),
    # '-'인 대상 칸 대신 계를 그 대상의 모집수로 보지 않는다.
    ([["단지명", "주택형", "모집호수", None, None], [None, None, "계", "신혼부부", "청년"]], ["6", "6", "-"], (6, 6)),
    # 괄호만 다른 두 대상의 수를 서로 바꾸지 않는다.
    ([["단지명", "주택형", "모집호수", None], [None, None, "신혼부부(주거약자)", "신혼부부"]], ["6", "2"], (6, 2)),
])
def test_wrong_applicant_count_is_never_confirmed(header_rows, cells, counts):
    selected = split_pages([*header_rows, ["가람", "26A", *cells]])
    labels = ("신혼부부", "신혼부부(주거약자)") if "신혼부부(주거약자)" in header_rows[-1] else ("청년", "신혼부부")
    row = f"P2:T1:R{len(header_rows) + 1}"

    result = model_supply(selected, split_answer(row, "26A", [("WINNER", label, count) for label, count in zip(labels, counts)]))

    assert unresolved_names(result) & {"winner", "count"}


@pytest.mark.parametrize("sub_headers, cells, counts", [
    (["전체", "신혼부부", "청년"], ["8", "6", "2"], {"신혼부부": 6, "청년": 2}),
    (["신혼부부", "신혼부부(주거약자)"], ["6", "2"], {"신혼부부": 6, "신혼부부(주거약자)": 2}),
])
def test_applicant_columns_beside_a_sum_or_a_similar_name_keep_their_own_counts(sub_headers, cells, counts):
    selected = split_pages([["단지명", "주택형", "모집호수", *[None] * (len(cells) - 1)], [None, None, *sub_headers], ["가람", "26A", *cells]])

    result = model_supply(selected, split_answer("P2:T1:R3", "26A", [("WINNER", label, count) for label, count in counts.items()]))

    assert counts_by_label(result) == {("WINNER", label): count for label, count in counts.items()}
    assert unresolved_names(result) <= {"reserve"}


def test_unknown_kinds_of_count_are_not_added_up_as_applicants():
    selected = split_pages([["단지명", "주택형", "공급호수", None], [None, None, "총 공급", "금회 공급"], ["가람", "26A", "100", "8"]])
    unknown = split_pages([["단지명", "주택형", "공급호수", None], [None, None, "당초", "이번"], ["가람", "26A", "100", "8"]])

    for pages_ in (selected, unknown):
        result = model_supply(pages_, split_answer("P2:T1:R3", "26A", [("WINNER", "일반", 8)]))

        assert counts_by_label(result) == {("WINNER", "일반"): 8} or counts_by_label(result) == {("WINNER", "전체"): 8}


def test_table_continued_without_headers_keeps_the_applicant_count_columns():
    header = [["단지명", "주택형", "모집호수", None, None], [None, None, "계", "신혼부부", "청년"], ["가람", "26A", "8", "6", "2"]]
    first = tables.SupplyTable.of(1, 1, header, None, False)
    table = tables.SupplyTable.of(2, 1, [["나래", "36A", "9", "7", "2"]], first.columns, False, first.applicant_groups)
    selected = dataclasses.replace(split_pages([["나래", "36A", "9", "7", "2"]]), supply_tables=[table],
                                   supply_row_values={row.id: row.values for row in table.rows},
                                   supply_row_target_values={row.id: row.target_values for row in table.rows})

    result = model_supply(selected, split_answer("P2:T1:R1", "36A", [("WINNER", "신혼부부", 7), ("WINNER", "청년", 2)]))

    assert counts_by_label(result) == {("WINNER", "신혼부부"): 7, ("WINNER", "청년"): 2}


def test_applicant_count_different_from_its_column_stays_unconfirmed():
    selected = split_pages([["단지명", "주택형", "모집호수", None, None], [None, None, "계", "신혼부부", "청년"], ["가람", "26A", "8", "6", "2"]])

    result = model_supply(selected, split_answer("P2:T1:R3", "26A", [("WINNER", "신혼부부", 8), ("WINNER", "청년", 2)]))

    # 확인한 단위 모집수 8과 맞지 않아 비우고 미확인으로 남긴다. 청년 2는 그대로다.
    assert counts_by_label(result)[("WINNER", "청년")] == 2
    assert "winner" in unresolved_names(result)


def test_reserves_recruited_by_applicant_are_the_recruited_count_only_when_nobody_else_is_recruited():
    # SH 영구임대 대치1: 일반 150, 무장애 고령자 5. 계 155를 두 대상의 공통 수로 두지 않는다.
    only_reserves = split_pages([["단지명", "주택형", "예비입주자 모집호수", None, None], [None, None, "계", "일반", "무장애 고령자"],
                                 ["가람", "25", "155", "150", "5 (고령)"]])
    answer = split_answer("P2:T1:R3", "25", [("WINNER", "일반", 150), ("RESERVE", "일반", 150),
                                             ("WINNER", "무장애 고령자", 5), ("RESERVE", "무장애 고령자", 5)])

    result = model_supply(only_reserves, answer)

    assert counts_by_label(result) == {("WINNER", "일반"): 150, ("RESERVE", "일반"): 150,
                                       ("WINNER", "무장애 고령자"): 5, ("RESERVE", "무장애 고령자"): 5}
    assert unresolved_names(result) == set()

    both = split_pages([["단지명", "주택형", "예비입주자 모집호수", None, "입주자 모집호수", None], [None, None, "일반", "고령자", "일반", "고령자"],
                        ["가람", "25", "10", "5", "3", "1"]])
    right = split_answer("P2:T1:R3", "25", [("WINNER", "일반", 3), ("RESERVE", "일반", 10), ("WINNER", "고령자", 1), ("RESERVE", "고령자", 5)])
    wrong = split_answer("P2:T1:R3", "25", [("WINNER", "일반", 10), ("RESERVE", "일반", 10), ("WINNER", "고령자", 5), ("RESERVE", "고령자", 5)])

    assert counts_by_label(model_supply(both, right))[("WINNER", "일반")] == 3
    assert unresolved_names(model_supply(both, right)) == set()
    assert "winner" in unresolved_names(model_supply(both, wrong))


def test_household_count_shared_by_all_applicants_stays_shared_when_only_reserves_are_split():
    selected = split_pages([["단지명", "주택형", "공급호수", "예비입주자 모집호수", None], [None, None, None, "일반", "고령자"],
                            ["가람", "25", "3", "10", "5"]])

    result = model_supply(selected, split_answer("P2:T1:R3", "25", [("RESERVE", "일반", 10), ("RESERVE", "고령자", 5)]))

    assert counts_by_label(result) == {("WINNER", "일반", "고령자"): 3, ("RESERVE", "일반"): 10, ("RESERVE", "고령자"): 5}


def test_applicant_written_beside_the_home_number_is_not_its_building():
    selected = split_pages([["구분", "호수", "전용면적(㎡)"], ["신혼부부", "202", "42.1"], ["청년", "303", "36.2"]], declared_total=2)
    answer = {"data": {
        "housingTypes": [{"key": "h1", "name": "202", "rowIds": ["P2:T1:R2"], "targets": ["t1"]},
                         {"key": "h2", "name": "303", "rowIds": ["P2:T1:R3"], "targets": ["t2"]}],
        "targets": [{"key": "t1", "label": "신혼부부"}, {"key": "t2", "label": "청년"}],
        "quotas": [{"kind": "WINNER", "count": 1, "members": [["h1", "t1"]], "rowIds": ["P2:T1:R2"]},
                   {"kind": "WINNER", "count": 1, "members": [["h2", "t2"]], "rowIds": ["P2:T1:R3"]}], "leaseTerms": []}}

    result = model_supply(selected, answer)

    assert [target["label"] for target in result.sheet["targets"]] == ["신혼부부", "청년"]
    assert not any(housing_type.get("complexName") for housing_type in result.sheet["housingTypes"])
    assert unresolved_names(result) >= {"label"}


def test_amounts_and_counts_split_by_the_same_applicants_are_both_checked():
    selected = split_pages([["단지명", "주택형", "모집호수", None, "가군", None, "나군", None],
                            [None, None, "가군", "나군", "임대보증금(원)", "월임대료(원)", "임대보증금(원)", "월임대료(원)"],
                            ["가람", "26A", "6", "2", "1,000,000", "50,000", "3,000,000", "90,000"]])

    result = model_supply(selected, split_answer("P2:T1:R3", "26A", [("WINNER", "가군", 6), ("WINNER", "나군", 2)],
                                                 lease=[("가군", 1000000, 50000), ("나군", 3000000, 90000)]))

    assert unresolved_names(result) <= {"reserve"}


def test_wing_written_above_the_table_is_not_replaced_by_a_wing_the_model_used_elsewhere():
    selected, answer = wing_pages(declared_total=2), wing_answer()
    # 둘째 표 위의 동은 다동인데 모델이 나동이라고 냈다. 모델 답에는 다동이 한 번도 없다.
    selected = dataclasses.replace(selected, supply_row_headings={
        row_id: text.replace("○ 나동(1세대)", "○ 나동(1세대)\n○ 다동(1세대)") for row_id, text in selected.supply_row_headings.items()})

    assert "name" in unresolved_names(model_supply(selected, answer))


APPLICANT_TYPE_CELLS = [
    ["단지명", "전용 면적 (㎡)", "유형", "모집 호수 (예비)", "전세금액(천원)", "세대 당 계약면적(㎡)"], [None, None, None, None, "계", "주거 전용"],
    ["천왕이펜하우스", "84", "일반", "30", "422,760", "84.96"], [None, None, "주거약자", "5", "422,760", "84.96"]]


def applicant_type_answer(first, second):
    """주택형 하나를 두 대상이 나눠 뽑는 표의 답. 대상마다 자기 행을 가리킨다."""
    return {"data": {
        "housingTypes": [{"key": "h1", "complexName": "천왕이펜하우스", "name": "84", "exclusiveArea": 84.96,
                          "rowIds": ["P2:T1:R3", "P2:T1:R4"], "targets": ["t1", "t2"]}],
        "targets": [{"key": "t1", "label": first}, {"key": "t2", "label": second}],
        "quotas": [{"kind": "RESERVE", "count": 30, "members": [["h1", "t1"]], "rowIds": ["P2:T1:R3"]},
                   {"kind": "RESERVE", "count": 5, "members": [["h1", "t2"]], "rowIds": ["P2:T1:R4"]}],
        "leaseTerms": [{"members": [["h1", "t1"], ["h1", "t2"]], "rentalDeposit": 422760000, "monthlyRent": None, "rowIds": ["P2:T1:R3"]}]}}


def test_applicants_named_in_a_column_headed_type_are_confirmed():
    result = model_supply(split_pages(APPLICANT_TYPE_CELLS), applicant_type_answer("일반", "주거약자"))

    counts = counts_by_label(result)
    assert (counts["RESERVE", "일반"], counts["RESERVE", "주거약자"]) == (30, 5)
    assert not any(field["path"].startswith("targets") for field in result.sheet["unresolvedFields"])


def test_applicants_swapped_between_rows_are_not_confirmed():
    result = model_supply(split_pages(APPLICANT_TYPE_CELLS), applicant_type_answer("주거약자", "일반"))

    labels = {target["key"]: target["label"] for target in result.sheet["targets"]}
    unsure = {(quota["kind"], labels[quota["members"][0]["target"]], quota["count"]) for at, quota in enumerate(result.sheet["quotas"])
              if any(field["path"] == f"quotas[{at}].count" for field in result.sheet["unresolvedFields"])}
    assert {("RESERVE", "주거약자", 30), ("RESERVE", "일반", 5)} <= unsure


GENERAL_AND_PRIORITY_CELLS = [
    ["단지 이름 (위치)", "전용 면적 (㎡)", "공급호수", None, None, "세대당 계약면적(㎡)"], [None, None, "계", "일반", "우선", "주거 전용"],
    ["올림픽파크 서한포레스트", "49", "10", "7", "3", "49.45"]]


def general_and_priority(first, second, labels=("일반", "우선")):
    answer = split_answer("P2:T1:R3", "49", [("WINNER", labels[0], first), ("WINNER", labels[1], second)])
    answer["data"]["housingTypes"][0]["complexName"] = "올림픽파크 서한포레스트"
    return model_supply(split_pages(GENERAL_AND_PRIORITY_CELLS), answer)


def test_general_and_priority_columns_answered_as_applicants_are_confirmed():
    # SH 장기전세 신규 공급표: 대상 열 없이 공급호수를 일반·우선으로 나눈다.
    result = general_and_priority(7, 3)

    assert counts_by_label(result) == {("WINNER", "일반"): 7, ("WINNER", "우선"): 3}
    assert unresolved_names(result) <= {"reserve"}


@pytest.mark.parametrize("first, second, labels", [(3, 7, ("일반", "우선")), (7, 3, ("청년", "신혼부부"))])
def test_general_and_priority_counts_given_to_the_wrong_applicant_are_not_confirmed(first, second, labels):
    result = general_and_priority(first, second, labels)

    assert unresolved_names(result) - {"reserve"}


def test_housing_type_answered_once_per_applicant_keeps_each_count():
    # SH 장기전세 마곡엠밸리17단지 59: 모델이 일반 24와 주거약자 10을 같은 이름의 주택형 두 줄로 적었다.
    answer = applicant_type_answer("일반", "주거약자")["data"]
    whole = answer["housingTypes"][0]
    answer["housingTypes"] = [{**whole, "rowIds": ["P2:T1:R3"], "targets": ["t1"]},
                              {**whole, "key": "h2", "rowIds": ["P2:T1:R4", "P2:T1:R3"], "targets": ["t2"]}]
    answer["quotas"] = [{"kind": kind, "count": count, "members": [member], "rowIds": [row]}
                        for kind in ("WINNER", "RESERVE")
                        for count, member, row in ((30, ["h1", "t1"], "P2:T1:R3"), (5, ["h2", "t2"], "P2:T1:R4"))]
    answer["leaseTerms"][0]["members"] = [["h1", "t1"], ["h2", "t2"]]

    result = model_supply(split_pages(APPLICANT_TYPE_CELLS), {"data": answer})

    assert len(result.sheet["housingTypes"]) == 1
    assert counts_by_label(result) == {(kind, label): count for kind in ("WINNER", "RESERVE")
                                       for label, count in (("일반", 30), ("주거약자", 5))}
    assert result.sheet["unresolvedFields"] == []


@pytest.mark.parametrize("last_row, confirmed", [("20 | 서울주택도시개발공사", True), ("나래", False)])
def test_page_footer_read_as_a_table_row_does_not_share_the_count_above(last_row, confirmed):
    # SH 제52차 장기전세 20쪽: 쪽 꼬리말이 표의 마지막 줄로 읽혀 위 줄의 칸이 병합된 것처럼 보인다.
    # 단지 이름만 새로 적힌 줄은 정말로 위 줄의 칸을 함께 쓰는 줄일 수 있다.
    cells = [["단지명", "주택형", "모집 호수 (예비)", "주거전용면적(㎡)"], ["가람", "114", "7", "114.92"], [last_row, None, None, None]]

    result = model_supply(split_pages(cells), split_answer("P2:T1:R2", "114", [("RESERVE", "전체", 7)]))

    assert (unresolved_names(result) == set()) is confirmed


def one_row_each(header, *rows):
    """대상마다 한 행인 표. 첫 두 열은 두 행이 함께 쓰는 단지명·주택형이다."""
    return split_pages([["단지명", "주택형", *header], *[["가람" if not at else None, "84" if not at else None, *row] for at, row in enumerate(rows)]])


def answer_for(label, rows, *counts, deposit=None, rent=None):
    """대상 하나만 낸 답. rows에 다른 대상의 행도 넣을 수 있다."""
    ids = [f"P2:T1:R{row}" for row in rows]
    return {"data": {"housingTypes": [{"key": "h1", "complexName": "가람", "name": "84", "rowIds": ids, "targets": ["t1"]}],
                     "targets": [{"key": "t1", "label": label}],
                     "quotas": [{"kind": kind, "count": count, "members": [["h1", "t1"]], "rowIds": ids} for kind, count in counts],
                     "leaseTerms": [{"members": [["h1", "t1"]], "rentalDeposit": deposit, "monthlyRent": rent, "rowIds": ids}]
                     if deposit else []}}


@pytest.mark.parametrize("header, rows, answer, wrong", [
    # 자기 예비자 칸이 비었는데 다른 대상의 60을 냈다.
    (["유형", "예비자 모집호수"], [["일반", "60"], ["주거약자", ""]], answer_for("주거약자", [2, 3], ("RESERVE", 60)), "count"),
    (["유형", "입주자 모집호수", "예비자 모집호수"], [["일반", "30", "60"], ["주거약자", "5", ""]],
     answer_for("주거약자", [2, 3], ("WINNER", 5), ("RESERVE", 60)), "count"),
    # 모집호수 열만 있는 표에서 일반의 수로 주거약자의 5를 냈다.
    (["유형", "모집호수"], [["일반", "30"], ["주거약자", "5"]], answer_for("일반", [2, 3], ("WINNER", 5)), "count"),
    # 유형 칸이 병합된 행(7)은 위 행 대상인 일반의 행이다.
    (["유형", "모집호수"], [["일반", "30"], [None, "7"], ["주거약자", "5"]], answer_for("주거약자", [3, 4], ("WINNER", 7)), "count"),
    # 고령자의 금액 칸은 위 행(청년)과 병합됐는데 아래 행(신혼부부)의 금액을 냈다.
    (["유형", "모집호수", "임대보증금(원)", "월임대료(원)"],
     [["청년", "3", "1,000,000", "10,000"], ["고령자", "4", None, None], ["신혼부부", "5", "3,000,000", "30,000"]],
     answer_for("고령자", [3, 4], ("WINNER", 4), deposit=3000000, rent=30000), "rentalDeposit"),
])
@pytest.mark.parametrize("target_header", ["유형", "공급대상"])
def test_number_from_another_applicants_row_is_not_confirmed(header, rows, answer, wrong, target_header):
    result = model_supply(one_row_each([target_header, *header[1:]], *rows), answer)

    assert wrong in unresolved_names(result)


def test_amount_merged_with_the_applicant_above_is_confirmed():
    selected = one_row_each(["유형", "모집호수", "임대보증금(원)", "월임대료(원)"],
                            ["청년", "3", "1,000,000", "10,000"], ["고령자", "4", None, None], ["신혼부부", "5", "3,000,000", "30,000"])

    result = model_supply(selected, answer_for("고령자", [2, 3], ("WINNER", 4), deposit=1000000, rent=10000))

    assert unresolved_names(result) <= {"reserve"}


@pytest.mark.parametrize("header, name", [("구분", "청년"), ("신청자", "청년"), ("계층", "고령자"), ("구분", "예술인")])
def test_general_and_priority_are_not_applicants_when_another_column_names_them(header, name):
    cells = [["단지명", "주택형", header, "공급호수", None, None], [None, None, None, "계", "일반", "우선"], ["가람", "49", name, "10", "7", "3"]]

    result = model_supply(split_pages(cells), split_answer("P2:T1:R3", "49", [("WINNER", "일반", 7), ("WINNER", "우선", 3)]))

    assert "label" in unresolved_names(result)


@pytest.mark.parametrize("header, name", [("신청자격", "청년"), ("비고", "청년"), ("신청자격", "예술인")])
def test_type_column_is_not_the_applicant_when_another_column_names_them(header, name):
    cells = [["단지명", "주택형", "유형", header, "모집호수"], ["가람", "26", "일반", name, "6"], ["가람", "36", "일반", name, "3"]]

    result = model_supply(split_pages(cells), split_answer("P2:T1:R2", "26", [("WINNER", "일반", 6)]))

    assert "label" in unresolved_names(result)


def test_applicant_group_named_with_and_without_its_description_is_one_group():
    # 수량 열은 '가군', 금액 열은 '가군(생계·의료급여 수급자)'으로 적은 표
    cells = [["단지명", "주택형", "모집호수", None, "가군(생계·의료급여 수급자)", None, "나군(그 외)", None],
             [None, None, "가군", "나군", "임대보증금(원)", "월임대료(원)", "임대보증금(원)", "월임대료(원)"],
             ["가람", "26", "6", "2", "1,000,000", "50,000", "3,000,000", "90,000"]]

    result = model_supply(split_pages(cells), split_answer("P2:T1:R3", "26", [("WINNER", "가군", 6), ("WINNER", "나군", 2)],
                                                         lease=[("가군", 1000000, 50000), ("나군", 3000000, 90000)]))

    assert counts_by_label(result) == {("WINNER", "가군"): 6, ("WINNER", "나군"): 2}
    assert unresolved_names(result) <= {"reserve"}


SPLIT_COUNT_HEADER = [["단지명", "주택형", "모집호수", None], [None, None, "신혼부부", "청년"]]


def test_applicant_whose_own_column_is_a_dash_is_not_confirmed():
    answer = split_answer("P2:T1:R3", "26A", [("WINNER", "신혼부부", 6)])
    answer["data"]["targets"].append({"key": "t1", "label": "청년"})
    answer["data"]["housingTypes"][0]["targets"].append("t1")

    result = model_supply(split_pages([*SPLIT_COUNT_HEADER, ["가람", "26A", "6", "-"]]), answer)

    unsure = {field["path"] for field in result.sheet["unresolvedFields"]}
    labels = [target["label"] for target in result.sheet["targets"]]
    assert f"targets[{labels.index('청년')}].label" in unsure
    assert f"targets[{labels.index('신혼부부')}].label" not in unsure


def test_count_is_not_confirmed_when_another_applicants_column_is_merged():
    cells = [*SPLIT_COUNT_HEADER, ["가람", "26A", "3", "2"], [None, "36A", "6", None]]

    result = model_supply(split_pages(cells), split_answer("P2:T1:R4", "36A", [("WINNER", "신혼부부", 6)]))

    assert "winner" in unresolved_names(result)


@pytest.mark.parametrize("deposit, rent, missing", [
    # SH 국민임대 180번: 여러 단지를 묶은 행은 금액을 범위로 적는다. 비워 두되 비었다는 것을 알린다.
    ("30,890~32,820", "210,000~231,000", {"rentalDeposit", "monthlyRent"}),
    # 하나로 읽히는 금액은 코드가 채운다(source_fill).
    ("30,890", "231,000", set()),
    # 원문에 금액이 없으면 비어 있는 것이 맞다.
    ("-", "231,000", {"monthlyRent"}),
    ("", "추후 공고", set()),
])
def test_amount_in_the_source_that_the_model_left_blank_is_reported(deposit, rent, missing):
    selected = one_row_each(["공급 구분", "모집호수", "임대보증금(천원)", "월임대료(원)"], ["일반", "4", deposit, rent])

    result = model_supply(selected, answer_for("일반", [2], ("WINNER", 4)))

    assert unresolved_names(result) - {"reserve"} == missing


def test_range_amount_read_by_code_is_reported_once():
    selected = split_pages([["단지명", "주택형", "공급대상", "모집호수", "임대보증금(천원)", "월임대료(원)"],
                            ["가람", "26", "청년", "4", "30,890~32,820", "210,000"], [None, None, "고령자", "5", "31,000", "211,000"]])
    grouped = supply_grouping.group(selected.supply_tables, selected.supply_row_values, selected.tableless_supply_pages)

    result = supply_sources.CodeSupply(grouped, selected).read()

    assert [field["reason"] for field in result.sheet.emit(None)["unresolvedFields"] if field["path"].endswith("rentalDeposit")] == [
        "원문 칸을 숫자로 읽지 못함"]


HOME_ROWS = [["단지명", "호", "전용면적(㎡)", "임대보증금(원)", "월임대료(원)"], ["가람", "101", "49.97", "28,000,000", "295,000"],
             [None, "102", "46.33", "27,000,000", "281,000"], [None, "103", "46.33", None, None], ["나래", "101", "39.5", "20,000,000", "200,000"]]


def home_answer(name, rows, area, deposit, rent, complex_name="가람"):
    """집 하나의 답. 실제 답처럼 병합된 단지명을 이어받으려고 윗집 행도 가리킨다."""
    ids = [f"P2:T1:R{row}" for row in rows]
    return {"data": {"housingTypes": [{"key": "h1", "complexName": complex_name, "name": name, "exclusiveArea": area, "rowIds": ids,
                                       "targets": ["t1"]}],
                     "targets": [{"key": "t1", "label": "전체"}], "quotas": [],
                     "leaseTerms": [{"members": [["h1", "t1"]], "rentalDeposit": deposit, "monthlyRent": rent, "rowIds": ids[:1]}]}}


@pytest.mark.parametrize("answer, wrong", [
    # SH 구로구 도전숙 178번: 다른 집의 값도 함께 가리킨 윗집 행의 칸에는 있다.
    (home_answer("102", [3, 2], 49.97, 28000000, 295000), {"exclusiveArea", "rentalDeposit", "monthlyRent"}),
    (home_answer("102", [3, 2], 46.33, 27000000, 295000), {"monthlyRent"}),
    # 다른 단지의 같은 호수
    (home_answer("101", [5, 2], 49.97, 28000000, 295000, "나래"), {"exclusiveArea", "rentalDeposit", "monthlyRent"}),
    (home_answer("102", [3, 2], 46.33, 27000000, 281000), set()),
    # 103호의 금액 칸은 102호와 병합돼 있다.
    (home_answer("103", [4, 3, 2], 46.33, 27000000, 281000), set()),
    (home_answer("103", [4, 3, 2], 46.33, 28000000, 281000), {"rentalDeposit"}),
])
def test_values_of_another_home_whose_row_is_also_cited_are_not_confirmed(answer, wrong):
    result = model_supply(split_pages(HOME_ROWS), answer)

    assert unresolved_names(result) - {"reserve", "winner", "count"} == wrong


def two_tables(counts, amounts):
    """2쪽 공급표와 3쪽 임대조건표가 따로 있는 입력"""
    selected = table_pages(counts, page=2)
    second = tables.SupplyTable.of(3, 1, amounts, None, False)
    rows = [*selected.supply_tables[0].rows, *second.rows]
    return dataclasses.replace(
        selected, supply_pages=[2, 3], supply_tables=[*selected.supply_tables, second], supply_row_ids=frozenset(row.id for row in rows),
        supply_row_text={row.id: row.text for row in rows}, supply_row_values={row.id: row.values for row in rows})


@pytest.mark.parametrize("rows, confirmed", [((2, 3), True), ((3, 2), False)])
def test_amount_of_another_housing_type_is_unconfirmed_when_the_tables_name_the_types_differently(rows, confirmed):
    # LH 32번: 29B를 공급표는 29B (주거약자), 임대조건표는 29 (A,B)로 적는다. 37 (A,B) 줄의 금액은 29B의 금액이 아니다.
    selected = two_tables([["단지명", "주택형", "모집호수"], ["정선", "29B (주거약자)", "5"], [None, "37B (주거약자)", "6"]],
                          [["단지명", "주택형", "임대보증금(원)", "월임대료(원)"], ["정선", "29 (A,B)", "5,504,000", "118,900"],
                           [None, "37 (A,B)", "10,238,000", "161,840"]])
    prices = {2: (5504000, 118900), 3: (10238000, 161840)}
    answer = {"data": {
        "housingTypes": [{"key": key, "complexName": "정선", "name": name, "rowIds": [f"P2:T1:R{row}"], "targets": ["t"]}
                         for key, name, row in (("h1", "29B", 2), ("h2", "37B", 3))],
        "targets": [{"key": "t", "label": "일반"}],
        "quotas": [{"kind": "WINNER", "count": count, "members": [[key, "t"]], "rowIds": [f"P2:T1:R{row}"]} for key, count, row in (("h1", 5, 2), ("h2", 6, 3))],
        "leaseTerms": [{"members": [[key, "t"]], "rentalDeposit": prices[row][0], "monthlyRent": prices[row][1], "rowIds": [f"P3:T1:R{row}"]}
                       for key, row in zip(("h1", "h2"), rows)]}}

    result = model_supply(selected, answer)

    assert ({"rentalDeposit", "monthlyRent"} & unresolved_names(result) == set()) is confirmed


def test_amount_table_naming_the_housing_type_differently_still_confirms_the_amount():
    # 공급표는 26A, 임대조건표는 26으로 적은 공고. 26A 행에는 금액 칸이 없어 이름이 다른 임대조건표 행의 금액으로 확인한다.
    selected = two_tables([["단지명", "주택형", "공급대상", "모집호수"], ["가람", "26A", "청년", "5"]],
                          [["단지명", "주택형", "공급대상", "임대보증금(원)", "월임대료(원)"], ["가람", "26", "청년", "1,000,000", "10,000"]])
    answer = answer_for("청년", [2], ("WINNER", 5), deposit=1000000, rent=10000)
    answer["data"]["housingTypes"][0].update(name="26A", rowIds=["P2:T1:R2", "P3:T1:R2"])
    answer["data"]["leaseTerms"][0]["rowIds"] = ["P3:T1:R2"]

    assert unresolved_names(model_supply(selected, answer)) <= {"reserve"}


def cited(answer, housing_type_rows, amount_rows=()):
    """근거 행을 주택형과 금액마다 따로 적은 답"""
    data = answer["data"]
    data["housingTypes"][0]["rowIds"] = list(housing_type_rows)
    for lease in data["leaseTerms"]:
        lease["rowIds"] = list(amount_rows)
    return answer


COUNTS_BY_TARGET = [["단지명", "주택형", "공급대상", "모집호수"], ["가람", "84", "청년", "30"], [None, None, "고령자", "5"]]


@pytest.mark.parametrize("names", [("청년", "고령자"), ("청년계층", "고령자계층")])
@pytest.mark.parametrize("amount_row, confirmed", [("P3:T1:R2", True), ("P3:T1:R3", False)])
def test_amount_of_another_applicant_in_a_separate_amount_table_is_not_confirmed(names, amount_row, confirmed):
    selected = two_tables(COUNTS_BY_TARGET, [["단지명", "주택형", "공급대상", "임대보증금(원)", "월임대료(원)"],
                                             ["가람", "84", names[0], "1,000,000", "10,000"], [None, None, names[1], "2,000,000", "20,000"]])
    deposit, rent = (1000000, 10000) if confirmed else (2000000, 20000)
    answer = cited(answer_for("청년", [2], ("WINNER", 30), deposit=deposit, rent=rent), ["P2:T1:R2", amount_row], [amount_row])

    assert unresolved_names(model_supply(selected, answer)) - {"reserve"} == (set() if confirmed else {"rentalDeposit", "monthlyRent"})


def test_amount_of_another_housing_type_in_a_separate_amount_table_is_not_confirmed():
    selected = two_tables([["단지명", "주택형", "공급대상", "모집호수"], ["가람", "26A", "청년", "30"], [None, "36A", "청년", "5"]],
                          [["단지명", "주택형", "공급대상", "임대보증금(원)", "월임대료(원)"],
                           ["가람", "26", "청년", "1,000,000", "10,000"], [None, "36", "청년", "2,000,000", "20,000"]])
    answer = cited(answer_for("청년", [2], ("WINNER", 30), deposit=2000000, rent=20000), ["P2:T1:R2", "P3:T1:R3"], ["P3:T1:R3"])
    answer["data"]["housingTypes"][0]["name"] = "26A"

    assert unresolved_names(model_supply(selected, answer)) - {"reserve"} == {"rentalDeposit", "monthlyRent"}


def test_count_partly_merged_with_another_applicants_row_is_not_that_rows_count():
    # 고령자의 우선 23은 자기 칸이고 일반 칸만 청년과 병합됐다. 청년 행의 5+28은 고령자의 수가 아니다.
    cells = [["단지명", "주택형", "공급대상", "공급호수", None], [None, None, None, "우선", "일반"],
             ["가람", "84", "청년", "5", "28"], [None, None, "고령자", "23", None]]

    result = model_supply(split_pages(cells), answer_for("고령자", [3, 4], ("WINNER", 33)))

    assert "count" in unresolved_names(result)


@pytest.mark.parametrize("label, wrong", [("가군(1순위)", {"count"}), ("가군(2순위)", {"rentalDeposit", "monthlyRent"})])
def test_applicant_groups_with_different_descriptions_stay_apart(label, wrong):
    cells = [["단지명", "주택형", "모집호수", None, "가군(1순위)", None, "나군", None],
             [None, None, "가군(2순위)", "나군", "임대보증금(원)", "월임대료(원)", "임대보증금(원)", "월임대료(원)"],
             ["가람", "26", "6", "2", "1,000,000", "50,000", "3,000,000", "90,000"]]

    result = model_supply(split_pages(cells), split_answer("P2:T1:R3", "26", [("WINNER", label, 6)], lease=[(label, 1000000, 50000)]))

    assert unresolved_names(result) - {"reserve", "winner"} == wrong


def test_amount_split_by_income_that_the_model_left_blank_is_reported():
    cells = [["단지명", "주택형", "공급대상", "모집호수", "소득 50% 이하", None, "소득 50% 초과", None],
             [None, None, None, None, "임대보증금(원)", "월임대료(원)", "임대보증금(원)", "월임대료(원)"],
             ["가람", "26", "청년", "6", "1,000,000", "50,000", "3,000,000", "90,000"]]

    result = model_supply(split_pages(cells), cited(answer_for("청년", [3], ("WINNER", 6)), ["P2:T1:R3"]))

    assert {"rentalDeposit", "monthlyRent"} <= unresolved_names(result)


@pytest.mark.parametrize("amounts, missing", [
    ([["단지명", "주택형", "임대보증금(원)", "월임대료(원)"], ["가람", "84", "1,000,000~1,200,000", "10,000~12,000"]], {"rentalDeposit", "monthlyRent"}),
    # 다른 주택형의 금액만 적은 표
    ([["단지명", "주택형", "임대보증금(원)", "월임대료(원)"], ["가람", "36", "1,000,000", "10,000"]], set()),
    ([["단지명", "주택형", "임대보증금(원)", "월임대료(원)"], ["가람", "84", "추후 공고", "추후 공고"]], set()),
])
def test_amount_table_that_the_model_did_not_cite_is_reported(amounts, missing):
    # 모집호수 표의 행만 가리키고 금액을 모두 뺀 답
    selected = two_tables(COUNTS_BY_TARGET, amounts)

    result = model_supply(selected, answer_for("청년", [2], ("WINNER", 30)))

    assert unresolved_names(result) - {"reserve"} == missing


def test_serial_number_column_headed_as_division_does_not_hide_the_applicant_column():
    cells = [["구분", "단지명", "주택형", "유형", "모집호수"], ["1", "가람", "26", "일반", "6"], ["2", "가람", "36", "주거약자", "3"]]

    result = model_supply(split_pages(cells), split_answer("P2:T1:R2", "26", [("WINNER", "일반", 6)]))

    assert unresolved_names(result) == {"reserve"}


def test_housing_type_column_holding_complex_names_still_confirms_the_area_and_count():
    # LH 전주평화: 공급표는 '주택형' 열에 단지 이름을 적고 임대조건표에만 형(26.37)이 있다. '4단지'의 4는 형 번호가 아니다.
    selected = two_tables([["주택형", "전용면적(㎡)", "모집호수"], ["전주 평화 4단지", "26.37", "300"]],
                          [["단지명", "주택형", "임대보증금(원)", "월임대료(원)"], ["전주 평화 4단지", "26.37", "2,603,000", "51,760"]])
    answer = cited(answer_for("전체", [2], ("WINNER", 300), deposit=2603000, rent=51760), ["P2:T1:R2", "P3:T1:R2"], ["P3:T1:R2"])
    answer["data"]["housingTypes"][0].update(complexName="전주 평화 4단지", name="26.37", exclusiveArea=26.37)

    assert not unresolved_names(model_supply(selected, answer)) & {"count", "winner", "exclusiveArea", "rentalDeposit", "monthlyRent"}


@pytest.mark.parametrize("rents", [("149,400", "118,800", "118,800"), ("149,400", "149,400", "149,400")])
@pytest.mark.parametrize("count, row, confirmed", [(3, 2, True), (2, 5, False)])
def test_count_shared_by_homes_is_confirmed_only_by_their_own_complexs_row(count, row, confirmed, rents):
    # SH 도전숙 181번: 금회공급 3호는 4호점의 세 집이, 2호는 5호점의 두 집이 함께 쓴다. 임대조건까지 같은 세 집은 한 모집 단위로 묶인다.
    selected = split_pages([["공급대상(호점)", "금회공급", "호", "전용면적(㎡)", "공급대상", "월임대료(원)"],
                            ["4호점", "3호", "101", "10.54", "남성", rents[0]], [None, None, "102", "10.72", "남성", rents[1]],
                            [None, None, "104", "12.55", "남성", rents[2]],
                            ["5호점", "2호", "101", "7.31", "여성", "90,000"], [None, None, "103", "8.17", "여성", "90,000"]])
    homes = [("101", [2]), ("102", [3, 2]), ("104", [4, 2])]
    answer = {"data": {
        "housingTypes": [{"key": f"h{at}", "complexName": "4호점", "name": name, "rowIds": [f"P2:T1:R{n}" for n in rows], "targets": ["t1"]}
                         for at, (name, rows) in enumerate(homes)],
        "targets": [{"key": "t1", "label": "남성"}],
        "leaseTerms": [{"members": [[f"h{at}", "t1"]], "monthlyRent": int(rent.replace(",", "")), "rowIds": [f"P2:T1:R{at + 2}"]}
                       for at, rent in enumerate(rents)],
        "quotas": [{"kind": "WINNER", "count": count, "members": [[f"h{at}", "t1"] for at in range(3)], "rowIds": [f"P2:T1:R{row}"]}]}}

    result = model_supply(selected, answer)

    assert [(quota["kind"], quota["count"], len(quota["members"])) for quota in result.sheet["quotas"]] == [("WINNER", count, 3)]
    if confirmed:
        assert unresolved_names(result) == set()
    else:
        assert "quotas[0].count" in {field["path"] for field in result.sheet["unresolvedFields"]}


@pytest.mark.parametrize("amount_row, confirmed", [("P3:T1:R3", True), ("P3:T1:R4", False)])
def test_amount_row_listing_several_housing_types_confirms_each_of_them(amount_row, confirmed):
    # GH 통합 공고: 임대조건표는 26A1과 26B를 한 칸에 적고, 다른 단지에도 이름이 같은 26A1이 있다.
    selected = two_tables([["단지명", "주택형", "공급대상", "모집호수"], ["나래", "26A1", "청년", "9"], ["가람", "26A1", "청년", "40"],
                           ["가람", "26C", "청년", "5"]],
                          [["단지명", "주택형", "공급대상", "임대보증금(원)", "월임대료(원)"], ["나래", "26A1", "청년", "19,837,000", "89,260"],
                           ["가람", "26A1 26B", "청년", "28,102,000", "126,460"], ["가람", "26C", "청년", "31,408,000", "141,330"]])
    amounts = {"P3:T1:R3": (28102000, 126460), "P3:T1:R4": (31408000, 141330)}[amount_row]
    answer = cited(answer_for("청년", [3], ("WINNER", 40), deposit=amounts[0], rent=amounts[1]), ["P2:T1:R3"], [amount_row])
    answer["data"]["housingTypes"][0]["name"] = "26A1"

    assert unresolved_names(model_supply(selected, answer)) - {"reserve"} == (set() if confirmed else {"rentalDeposit", "monthlyRent"})


@pytest.mark.parametrize("count, row, confirmed", [(7, 2, True), (15, 4, False)])
def test_reserve_count_merged_over_two_housing_types_is_confirmed_for_income_bands(count, row, confirmed):
    # GH 광교 원천: 예비자 7은 16A1 대학생과 16A2 청년이 함께 쓰고, 청년의 소득 구간은 임대조건표에만 있다.
    selected = two_tables([["단지명", "주택형", "공급대상", "예비자 모집호수"], ["가람", "16A1", "대학생", "7"], ["가람", "16A2", "청년", None],
                           ["가람", "26A", "청년", "15"]],
                          [["단지명", "주택형", "공급대상", "임대보증금(원)", "월임대료(원)"], ["가람", "16A1", "대학생", "34,680,000", "144,500"],
                           ["가람", "16A2", "청년(소득 없음)", "34,680,000", "144,500"], ["가람", "16A2", "청년(소득 있음)", "36,720,000", "153,000"]])
    homes = [("h1", "16A1", "t1", 2, 2), ("h2", "16A2", "t2", 3, 3), ("h2", "16A2", "t3", 3, 4)]
    answer = {"data": {
        "housingTypes": [{"key": "h1", "complexName": "가람", "name": "16A1", "rowIds": ["P2:T1:R2"], "targets": ["t1"]},
                         {"key": "h2", "complexName": "가람", "name": "16A2", "rowIds": ["P2:T1:R3"], "targets": ["t2", "t3"]}],
        "targets": [{"key": "t1", "label": "대학생"}, {"key": "t2", "label": "청년(소득 없음)"}, {"key": "t3", "label": "청년(소득 있음)"}],
        "leaseTerms": [{"members": [[home, target]], "rentalDeposit": 36720000 if target == "t3" else 34680000,
                        "monthlyRent": 153000 if target == "t3" else 144500, "rowIds": [f"P3:T1:R{at}"]} for home, _, target, _, at in homes],
        "quotas": [{"kind": "RESERVE", "count": count, "members": [[home, target] for home, _, target, _, _ in homes], "rowIds": [f"P2:T1:R{row}"]}]}}

    unresolved = {field["path"].split(".")[0] for field in model_supply(selected, answer).sheet["unresolvedFields"]}

    assert unresolved == (set() if confirmed else {"quotas[0]"})


@pytest.mark.parametrize("cells, cited_rows, counts, amounts, wrong", [
    # SH 세곡지구 180번: 단지명·주택형·공급대상 칸이 빈 합계 줄의 수
    ([["합계", "", "", "", "", "1,973", "409", "1,564", ""], ["1", "강남", "가람", "49", "일반", "7", "1", "6", "10,000,000"]],
     [2, 3], (409, 1564), 10000000, {"count"}),
    ([["합계", "", "", "", "", "1,973", "409", "1,564", ""], ["1", "강남", "가람", "49", "일반", "7", "1", "6", "10,000,000"]],
     [2, 3], (1, 6), 10000000, set()),
    # 공급대상 칸만 빈 줄은 누구의 수인지 알 수 없다.
    ([["1", "강남", "가람", "49", "일반", "7", "1", "6", "10,000,000"], [None, None, None, None, "", "9", "7", "2", "2,000,000"]],
     [2, 3], (7, 2), 2000000, {"count", "rentalDeposit"}),
])
def test_row_without_a_name_does_not_confirm_a_named_row_s_values(cells, cited_rows, counts, amounts, wrong):
    header = ["연번", "자치구", "단지명", "주택형", "공급대상", "공급호수 계", "입주자 모집호수", "예비자 모집호수", "임대보증금(원)"]
    answer = answer_for("일반", cited_rows, ("WINNER", counts[0]), ("RESERVE", counts[1]), deposit=amounts)
    answer["data"]["housingTypes"][0]["name"] = "49"
    selected = split_pages([header, *cells])

    assert {"count", "rentalDeposit"} & unresolved_names(model_supply(selected, answer)) == wrong


@pytest.mark.parametrize("amount_row, deposit, confirmed", [("P3:T1:R2", 1000000, True), ("P3:T1:R3", 2000000, False)])
def test_amount_table_row_of_another_known_complex_is_not_confirmed(amount_row, deposit, confirmed):
    # LH 첨단: 자기 단지(H-3BL)의 임대조건은 다음 쪽 표에 있는데 모델이 다른 단지(H-2BL)의 행을 가리켰다. 가람마을은 가람의 다른 표기다.
    selected = two_tables([["단지명", "주택형", "모집호수"], ["가람", "84", "6"], ["나래", "84", "9"]],
                          [["단지명", "주택형", "임대보증금(원)", "월임대료(원)"], ["가람마을", "84", "1,000,000", "10,000"],
                           ["나래", "84", "2,000,000", "20,000"]])
    answer = cited(answer_for("전체", [2], ("WINNER", 6), deposit=deposit, rent=deposit // 100), ["P2:T1:R2"], [amount_row])
    answer["data"]["housingTypes"].append({"key": "h2", "complexName": "나래", "name": "84", "rowIds": ["P2:T1:R3"], "targets": ["t1"]})

    first = {field["path"] for field in model_supply(selected, answer).sheet["unresolvedFields"] if field["path"].startswith("leaseTerms")}

    assert bool(first) == (not confirmed)


@pytest.mark.parametrize("count, deposit, confirmed", [(6, 1000000, True), (9, 2000000, False)])
def test_values_under_another_block_s_heading_are_not_confirmed(count, deposit, confirmed):
    # 단지명 열 없이 블록 제목 아래 표를 둔 LH 공고(광주선운2). 두 블록에 이름이 같은 26A가 있다.
    header = ["주택형", "공급대상", "모집호수", "임대보증금(원)", "월임대료(원)"]
    selected = two_tables([header, ["26A", "청년", "6", "1,000,000", "10,000"]], [header, ["26A", "청년", "9", "2,000,000", "20,000"]])
    selected = dataclasses.replace(selected, supply_row_headings={
        row_id: "■ A-1블록" if row_id.startswith("P2") else "■ A-3블록" for row_id in selected.supply_row_ids})
    answer = cited(answer_for("청년", [2], ("WINNER", count), deposit=deposit, rent=deposit // 100), ["P2:T1:R2", "P3:T1:R2"], ["P3:T1:R2"])
    data = answer["data"]
    data["quotas"][0]["rowIds"] = ["P3:T1:R2"]
    data["housingTypes"][0].update(complexName="A-1블록", name="26A")
    data["housingTypes"].append({"key": "h2", "complexName": "A-3블록", "name": "26A", "rowIds": ["P3:T1:R2"], "targets": ["t1"]})
    data["quotas"].append({"kind": "WINNER", "count": 9, "members": [["h2", "t1"]], "rowIds": ["P3:T1:R2"]})
    data["leaseTerms"].append({"members": [["h2", "t1"]], "rentalDeposit": 2000000, "monthlyRent": 20000, "rowIds": ["P3:T1:R2"]})

    names = unresolved_names(model_supply(selected, answer)) & {"count", "rentalDeposit", "monthlyRent"}

    assert names == (set() if confirmed else {"count", "rentalDeposit", "monthlyRent"})


@pytest.mark.parametrize("amount_name, deposit, confirmed", [
    ("26.97A", 1000000, True), ("26", 1000000, True), ("26 (A,B)", 1000000, True), ("26형", 1000000, True), ("26B", 1000000, False),
    ("26.85B", 1000000, False), ("36A", 1000000, False)])
def test_amount_row_of_a_type_with_another_letter_is_not_confirmed(amount_name, deposit, confirmed):
    selected = two_tables([["단지명", "주택형", "모집호수"], ["가람", "26A", "6"]],
                          [["단지명", "주택형", "임대보증금(원)", "월임대료(원)"], ["가람", amount_name, "1,000,000", "10,000"]])
    answer = cited(answer_for("전체", [2], ("WINNER", 6), deposit=deposit, rent=10000), ["P2:T1:R2"], ["P3:T1:R2"])
    answer["data"]["housingTypes"][0]["name"] = "26A"

    assert bool({"rentalDeposit", "monthlyRent"} & unresolved_names(model_supply(selected, answer))) == (not confirmed)


PAGE_HEADER = ["단지명", "주택형", "공급대상", "모집호수", "전용면적(㎡)", "임대보증금(원)", "월임대료(원)", "비고"]
LAST_ROW = ["가람", "84", "청년", "30", "84.95", "1,000,000", "10,000", ""]


def continued_pages(cells, before=LAST_ROW, repeat_header=False, page=3):
    """2쪽 표가 다음 쪽 표(cells)로 이어진 입력"""
    selected = table_pages([PAGE_HEADER, ["나래", "59", "청년", "7", "59.97", "9,000,000", "90,000", ""], before], page=2)
    first = selected.supply_tables[0]
    second = tables.SupplyTable.of(page, 1, [PAGE_HEADER, *cells] if repeat_header else cells, None if repeat_header else first.columns, False)
    rows = [*first.rows, *second.rows]
    return dataclasses.replace(
        selected, supply_pages=[2, page], supply_tables=[first, second], supply_row_ids=frozenset(row.id for row in rows),
        supply_row_text={row.id: row.text for row in rows}, supply_row_values={row.id: row.values for row in rows})


def continued_answer(row, count, area, amounts, complex_name="가람", name="84", target="고령자"):
    """앞쪽 마지막 행과 다음 쪽의 행(row)을 함께 가리킨 답"""
    answer = cited(answer_for(target, [3], ("WINNER", count), deposit=amounts[0], rent=amounts[1]), ["P2:T1:R3", row], [row])
    answer["data"]["quotas"][0]["rowIds"] = [row]
    answer["data"]["housingTypes"][0].update(complexName=complex_name, name=name, exclusiveArea=area)
    return answer


CONTINUED_NUMBERS = {"count", "winner", "exclusiveArea", "rentalDeposit", "monthlyRent"}


@pytest.mark.parametrize("repeat_header", [False, True])
@pytest.mark.parametrize("blank", ["", None])
def test_first_row_of_a_continued_page_takes_the_names_above(repeat_header, blank):
    selected = continued_pages([[blank, blank, "고령자", "3", "84.95", "3,000,000", "30,000", ""],
                                ["다온", "84", "고령자", "4", "84.90", "4,000,000", "40,000", ""]], repeat_header=repeat_header)
    answer = continued_answer(f"P3:T1:R{1 + repeat_header}", 3, 84.95, (3000000, 30000))

    assert not CONTINUED_NUMBERS & unresolved_names(model_supply(selected, answer))


@pytest.mark.parametrize("first, answer, page, wrong", [
    # 합계 줄은 앞쪽 이름을 잇지 않는다.
    (["합계", "", "", "35", "", "", "", ""], {"count": 35, "area": 84.95, "amounts": (1000000, 10000)}, 3, {"count", "label"}),
    # 새 단지의 행은 앞쪽 단지의 면적을 잇지 않는다.
    (["다온", "39", "청년", "5", "", "3,000,000", "30,000", ""],
     {"count": 5, "area": 84.95, "amounts": (3000000, 30000), "complex_name": "다온", "name": "39", "target": "청년"}, 3, {"exclusiveArea"}),
    # 이어진 쪽이 아니면 앞 표의 이름을 잇지 않는다.
    (["", "", "고령자", "3", "84.95", "3,000,000", "30,000", ""], {"count": 3, "area": 84.95, "amounts": (3000000, 30000)}, 9, {"count"}),
])
def test_row_that_does_not_continue_the_page_above_does_not_take_its_cells(first, answer, page, wrong):
    selected = continued_pages([first, ["라온", "84", "고령자", "4", "84.90", "4,000,000", "40,000", ""]], page=page)

    assert wrong <= unresolved_names(model_supply(selected, continued_answer(f"P{page}:T1:R1", **answer)))


def test_complex_name_split_over_two_pages_is_one_complex():
    # GH 용인 영덕: 앞쪽 끝 행에 '용인', 다음 쪽 첫 행에 '영덕'이 적혔다.
    selected = continued_pages([["영덕", "", "", "", "", "", "", ""], [None, "", "고령자", "3", "84.95", "3,000,000", "30,000", ""],
                                ["다온", "84", "고령자", "4", "84.90", "4,000,000", "40,000", ""]], before=["용인", *LAST_ROW[1:]])
    answer = continued_answer("P3:T1:R2", 3, 84.95, (3000000, 30000), complex_name="용인 영덕")

    assert not {"count", "winner", "rentalDeposit", "monthlyRent"} & unresolved_names(model_supply(selected, answer))


@pytest.mark.parametrize("deposit, confirmed", [(1000000, True), (2000000, False)])
def test_amount_of_the_other_income_band_under_a_merged_target_cell_is_not_confirmed(deposit, confirmed):
    # LH 첨단: 대상 칸(청년)은 두 줄에 병합되고 소득 구분은 줄마다 적혔다.
    selected = split_pages([["단지명", "주택형", "공급대상", None, "모집호수", "임대보증금(원)", "월임대료(원)"],
                            ["가람", "84", "청 년", "소득(×)", "6", "1,000,000", "10,000"],
                            [None, None, None, "소득(○)", None, "2,000,000", "20,000"]])
    answer = answer_for("청년(소득 없음)", [2, 3], ("WINNER", 6), deposit=deposit, rent=deposit // 100)

    assert ({"rentalDeposit", "monthlyRent"} <= unresolved_names(model_supply(selected, answer))) == (not confirmed)


@pytest.mark.parametrize("name, count, confirmed", [("84A", 10, True), ("84A", 5, False), ("84B", 5, True), ("84B", 10, False)])
def test_count_of_another_house_type_under_a_merged_housing_type_cell_is_not_confirmed(name, count, confirmed):
    selected = split_pages([["단지명", "신청형", "주택타입", "모집호수"], ["가람", "84", "84A", "10"], [None, None, "84B", "5"]])
    answer = answer_for("전체", [2, 3], ("WINNER", count))
    answer["data"]["housingTypes"][0]["name"] = name

    assert ("count" not in unresolved_names(model_supply(selected, answer))) == confirmed


@pytest.mark.parametrize("title", ["■ A-3블록", "■ 임대조건(A-1블록, A-3블록)"])
def test_amount_table_shared_by_blocks_confirms_the_type_only_the_other_block_has(title):
    header = ["주택형", "모집호수"]
    selected = two_tables([header, ["26A", "6"]], [["주택형", "임대보증금(원)", "월임대료(원)"], ["26A", "1,000,000", "10,000"], ["36A", "2,000,000", "20,000"]])
    other = tables.SupplyTable.of(2, 2, [header, ["36A", "9"]], None, False)
    rows = {row.id: row for table in (*selected.supply_tables, other) for row in table.rows}
    selected = dataclasses.replace(
        selected, supply_tables=[selected.supply_tables[0], other, selected.supply_tables[1]], supply_row_ids=frozenset(rows),
        supply_row_text={key: row.text for key, row in rows.items()}, supply_row_values={key: row.values for key, row in rows.items()},
        supply_row_headings={key: {"P2:T1": "■ A-1블록", "P2:T2": "■ A-1블록 ■ A-3블록"}.get(key.rsplit(":", 1)[0], title) for key in rows})
    answer = cited(answer_for("전체", [2], ("WINNER", 6), deposit=1000000, rent=10000), ["P2:T1:R2"], ["P3:T1:R2"])
    data = answer["data"]
    data["housingTypes"][0].update(complexName="A-1블록", name="26A")
    data["housingTypes"].append({"key": "h2", "complexName": "A-3블록", "name": "36A", "rowIds": ["P2:T2:R2"], "targets": ["t1"]})
    data["quotas"].append({"kind": "WINNER", "count": 9, "members": [["h2", "t1"]], "rowIds": ["P2:T2:R2"]})
    data["leaseTerms"].append({"members": [["h2", "t1"]], "rentalDeposit": 2000000, "monthlyRent": 20000, "rowIds": ["P3:T1:R3"]})

    assert not {"rentalDeposit", "monthlyRent", "count"} & unresolved_names(model_supply(selected, answer))


@pytest.mark.parametrize("second, confirmed", [((20000000, 200000), True), ((10000000, 100000), False)])
def test_amount_of_one_home_copied_to_the_home_sharing_its_count_is_not_confirmed(second, confirmed):
    # 모집 칸 하나를 49A와 49B가 함께 쓴다. 두 집의 금액이 같게 나오면 한 단위로 묶이지만 원문의 금액은 집마다 다르다.
    selected = table_pages([["단지명", "주택형", "전용면적(㎡)", "모집호수", "임대보증금(원)", "월임대료(원)"],
                            ["가람", "49A", "49.1", "70", "10,000,000", "100,000"], [None, "49B", "49.5", None, "20,000,000", "200,000"]], page=2)
    amounts = [(10000000, 100000), second]
    answer = {"data": {
        "housingTypes": [{"key": "h1", "complexName": "가람", "name": "49A", "exclusiveArea": 49.1, "rowIds": ["P2:T1:R2"]},
                         {"key": "h2", "complexName": "가람", "name": "49B", "exclusiveArea": 49.5, "rowIds": ["P2:T1:R3", "P2:T1:R2"]}],
        "targets": [{"key": "t1", "label": "전체"}],
        "quotas": [{"kind": "WINNER", "count": 70, "members": [["h1", "t1"], ["h2", "t1"]], "rowIds": ["P2:T1:R2"]}],
        "leaseTerms": [{"members": [[f"h{at}", "t1"]], "rentalDeposit": deposit, "monthlyRent": rent, "rowIds": [f"P2:T1:R{at + 1}"]}
                       for at, (deposit, rent) in enumerate(amounts, 1)]}}

    assert {"rentalDeposit", "monthlyRent"} & unresolved_names(model_supply(selected, answer)) \
        == (set() if confirmed else {"rentalDeposit", "monthlyRent"})


@pytest.mark.parametrize("general, elderly, wrong", [(150, 5, set()), (155, 5, {155}), (150, 155, {155})])
def test_total_of_target_columns_is_not_confirmed_as_the_count_two_applicant_groups_share(general, elderly, wrong):
    # SH 영구임대: 모집호수를 대상별 열로 나누고, 일반의 150은 수급자와 그 밖의 신청자가 함께 쓴다. 39의 답이 단지명을 이으려고
    # 25의 행도 가리켜 코드가 수량 행을 하나로 정하지 못한다.
    selected = split_pages([["단지명", "주택형", "모집호수", None, None], [None, None, "계", "일반", "무장애 고령자"], ["가람", "25", "33", "30", "3"],
                            [None, "39", "155", "150", "5"]])
    counts = {"일반": general, "무장애 고령자": elderly}
    targets = [{"key": f"t{at}", "label": label, "applicationCondition": condition}
               for at, (label, condition) in enumerate((label, condition) for label in counts for condition in ("수급자", "그 밖의 신청자"))]
    answer = {"data": {
        "housingTypes": [{"key": "h1", "complexName": "가람", "name": "39", "rowIds": ["P2:T1:R4", "P2:T1:R3"], "targets": [target["key"] for target in targets]}],
        "targets": targets,
        "quotas": [{"kind": "WINNER", "count": count, "members": [["h1", target["key"]] for target in targets if target["label"] == label],
                    "rowIds": ["P2:T1:R4"]} for label, count in counts.items()]}}

    sheet = model_supply(selected, answer).sheet

    assert [quota["count"] for quota in sheet["quotas"]] == [general, elderly]
    assert {sheet["quotas"][at]["count"] for at in range(2) if f"quotas[{at}].count" in {field["path"] for field in sheet["unresolvedFields"]}} == wrong


def test_count_of_a_target_column_the_answer_left_out_does_not_go_to_the_other_targets():
    # 답에 무장애 고령자가 없다. 계 155와의 차이 5를 일반이 함께 쓰는 나머지 모집수로 싣지 않는다.
    selected = split_pages([["단지명", "주택형", "모집호수", None, None], [None, None, "계", "일반", "무장애 고령자"], ["가람", "25", "155", "150", "5"]])
    answer = {"data": {
        "housingTypes": [{"key": "h1", "complexName": "가람", "name": "25", "rowIds": ["P2:T1:R3"], "targets": ["t1", "t2"]}],
        "targets": [{"key": "t1", "label": "일반", "applicationCondition": "수급자"}, {"key": "t2", "label": "일반", "applicationCondition": "그 밖의 신청자"}],
        "quotas": [{"kind": "WINNER", "count": 155, "members": [["h1", "t1"], ["h1", "t2"]], "rowIds": ["P2:T1:R3"]}]}}

    result = model_supply(selected, answer)

    assert [quota["count"] for quota in result.sheet["quotas"]] == [150]
    assert "winner" in unresolved_names(result)
    assert result.warnings == ["원본 2쪽 표의 모집 줄이 추출 결과에 없을 수 있음: 가람 25 무장애 고령자"]


@pytest.mark.parametrize("count, confirmed", [(300, True), (450, False)])
def test_count_of_another_complex_named_in_the_housing_type_column_is_not_confirmed(count, confirmed):
    # LH 전주평화: 공급표는 '주택형' 열에 단지 이름을 적는다. 4단지의 답이 1단지 행도 함께 가리킨다.
    selected = two_tables([["주택형", "전용면적(㎡)", "모집호수"], ["전주 평화 1단지", "26.37", "450"], ["전주 평화 4단지", "26.37", "300"]],
                          [["단지명", "주택형", "임대보증금(원)", "월임대료(원)"], ["전주 평화 1단지", "26.37", "2,500,000", "50,000"],
                           ["전주 평화 4단지", "26.37", "2,603,000", "51,760"]])
    answer = cited(answer_for("전체", [2, 3], ("WINNER", count), deposit=2603000, rent=51760), ["P2:T1:R2", "P2:T1:R3", "P3:T1:R3"], ["P3:T1:R3"])
    data = answer["data"]
    data["housingTypes"][0].update(complexName="전주 평화 4단지", name="26.37", exclusiveArea=26.37)
    data["housingTypes"].append({"key": "h2", "complexName": "전주 평화 1단지", "name": "26.37", "exclusiveArea": 26.37,
                                 "rowIds": ["P2:T1:R2", "P3:T1:R2"], "targets": ["t1"]})
    data["quotas"].append({"kind": "WINNER", "count": 450, "members": [["h2", "t1"]], "rowIds": ["P2:T1:R2"]})

    result = model_supply(selected, answer)

    assert [quota["count"] for quota in result.sheet["quotas"]] == [count, 450]
    assert (unresolved_names(result) & {"count", "winner"} == set()) == confirmed


def test_names_met_one_by_one_in_rows_of_other_homes_do_not_confirm_the_count():
    # SH 180번: 49 주거약자의 답이 49 일반 행과 59 주거약자 행만 가리킨다. 49도 주거약자도 적혀 있지만 49 주거약자의 행은 없다.
    selected = table_pages([["단지명", "주택형", "공급대상", "모집호수"], ["가람", "49", "일반", "6"], ["가람", "49", "주거약자", "4"],
                            ["가람", "59", "일반", "9"], ["가람", "59", "주거약자", "2"]], page=2)
    targets = [{"key": "t1", "label": "일반"}, {"key": "t2", "label": "주거약자"}]
    answer = {"data": {
        "housingTypes": [{"key": f"h{name}", "complexName": "가람", "name": name, "rowIds": [f"P2:T1:R{row}" for row in rows], "targets": ["t1", "t2"]}
                         for name, rows in (("49", [2]), ("59", [4, 5]))],
        "targets": targets,
        "quotas": [{"kind": "WINNER", "count": count, "members": [[home, target]], "rowIds": [f"P2:T1:R{row}"]}
                   for home, target, count, row in (("h49", "t1", 6, 2), ("h49", "t2", 6, 5), ("h59", "t1", 9, 4), ("h59", "t2", 2, 5))]}}

    result = model_supply(selected, answer)

    names = {item["key"]: item["name"] for item in result.sheet["housingTypes"]} | {item["key"]: item["label"] for item in result.sheet["targets"]}
    wrong = [at for at, quota in enumerate(result.sheet["quotas"]) if [names[key] for key in quota["members"][0].values()] == ["49", "주거약자"]]
    assert [result.sheet["quotas"][at]["count"] for at in wrong] == [6]
    assert {f"quotas[{at}].count" for at in wrong} <= {field["path"] for field in result.sheet["unresolvedFields"]}


def missing_reasons(result):
    return {field["path"].rsplit(".", 1)[-1] for field in result.sheet["unresolvedFields"] if field["reason"].startswith("원문 표에는")}


@pytest.mark.parametrize("cell, count, told", [("3", 3, set()), ("3호", None, {"winner"}), ("-", None, set()), ("", None, set())])
def test_recruitment_count_the_answer_left_out_is_filled_or_told(cell, count, told):
    selected = table_pages([["단지명", "주택형", "공급대상", "모집호수", "예비자"], ["가람", "84", "청년", cell, "5"], ["가람", "84", "고령자", "7", "9"]], page=2)
    result = model_supply(selected, answer_for("청년", [2], ("RESERVE", 5)))

    assert next((quota["count"] for quota in result.sheet["quotas"] if quota["kind"] == "WINNER"), None) == count
    assert missing_reasons(result) == told


def test_recruitment_count_is_told_for_every_home_and_target_that_lost_it():
    # 병합된 모집 칸을 함께 쓰는 49A·49B, 임대조건표만 가리켜 모집 줄을 놓친 대상도 저마다 알린다.
    merged = table_pages([["단지명", "주택형", "전용면적(㎡)", "모집호수"], ["가람", "49A", "49.1", "70"], [None, "49B", "49.5", None]], page=2)
    homes = {"data": {"targets": [], "quotas": [], "housingTypes": [
        {"key": f"h{at}", "complexName": "가람", "name": name, "exclusiveArea": area, "rowIds": [f"P2:T1:R{at}"]}
        for at, name, area in ((2, "49A", 49.1), (3, "49B", 49.5))]}}
    apart = two_tables([*COUNTS_BY_TARGET, ["나래", "84", "청년", "9"]],
                       [["단지명", "주택형", "공급대상", "임대보증금(원)", "월임대료(원)"], ["가람", "84", "청년", "1,000,000", "10,000"]])
    pointing_at_amounts = cited(answer_for("청년", [2], deposit=1000000, rent=10000), ["P3:T1:R2"], ["P3:T1:R2"])

    def told(result):
        return [field["path"] for field in result.sheet["unresolvedFields"] if field["path"].endswith(".winner")]

    assert told(model_supply(merged, homes)) == ["cells[0].winner", "cells[1].winner"]
    assert told(model_supply(apart, pointing_at_amounts)) == ["cells[0].winner"]


def test_recruitment_count_another_number_tells_is_not_told_again():
    # 공통 수량이 두 대상의 모집수를 말하고, 예비자만 뽑는 표에서는 예비자 수가 모집수를 말한다.
    shared = split_pages([["단지명", "주택형", "공급대상", "모집호수"], ["가람", "84", "청년", "30"], [None, None, "고령자", None]])
    answer = {"data": {"housingTypes": [{"key": "h1", "complexName": "가람", "name": "84", "rowIds": ["P2:T1:R2", "P2:T1:R3"], "targets": ["t1", "t2"]}],
                       "targets": [{"key": "t1", "label": "청년"}, {"key": "t2", "label": "고령자"}],
                       "quotas": [{"kind": "WINNER", "count": 30, "members": [["h1", "t1"], ["h1", "t2"]], "rowIds": ["P2:T1:R2"]}]}}
    reserve_only = table_pages([["단지명", "주택형", "공급대상", "예비자 모집호수"], ["가람", "84", "청년", "5"]], page=2)

    assert not missing_reasons(model_supply(shared, answer))
    assert not missing_reasons(model_supply(reserve_only, answer_for("청년", [2], ("RESERVE", 5))))


def test_home_of_a_table_without_counts_left_without_a_count_is_told():
    # SH 도전숙: 수량 열이 없는 호수별 표는 집 한 줄이 모집 1호다.
    answer = wing_answer()
    del answer["data"]["quotas"][1]

    result = model_supply(wing_pages(declared_total=2), answer)

    assert len(result.sheet["quotas"]) == 1
    assert "winner" in missing_reasons(result) | unresolved_names(result)


@pytest.mark.parametrize("areas, area, told", [((39.3, 39.3), 39.3, False), ((39.3, 39.46), 39.3, True)])
def test_area_of_nameless_house_types_stays_on_the_housing_type(areas, area, told):
    # LH 대전산내: 한 형에 면적이 다른 두 줄이 있고 모델은 이름 없는 세부 주택형으로 면적만 냈다.
    selected = table_pages([["단지명", "주택형", "공급대상", "모집호수", "전용면적(㎡)"], ["가람", "39", "청년", "70", "39.30"], ["가람", "39", "청년", "4", "39.46"]], page=2)
    answer = answer_for("청년", [2, 3], ("WINNER", 70))
    answer["data"]["housingTypes"][0].update(name="39", houseTypes=[{"name": None, "exclusiveArea": value} for value in areas])

    result = model_supply(selected, answer)

    assert [housing_type["exclusiveArea"] for housing_type in result.sheet["housingTypes"]] == [area]
    assert any(field["reason"].startswith("이름 없는 세부 주택형") for field in result.sheet["unresolvedFields"]) == told


def test_area_the_answer_left_out_is_filled_or_told():
    header = ["단지명", "주택형", "공급대상", "모집호수", "전용면적(㎡)"]
    answer = answer_for("청년", [2, 3], ("WINNER", 70))
    one = model_supply(table_pages([header, ["가람", "84", "청년", "70", "84.95"], ["가람", "84", "고령자", "4", "84.95"]], page=2), answer)
    two = model_supply(table_pages([header, ["가람", "84", "청년", "70", "84.95"], ["가람", "84", "고령자", "4", "84.90"]], page=2), answer)

    assert one.sheet["housingTypes"][0]["exclusiveArea"] == 84.95
    assert two.sheet["housingTypes"][0]["exclusiveArea"] is None and "exclusiveArea" in unresolved_names(two)


BUNDLED = [["공급형별", "공급계층", "우선공급", "일반공급", "주거전용(㎡)", "주거공용(㎡)", "입주예정"],
           ["16A", "대학생", "19", "39", "16.37", "11.2684", "'28.02"],
           [None, "청년", "19", None, None, None, None],
           [None, "기존거주자 (철거민)", "1", "-", None, None, None],
           ["26 A/B/C", "고령자", "1", "1", "(A)26.01 (B)26.10 (C)26.70", "18.0465 19.3184 18.2843", None],
           [None, "주거급여수급자", "21", "21", None, None, None]]


def bundled_answer(**subtype):
    """LH 49번 답. 입주예정 칸이 첫 행부터 병합돼 있어 모든 주택형이 첫 행을 근거로 적는다."""
    return {"data": {
        "housingTypes": [{"key": "h1", "name": "16A", "exclusiveArea": 16.37, "commonArea": 11.2684, "rowIds": ["P2:T1:R2"], "targets": ["t1", "t2", "t3"]},
                         {"key": "h2", "name": "26 A/B/C", "rowIds": ["P2:T1:R5", "P2:T1:R2"], "targets": ["t4", "t5"], "houseTypes": [
                             {"name": "26A", "exclusiveArea": 26.01, "commonArea": 18.0465},
                             {"name": "26B", "exclusiveArea": 26.1, "commonArea": 19.3184, **subtype},
                             {"name": "26C", "exclusiveArea": 26.7, "commonArea": 18.2843}]}],
        "targets": [{"key": f"t{at}", "label": label} for at, label in enumerate(("대학생", "청년", "기존거주자 (철거민)", "고령자", "주거급여수급자"), 1)],
        "quotas": [{"kind": "WINNER", "count": count, "members": members, "rowIds": [f"P2:T1:R{row}"]} for count, members, row in (
            (19, [["h1", "t1"]], 2), (19, [["h1", "t2"]], 3), (39, [["h1", "t1"], ["h1", "t2"]], 2), (1, [["h1", "t3"]], 4),
            (1, [["h2", "t4"]], 5), (1, [["h2", "t4"]], 5), (21, [["h2", "t5"]], 6), (21, [["h2", "t5"]], 6))]}}


def test_row_cited_only_for_a_merged_cell_does_not_hide_the_counts_of_its_housing_type():
    result = model_supply(table_pages(BUNDLED, page=2), bundled_answer())

    assert [quota["count"] for quota in result.sheet["quotas"] if quota["kind"] == "WINNER"] == [77, 1, 2, 42]
    assert not [finding for finding in result.sheet["unresolvedFields"] if finding["path"].endswith(".count")]


@pytest.mark.parametrize("subtype, unresolved", [
    ({}, []),
    # 26C의 공용면적을 26B에 적었다.
    ({"commonArea": 18.2843}, ["housingTypes[1].houseTypes[1].commonArea"]),
    ({"exclusiveArea": 26.7}, ["housingTypes[1].houseTypes[1].exclusiveArea"]),
    ({"name": "26D"}, ["housingTypes[1].houseTypes", "housingTypes[1].houseTypes[1].commonArea", "housingTypes[1].houseTypes[1].exclusiveArea"]),
])
def test_subtypes_written_together_in_one_cell_are_checked_in_the_order_of_their_labels(subtype, unresolved):
    result = model_supply(table_pages(BUNDLED, page=2), bundled_answer(**subtype))

    assert sorted(finding["path"] for finding in result.sheet["unresolvedFields"] if "houseTypes" in finding["path"]) == unresolved


def test_income_split_targets_named_as_in_the_amount_table_still_share_the_row_of_the_count_table():
    # LH 49번: 공급표는 청년 한 줄, 임대조건표는 대학생·청년(소득無)과 청년(소득有) 두 줄이다.
    amounts = [["공급형별", "공급계층", "임대보증금(원)", "월임대료(원)"], ["16A", "대학생·청년(소득無)", "31,994,000", "138,640"],
               [None, "청년(소득有)", "33,876,000", "146,790"], [None, "기존거주자 (철거민)", "37,640,000", "163,100"]]
    answer = {"data": {
        "housingTypes": [{"key": "h1", "name": "16A", "rowIds": ["P2:T1:R2"], "targets": ["t1", "t2", "t3", "t4"]}],
        "targets": [{"key": "t1", "label": "대학생"}, {"key": "t2", "label": "청년", "applicationCondition": "소득 없음"},
                    {"key": "t3", "label": "청년", "applicationCondition": "소득 있음"}, {"key": "t4", "label": "기존거주자 (철거민)"}],
        "quotas": [{"kind": "WINNER", "count": count, "members": [["h1", key] for key in keys], "rowIds": [f"P2:T1:R{row}"]}
                   for count, keys, row in ((19, ["t1"], 2), (19, ["t2", "t3"], 3), (39, ["t1", "t2", "t3"], 2), (1, ["t4"], 4))],
        "leaseTerms": [{"members": [["h1", key] for key in keys], "rentalDeposit": deposit, "monthlyRent": rent, "rowIds": [f"P3:T1:R{row}"]}
                       for keys, deposit, rent, row in ((["t1", "t2"], 31994000, 138640, 2), (["t3"], 33876000, 146790, 3), (["t4"], 37640000, 163100, 4))]}}

    result = model_supply(two_tables([row[:4] for row in BUNDLED[:4]], amounts), answer)

    assert [(quota["count"], len(quota["members"])) for quota in result.sheet["quotas"]] == [(77, 3), (1, 1)]
    assert not [finding for finding in result.sheet["unresolvedFields"] if finding["path"].endswith(".count")]


def same_name_answer(*homes):
    """이름이 같은 주택형 두 줄(LH 46번 대전산내). homes는 (전용면적, 건설세대수, 가군 보증금, 가군 월임대료, 나군 보증금, 나군 월임대료)다."""
    return {"data": {
        "housingTypes": [{"key": f"h{at}", "complexName": "산내", "name": "39", "exclusiveArea": area, "constructedHouseholdCount": built,
                          "rowIds": [f"P2:T1:R{at}"], "targets": ["가군", "나군"]} for at, (area, built, *_) in enumerate(homes, 2)],
        "targets": [{"key": key, "label": key} for key in ("가군", "나군")],
        "quotas": [{"kind": "WINNER", "count": 70, "members": [[home, key] for home in ("h2", "h3") for key in ("가군", "나군")], "rowIds": ["P2:T1:R2"]}],
        "leaseTerms": [{"members": [[f"h{at}", key]], "rentalDeposit": deposit, "monthlyRent": rent, "rowIds": [f"P3:T1:R{at + 1}"]}
                       for at, (_, _, *prices) in enumerate(homes, 2) for key, deposit, rent in (("가군", *prices[:2]), ("나군", *prices[2:]))]}}


def same_name_tables():
    """주택형 칸(39)과 모집 칸(70)은 병합되고 전용면적·건설세대수·금액은 줄마다 다르다."""
    selected = two_tables([["단지명", "주택형", "건설 세대수", "전용면적(㎡)", "모집호수"], ["산내", "39", "204", "39.30", "70"], [None, None, "420", "39.69", None]],
                          [["단지명", "주택형", "가군(생계·의료급여수급자 등)", None, "나군(일반 등)", None],
                           [None, None, "임대보증금(원)", "월임대료(원)", "임대보증금(원)", "월임대료(원)"],
                           ["산내", "39", "4,176,000", "83,080", "9,669,000", "133,590"], [None, None, "4,217,000", "83,910", "9,765,000", "134,920"]])
    return dataclasses.replace(selected, supply_row_target_values={
        row.id: row.target_values for table in selected.supply_tables for row in table.rows if row.target_values})


FIRST, SECOND = (39.3, 204, 4176000, 83080, 9669000, 133590), (39.69, 420, 4217000, 83910, 9765000, 134920)


def test_rows_of_one_merged_type_name_with_different_areas_stay_two_housing_types():
    sheet = model_supply(same_name_tables(), same_name_answer(FIRST, SECOND)).sheet

    areas = {home["key"]: (home["name"], home["exclusiveArea"], home["constructedHouseholdCount"]) for home in sheet["housingTypes"]}
    assert [(*areas[term["members"][0]["housingType"]], term["rentalDeposit"], term["monthlyRent"]) for term in sheet["leaseTerms"]] == [
        ("39", 39.3, 204, 4176000, 83080), ("39", 39.3, 204, 9669000, 133590),
        ("39", 39.69, 420, 4217000, 83910), ("39", 39.69, 420, 9765000, 134920)]
    assert [(quota["count"], len(quota["members"])) for quota in sheet["quotas"]] == [(70, 4)]


@pytest.mark.parametrize("second, told", [
    # 둘째 줄의 면적이 원문과 다르거나 없으면 다른 주택형이라고 하지 못한다. 한 칸에 모인 금액이 다르면 하나만 남으므로 알린다.
    ((None, None, *FIRST[2:]), set()),
    ((39.99, None, *FIRST[2:]), set()),
    ((None, None, *SECOND[2:]), {"rentalDeposit", "monthlyRent"}),
])
def test_same_named_types_without_their_own_areas_are_one_and_a_lost_amount_is_told(second, told):
    result = model_supply(same_name_tables(), same_name_answer(FIRST, second))

    assert [home["name"] for home in result.sheet["housingTypes"]] == ["39"]
    assert [term["rentalDeposit"] for term in result.sheet["leaseTerms"]] == [4176000, 9669000]
    assert {finding["path"].rsplit(".", 1)[-1] for finding in result.sheet["unresolvedFields"] if "다른 줄" in finding["reason"]} == told


def test_subtype_area_comes_from_the_row_of_its_own_housing_type():
    # 26 A/B/C가 병합된 칸 때문에 36 A/B 줄도 가리켰다. 두 줄에 모두 (A)와 (B)가 있다.
    rows = [["공급형별", "공급계층", "모집호수", "주거전용(㎡)"], ["26 A/B", "고령자", "2", "(A)26.01 (B)26.10"], ["36 A/B", "고령자", "3", "(A)36.02 (B)36.19"]]

    def areas(**area):
        answer = {"data": {"housingTypes": [{"key": "h1", "name": "26 A/B", "rowIds": ["P2:T1:R2", "P2:T1:R3"], "targets": ["t"],
                                             "houseTypes": [{"name": "26A", **area}, {"name": "26B"}]}],
                           "targets": [{"key": "t", "label": "고령자"}],
                           "quotas": [{"kind": "WINNER", "count": 2, "members": [["h1", "t"]], "rowIds": ["P2:T1:R2"]}]}}
        sheet = model_supply(table_pages(rows, page=2), answer).sheet
        return [house["exclusiveArea"] for house in sheet["housingTypes"][0]["houseTypes"]], \
            [finding["path"] for finding in sheet["unresolvedFields"] if finding["path"].endswith("exclusiveArea")]

    assert areas() == ([26.01, 26.1], [])
    assert areas(exclusiveArea=36.02) == ([36.02, 26.1], ["housingTypes[0].houseTypes[0].exclusiveArea"])


# 대구 분양전환 예비입주자 공고의 공급표(3쪽)와 임대조건표(4쪽): 임대조건표는 59A와 59B의 금액이 세로로 한 칸이다.
MERGED_LEASE_SUPPLY = [["단지명", "주택형", "전용면적", "금회 모집호수"],
                       ["호정", "059.9000A", "59.98", "125"],
                       [None, "059.9000B", "59.93", "25"]]
MERGED_LEASE_AMOUNTS = [["단지명", "주택형", "임대보증금(원)", "월임대료(원)", "전환가능 보증금 한도액(원)"],
                        ["호정", "059.9000A", "46,415,000", "485,740", "(+) 69,000,000"],
                        [None, "059.9000B", None, None, None],
                        [None, "074.9700A", "55,620,000", "597,400", "(+) 86,000,000"]]


def merged_lease_pages():
    return several_tables_pages(tables.SupplyTable.of(3, 1, MERGED_LEASE_SUPPLY, None, False),
                                tables.SupplyTable.of(4, 1, MERGED_LEASE_AMOUNTS, None, False))


def merged_lease_answer(lease_rows, members=("h0", "h1"), amounts=(46415000, 485740, 69000000)):
    homes = [("059.9000A", 125, "P3:T1:R2"), ("059.9000B", 25, "P3:T1:R3")]
    deposit, rent, converted = amounts
    return {"data": {
        "housingTypes": [{"key": f"h{at}", "complexName": "호정", "name": name, "rowIds": [row], "targets": ["t1"]}
                         for at, (name, _, row) in enumerate(homes)],
        "targets": [{"key": "t1", "label": "전체"}],
        "quotas": [{"kind": "WINNER", "count": count, "members": [[f"h{at}", "t1"]], "rowIds": [row]}
                   for at, (_, count, row) in enumerate(homes)],
        "leaseTerms": [{"members": [[home, "t1"] for home in members], "rentalDeposit": deposit, "monthlyRent": rent,
                        "convertedDeposit": converted, "rowIds": lease_rows}]}}


def test_amounts_merged_over_two_housing_types_confirm_both_when_the_answer_cites_only_the_first_row():
    result = model_supply(merged_lease_pages(), merged_lease_answer(["P4:T1:R2"]))

    assert {(lease["rentalDeposit"], lease["monthlyRent"], lease["convertedDeposit"]) for lease in result.sheet["leaseTerms"]} \
        == {(46415000, 485740, 69000000)}
    assert not unresolved_names(result) & {"rentalDeposit", "monthlyRent", "convertedDeposit"}


def test_amounts_of_another_housing_type_are_not_confirmed_by_the_cited_row():
    # 병합되지 않은 옆 주택형(74A)의 줄을 가리킨 금액은 59A·59B의 금액으로 확인되지 않는다.
    result = model_supply(merged_lease_pages(), merged_lease_answer(["P4:T1:R4"], amounts=(55620000, 597400, 86000000)))

    assert {"rentalDeposit", "monthlyRent"} <= unresolved_names(result)


@pytest.mark.parametrize("cell, answered, kept", [
    # 부산모라 1블록: 표 인식이 증액(+)·감액(-) 두 줄을 한 칸으로 합쳤다.
    ("13,000,000 19,000,000", 13_000_000, 13_000_000),
    ("13,000,000 19 000 000", 13_000_000, 13_000_000),
    # 감액 한도와, 그 칸에 없는 금액(전환한 뒤의 보증금 총액)은 지금처럼 비운다.
    ("13,000,000 (-) 19,000,000", 19_000_000, None),
    ("13,000,000 19,000,000", 39_712_000, None),
    # 총액이 같은 칸에 합쳐 읽혔거나 감액이라고 적힌 금액도 증액 한도가 아니다.
    ("13,000,000 39,712,000", 39_712_000, None),
    ("13,000,000 39,712,000", 13_000_000, 13_000_000),
    ("13,000,000 감액 19,000,000", 19_000_000, None),
    ("13,000,000 △19,000,000", 19_000_000, None),
    # 한도액 칸에 감액 한도만 적었다. 숫자만 견주면 증액 한도로 확인돼 그대로 공개된다.
    ("△ 19,000,000", 19_000_000, None),
    ("감액 19,000,000", 19_000_000, None),
])
def test_conversion_limit_written_beside_another_amount_is_kept_for_review(cell, answered, kept):
    selected = split_pages([["단지명", "주택형", "모집호수", "임대보증금(원)", "월임대료(원)", "전환가능 보증금 한도액(원)"],
                            ["가람", "44A", "9", "26,712,000", "248,040", cell]])
    answer = split_answer("P2:T1:R2", "44A", [("WINNER", "전체", 9)], lease=[("전체", 26712000, 248040)])
    answer["data"]["leaseTerms"][0]["convertedDeposit"] = answered

    result = model_supply(selected, answer)

    assert result.sheet["leaseTerms"][0]["convertedDeposit"] == kept
    assert "convertedDeposit" in unresolved_names(result)


@pytest.mark.parametrize("answered, total, confirmed", [
    (13_000_000, "39,712,000 7 712 000", True),
    # 감액 한도를 답했거나, 총액이 보증금과 한도의 합이 아니면 어느 줄의 한도인지 여전히 모른다.
    (19_000_000, "39,712,000 7 712 000", False),
    (13_000_000, "39,721,000 7 712 000", False),
])
def test_conversion_limit_that_adds_up_to_the_full_conversion_deposit_is_confirmed(answered, total, confirmed):
    # 부산모라 1블록 44A 3구간: 두 줄이 합쳐 읽혔지만 26,712,000 + 13,000,000 = 39,712,000이라 증액 한도는 13,000,000이다.
    selected = split_pages([["단지명", "주택형", "모집호수", "임대보증금(원)", "월임대료(원)", "전환가능 보증금 한도액(원)", "최대전환 시 임대보증금(원)"],
                            ["가람", "44A", "9", "26,712,000", "248,040", "13,000,000 19,000,000", total]])
    answer = split_answer("P2:T1:R2", "44A", [("WINNER", "전체", 9)], lease=[("전체", 26712000, 248040)])
    answer["data"]["leaseTerms"][0]["convertedDeposit"] = answered

    result = model_supply(selected, answer)

    assert result.sheet["leaseTerms"][0]["convertedDeposit"] == answered
    assert ("convertedDeposit" not in unresolved_names(result)) is confirmed


@pytest.mark.parametrize("cell, answered, kept", [("39,712,000 7,712,000", 39_712_000, None), ("39,712,000 7,712,000", 7_712_000, None)])
def test_full_conversion_deposits_read_as_one_cell_are_not_a_conversion_limit(cell, answered, kept):
    selected = split_pages([["단지명", "주택형", "모집호수", "임대보증금(원)", "월임대료(원)", "최대전환 시 임대보증금(원)"],
                            ["가람", "44A", "9", "26,712,000", "248,040", cell]])
    answer = split_answer("P2:T1:R2", "44A", [("WINNER", "전체", 9)], lease=[("전체", 26712000, 248040)])
    answer["data"]["leaseTerms"][0]["convertedDeposit"] = answered

    assert model_supply(selected, answer).sheet["leaseTerms"][0]["convertedDeposit"] == kept


@pytest.mark.parametrize("answered, held", [(19_000_000, True), (13_000_000, False)])
def test_a_conversion_limit_left_unconfirmed_holds_the_automatic_publication(answered, held):
    # 합쳐 읽힌 칸의 감액 한도(19,000,000)를 답했다. 화면에는 남기지만 사람이 확인하기 전에 증액 한도로 공개하지 않는다.
    selected = split_pages([["단지명", "주택형", "모집호수", "임대보증금(원)", "월임대료(원)", "전환가능 보증금 한도액(원)", "최대전환 시 임대보증금(원)"],
                            ["가람", "44A", "9", "26,712,000", "248,040", "13,000,000 19,000,000", "39,712,000 7,712,000"]])
    answer = split_answer("P2:T1:R2", "44A", [("WINNER", "전체", 9)], lease=[("전체", 26712000, 248040)])
    answer["data"]["leaseTerms"][0]["convertedDeposit"] = answered
    sheet = model_supply(selected, answer).sheet

    reasons = publication.held_by_extraction({"supplySheet": sheet}, ["원문"], [])
    assert sheet["leaseTerms"][0]["convertedDeposit"] == answered
    assert any("전환보증금" in reason for reason in reasons) is held


@pytest.mark.parametrize("priority", ["우선공급", "우선공급(신혼부부)", "우선공급 (다자녀 등)"])
def test_priority_and_general_columns_add_up_to_the_recruits(priority):
    selected = split_pages([["단지명", "주택형", "모집호수", None], [None, None, priority, "일반공급"], ["가람", "44A", "3", "5"]])

    result = model_supply(selected, split_answer("P2:T1:R3", "44A", [("WINNER", "전체", 8)]))

    assert counts_by_label(result) == {("WINNER", "전체"): 8}
    assert unresolved_names(result) <= {"complexName", "reserve"}


def test_recruits_beside_the_reserves_left_over_are_new_reserves():
    # 화성동탄2 분양전환 예비입주자 공고: 건설호수 | 잔여예비자 | 모집자수
    selected = split_pages([["단지명", "주택형", "건설호수", "잔여예비자", "모집자수"], ["동탄2 A40BL", "074.9900A", "272", "3", "2"]])

    result = model_supply(selected, split_answer("P2:T1:R2", "074.9900A", [("WINNER", "전체", 2), ("RESERVE", "전체", 2)]))

    assert counts_by_label(result) == {("WINNER", "전체"): 2, ("RESERVE", "전체"): 2}
    assert unresolved_names(result) <= {"complexName"}
    leftover = model_supply(selected, split_answer("P2:T1:R2", "074.9900A", [("WINNER", "전체", 3)]))
    assert unresolved_names(leftover) & {"winner", "count"}


def test_a_narrow_box_after_a_reserve_table_does_not_stop_the_extraction():
    # 화성동탄2 분양전환 공고 4쪽: 공급표 바로 아래 안내 상자가 앞 표의 열 위치를 이어받는데 칸 수는 더 적다.
    supply = tables.SupplyTable.of(4, 2, [["단지명", "주택형", "건설호수", "잔여예비자", "금회 예비입주자 모집"],
                                          ["동탄2 A40BL", "074.9900A", "272", "3", "2"]], None, False)
    box = tables.SupplyTable.of(4, 3, [["구 분", "주택공급 개요"], ["유 의 사 항", "양도나 전대가 가능) "]], supply.columns, False)
    assert box.columns == supply.columns

    result = model_supply(several_tables_pages(supply, box),
                          split_answer("P4:T2:R2", "074.9900A", [("WINNER", "전체", 2), ("RESERVE", "전체", 2)]))

    assert counts_by_label(result) == {("WINNER", "전체"): 2, ("RESERVE", "전체"): 2}


@pytest.mark.parametrize(("targets", "sharing", "unconfirmed"), [
    ([("청년", "소득 無"), ("청년", "소득 有"), ("고령자", None)], 2, False),
    ([("청년", "소득 無"), ("고령자", None)], 1, True),  # 답에 없는 대상의 줄이면 15명을 청년(소득無) 혼자의 수로 확인하지 않는다.
    ([("청년", "소득 無"), ("청년", "소득 有"), ("고령자", None)], 1, True),  # 답에 있어도 15명을 함께 쓴다고 하지 않았으면 마찬가지다.
], ids=["shared", "left-out", "not-shared"])
def test_a_target_line_inside_the_merged_cells_belongs_to_the_housing_type_even_when_its_row_is_not_cited(targets, sharing, unconfirmed):
    # LH 398번 경북의성 26A: 청년(소득有) 줄은 대상 이름뿐이고 나머지 칸이 윗줄과 병합돼, 모델이 그 줄만 근거에서 빠뜨렸다.
    selected = table_pages([["단지명", "공급형별", "공급대상", "금회모집 예비자수", "주거전용"], ["경북의성", "26A", "청년 (소득無)", "15", "26.44"],
                            [None, None, "청년 (소득有)", None, None], [None, None, "고령자", "4", "26.44"]], page=2)
    keys = [f"t{number}" for number in range(1, len(targets) + 1)]
    answer = {"data": {
        "housingTypes": [{"key": "h1", "complexName": "경북의성", "name": "26A", "rowIds": ["P2:T1:R2", "P2:T1:R4"], "targets": keys}],
        "targets": [{"key": key, "label": label, "applicationCondition": condition} for key, (label, condition) in zip(keys, targets)],
        "quotas": [{"kind": "RESERVE", "count": 15, "members": [["h1", key] for key in keys[:sharing]], "rowIds": ["P2:T1:R2"]},
                   {"kind": "RESERVE", "count": 4, "members": [["h1", keys[-1]]], "rowIds": ["P2:T1:R4"]}]}}

    result = model_supply(selected, answer)

    assert {quota["count"] for quota in result.sheet["quotas"] if quota["kind"] == "RESERVE"} == {15, 4}
    fifteen = next(at for at, quota in enumerate(result.sheet["quotas"]) if quota["kind"] == "RESERVE" and quota["count"] == 15)
    assert (f"quotas[{fifteen}].count" in result.unresolved()) is unconfirmed


@pytest.mark.parametrize(("cells", "name", "expected"), [
    (["29B (주거약자)"], "29B", "29B (주거약자)"),
    (["059.9700B (59B)", "059.9700B"], "059.9700B", "059.9700B (59B)"),  # 화성동탄2: 다른 표는 괄호 없이 적는다.
    (["059.9700B (59B)", "059.9700A (59A)"], "59B", "059.9700B (59B)"),
    (["31AS (주거약자용)", "31AS (주거약자)"], "31AS", "31AS (주거약자용)"),  # 표마다 '용'을 붙이기도 빼기도 한다.
    (["26 (청년)", "26 (고령자)"], "26", None),  # 괄호가 두 주택형을 가르는 이름이면 어느 쪽인지 모른다.
    (["29B (주거약자)", "29B"], "29B", "29B"),
    (["29 (A,B)"], "29", None),  # 괄호 안이 형 목록이면 그 이름은 29형 하나가 아니다.
], ids=["note", "short-name", "short-name-only", "two-spellings", "two-types", "plain-cell", "list"])
def test_a_housing_type_answered_without_the_note_in_its_cell_is_the_type_of_that_cell(cells, name, expected):
    # LH 15·32·93번: 표는 29B (주거약자)인데 모델이 괄호를 빼고 29B로 답해 이름이 미확인으로 남았다.
    selected = table_pages([["단지명", "주택형", "모집호수"], *([f"정선{number}", cell, "5"] for number, cell in enumerate(cells))], page=2)
    answer = {"data": {"housingTypes": [{"key": "h1", "complexName": "정선0", "name": name, "rowIds": ["P2:T1:R2"], "targets": ["t1"]}],
                       "targets": [{"key": "t1", "label": "전체"}],
                       "quotas": [{"kind": "WINNER", "count": 5, "members": [["h1", "t1"]], "rowIds": ["P2:T1:R2"]}]}}
    if expected == name:
        answer["data"]["housingTypes"][0]["rowIds"] = answer["data"]["quotas"][0]["rowIds"] = ["P2:T1:R3"]
        answer["data"]["housingTypes"][0]["complexName"] = "정선1"

    result = model_supply(selected, answer)

    assert result.sheet["housingTypes"][0]["name"] == (expected or name)
    assert ("housingTypes[0].name" in result.unresolved()) is (expected is None)


def test_a_row_cited_only_for_its_merged_cell_does_not_take_away_the_count_of_the_type_written_in_it():
    # 전주 통합공공임대 4쪽: 입주예정 칸이 표 전체에 병합돼, 모델이 다른 주택형의 근거에도 그 칸이 시작하는 31A 줄을 적었다.
    selected = split_pages([
        ["공급형별", "공급호수", None, None, None, None, None, "입주예정"], [None, "입주자", None, None, "예비자", None, None, None],
        [None, "계", "일자리 연계형", "주거약자용", "계", "일자리 연계형", "주거약자용", None],
        ["31A", "11", "11", "-", "6", "6", "-", "27.08"], ["31B", "8", "8", "-", "4", "4", "-", None], ["41A", "56", "56", "-", "28", "28", "-", None]])
    types = {"31A": (4, 11, 6), "31B": (5, 8, 4), "41A": (6, 56, 28)}
    answer = {"data": {
        "housingTypes": [{"key": f"h{name}", "name": name, "expectedMoveInMonth": "2027-08", "targets": ["t1", "t2"],
                          "rowIds": list(dict.fromkeys([f"P2:T1:R{row}", "P2:T1:R4"]))} for name, (row, _, _) in types.items()],
        "targets": [{"key": f"t{step}", "label": "일자리 연계형", "applicationCondition": f"{step}구간"} for step in (1, 2)],
        "quotas": [{"kind": kind, "count": count, "members": [[f"h{name}", "t1"], [f"h{name}", "t2"]], "rowIds": [f"P2:T1:R{row}"]}
                   for name, (row, *counts) in types.items() for kind, count in zip(("WINNER", "RESERVE"), counts)]}}

    result = model_supply(selected, answer)

    assert sorted((quota["kind"], quota["count"]) for quota in result.sheet["quotas"]) == [
        ("RESERVE", 4), ("RESERVE", 6), ("RESERVE", 28), ("WINNER", 8), ("WINNER", 11), ("WINNER", 56)]
    assert not {path for path in result.unresolved() if path.startswith("quotas")}


def test_a_shared_reserve_only_count_answered_for_one_target_is_the_count_of_every_target_sharing_the_cell():
    # 대학생·청년이 함께 쓰는 예비자 5명을 모델이 모집수로는 두 대상에, 예비자 수로는 대학생에만 적은 답이다. 고령자는 자기 줄의 3명이다.
    selected = split_pages([["주택형", "공급대상", "금회 모집 예비자"], ["26A", "대학생", "5"], [None, "청년", None], [None, "고령자", "3"]])
    answer = {"data": {
        "housingTypes": [{"key": "h1", "name": "26A", "rowIds": ["P2:T1:R2", "P2:T1:R3", "P2:T1:R4"], "targets": ["t1", "t2", "t3"]}],
        "targets": [{"key": "t1", "label": "대학생"}, {"key": "t2", "label": "청년"}, {"key": "t3", "label": "고령자"}],
        "quotas": [{"kind": "WINNER", "count": 5, "members": [["h1", "t1"], ["h1", "t2"]], "rowIds": ["P2:T1:R2"]},
                   {"kind": "RESERVE", "count": 5, "members": [["h1", "t1"]], "rowIds": ["P2:T1:R2"]},
                   {"kind": "RESERVE", "count": 3, "members": [["h1", "t3"]], "rowIds": ["P2:T1:R4"]}]}}

    result = model_supply(selected, answer)

    both, senior = ["26A/대학생", "26A/청년"], ["26A/고령자"]
    assert sorted(readable(result.sheet)["quotas"]) == [("RESERVE", 3, senior), ("RESERVE", 5, both), ("WINNER", 3, senior), ("WINNER", 5, both)]
    assert not {path for path in result.unresolved() if path.endswith((".winner", ".reserve", ".count"))}
