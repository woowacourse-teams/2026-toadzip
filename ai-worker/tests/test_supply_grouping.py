"""코드가 표 셀에서 공급표를 읽는 경로. 쪽 표 → data.supplySheet(+경고·미확인 경로)로 확인한다."""

from dataclasses import replace

import pytest

from ai_worker import checks, merge, pages, supply_grouping
from ai_worker.eligibility import Extracted
from ai_worker.tables import SupplyTable
from conftest import code_stage, code_supply, readable

QUANTITY_HEADER = [
    ["단지명", "청약구분", "공급대상", "모집호수 예비자", "주거전용", "주거공용"],
]
RENT_HEADER = [
    ["단지명", "청약구분", "공급대상", None, "임대보증금(천원)", "월임대료(원)"],
]


def table(page, cells, header=QUANTITY_HEADER, ambiguous=False, inherit=None):
    """표 인식기처럼 병합 칸은 None, 빈칸은 ''로 준다. inherit가 있으면 머리글 없는 이어짐 표다."""
    rows = cells if inherit else [*header, *cells]
    return SupplyTable.of(page, 1, rows, inherit.columns if inherit else None, ambiguous)


def selected(tables, tableless_pages=()):
    values = {row.id: row.values for item in tables for row in item.rows}
    return pages.PromptPages(
        rental_rows=0, supply_text="", supply_pages=sorted({item.page for item in tables}),
        supply_row_ids=frozenset(values), supply_row_text={key: "row" for key in values},
        notice_text="", notice_pages=[], complex_candidates=[], table_structure_fallback=False,
        ambiguous_supply_tables=False, supply_row_values=values,
        supply_row_subtypes={row.id: row.subtypes for item in tables for row in item.rows if row.subtypes},
        supply_tables=list(tables), tableless_supply_pages=list(tableless_pages))


def read(*tables, tableless_pages=()):
    result = code_supply(selected(tables, tableless_pages))
    assert result is not None
    return result


def left_to_the_model(*tables):
    return code_supply(selected(tables)) is None


def cells(result):
    """칸마다 (단지, 주택형, 대상)."""
    sheet = result.sheet
    types = {item["key"]: item for item in sheet["housingTypes"]}
    labels = {item["key"]: item["label"] for item in sheet["targets"]}
    return [(types[cell["housingType"]]["complexName"], types[cell["housingType"]]["name"], labels[cell["target"]])
            for cell in sheet["cells"]]


def areas(result):
    return [(item["name"], item["exclusiveArea"], item["commonArea"]) for item in result.sheet["housingTypes"]]


def test_merged_cells_become_shared_counts_area_lines_and_inherited_names_across_pages():
    page4 = table(4, [
        ["Alpha", "26B", "청년", "39", "26.4422", "15.2435"],
        [None, None, None, None, "26.5761", "15.3207"],
        [None, "36AB", "신혼부부", "136", "36.1396", ""],
        [None, "36AB1", "청년", None, "36.2643", "20.9058"],
    ])
    page5 = table(5, [
        ["", "44A", "고령자", "3", "44.1269", ""],
        [None, None, None, None, None, "25.4384"],
    ], inherit=page4)

    result = read(page4, page5)

    assert cells(result) == [("Alpha", "26B", "청년"), ("Alpha", "36AB", "신혼부부"),
                             ("Alpha", "36AB1", "청년"), ("Alpha", "44A", "고령자")]
    # 아래 면적 줄은 같은 주택형의 다른 면적이라 주택형을 늘리지 않고 첫 면적을 대표로 둔다.
    # 다음 쪽 첫 행의 빈 단지명은 앞 쪽 단지를 이어받고, 격자로 쪼개진 칸의 공용면적을 채운다.
    assert areas(result)[0] == ("26B", 26.4422, 15.2435) and areas(result)[3] == ("44A", 44.1269, 25.4384)
    # 두 대상에 걸친 모집수 칸은 복제하지 않고 두 칸이 함께 쓰는 수량으로 남긴다. 예비자만 모집하는 표라 그 수는 모집수이기도 하다.
    assert readable(result.sheet)["quotas"][:4] == [
        ("RESERVE", 136, ["36AB/신혼부부", "36AB1/청년"]), ("WINNER", 136, ["36AB/신혼부부", "36AB1/청년"]),
        ("WINNER", 39, ["26B/청년"]), ("RESERVE", 39, ["26B/청년"])]
    assert not {"housingTypes[3].exclusiveArea", "housingTypes[3].commonArea"} & result.unresolved()
    assert result.warnings == []



def test_a_target_cell_merged_down_over_several_types_gives_each_type_that_target_with_its_own_count():
    # 공급대상 칸이 여러 주택형에 걸쳐 세로로 병합된 표(광주선운2 A-1블록 모양)는 아래 주택형도 그 대상이다.
    # 주택형마다 자기 수로 읽고 두 주택형을 한 칸으로 접거나 수를 함께 쓰는 수량으로 두지 않는다(사용자 결정).
    page = table(4, [
        ["Alpha", "26A", "청년", "20", "26.1", "15.1"],
        [None, "36A", None, "12", "36.1", "20.1"],
    ])

    result = read(page)

    assert cells(result) == [("Alpha", "26A", "청년"), ("Alpha", "36A", "청년")]
    assert readable(result.sheet)["quotas"] == [("WINNER", 20, ["26A/청년"]), ("RESERVE", 20, ["26A/청년"]),
                                                ("WINNER", 12, ["36A/청년"]), ("RESERVE", 12, ["36A/청년"])]
    assert result.unresolved() == set()

def test_income_split_rent_rows_are_separate_targets_sharing_the_supply_count():
    quantity = table(4, [["Alpha", "24ABC", "청년", "20", "24.97", "15.37"]])
    rent = table(8, [
        ["Alpha", "24ABC", "청년", "소득 없음", "46,920", "178,670"],
        [None, None, None, None, None, None],
        [None, None, None, "소득 있음", "49,680", "189,910"],
    ], header=RENT_HEADER)

    result = read(quantity, rent)

    assert readable(result.sheet) == {
        "cells": ["24ABC/청년(소득 없음)", "24ABC/청년(소득 있음)"],
        "quotas": [(kind, 20, ["24ABC/청년(소득 없음)", "24ABC/청년(소득 있음)"]) for kind in ("WINNER", "RESERVE")],
        "leaseTerms": [(46920000, 178670, ["24ABC/청년(소득 없음)"]), (49680000, 189910, ["24ABC/청년(소득 있음)"])],
    }
    assert result.unresolved() == set()


def test_one_rent_row_listing_several_types_and_targets_applies_to_each():
    quantity = table(4, [
        ["Beta", "17B", "고령자", "3", "17.1", "9.1"],
        [None, "17C", "고령자(주거약자)", "1", "17.2", "9.2"],
    ])
    rent = table(8, [["Beta", "17B 17C", "고령자, 고령자 ( 주거약자)", None, "31,160", "123,860"]], header=RENT_HEADER)

    result = read(quantity, rent)

    assert readable(result.sheet)["leaseTerms"] == [(31160000, 123860, ["17B/고령자"]),
                                                    (31160000, 123860, ["17C/고령자(주거약자)"])]
    assert result.unresolved() == set()


def test_name_cut_at_page_break_joins_only_the_complex_that_has_that_type():
    quantity = table(4, [
        ["용인 죽전", "26A1", "대학생", "1", "26.25", "16.7"],
        ["용인 영덕", "17A1", "청년", "5", "17.76", "11.8"],
    ])
    rent = table(12, [["용인", "17A1", "청년", None, "27,880", "111,130"]], header=RENT_HEADER)

    result = read(quantity, rent)

    assert readable(result.sheet)["leaseTerms"] == [(27880000, 111130, ["17A1/청년"])]
    assert result.unresolved() == {"cells[0].rentalDeposit", "cells[0].monthlyRent"}


def test_rent_rows_that_match_no_supply_row_and_tableless_next_page_are_warned():
    quantity = table(6, [["Alpha", "26B", "청년", "5", "26.73", "13.07"]])
    rent = table(13, [
        ["Alpha", "26B", "청년", None, "40,000", "150,000"],
        ["연천 BIX", "36A2", "청년", None, "60,000", "250,000"],
    ], header=RENT_HEADER)

    result = read(quantity, rent, tableless_pages=[7, 14])

    assert result.warnings[:2] == [
        "원본 7쪽의 공급표를 표로 읽지 못해 공급행이 빠졌을 수 있습니다. 원본을 확인해 주세요.",
        "원본 13쪽 임대조건 행을 공급행과 잇지 못했습니다. 원본을 확인해 주세요.",
    ]
    # 공급행·임대조건이 빠졌을 수 있는 판독 문제라 자동 공개를 보류한다.
    assert all(checks.holds_publication(warning) for warning in result.warnings[:2])
    assert readable(result.sheet)["leaseTerms"] == [(40000000, 150000, ["26B/청년"])]


def test_merged_rent_cells_apply_to_every_housing_type_row_and_the_supply_type_qualifier_splits_the_target():
    # 울산다운2 A-9블록: 공급형 칸이 주택형을 묶어도 주택형(55A·55B·55C·55AS)은 그대로다. 공급형 '55 (주거약자용)' 아래 55AS는
    # 같은 공급대상 칸을 쓰지만 주거약자용으로 따로 신청하는 대상이다. 임대조건표는 금액 칸 하나를 네 주택형에 병합하고
    # 전환 한도 칸의 감액(-) 줄이 55C 행에 읽힌다.
    quantity = table(2, [
        ["55", "55A", "신혼부부", "103", "55.93", "24.1"],
        [None, "55B", None, None, "55.97", "24.2"],
        [None, "55C", None, None, "55.93", "24.1"],
        ["55 (주거약자용)", "55AS", None, "19", "55.93", "24.1"],
    ], header=[["공급형", "주택형", "공급대상", "당첨자", "주거전용", "주거공용"]])
    rent = table(3, [
        ["55", "55A", "신혼부부", "66,000", "302,500", "(+) 36,000"],
        [None, "55B", None, None, None, None],
        [None, "55C", None, None, None, "(-) 54,000"],
        [None, "55AS", None, None, None, None],
    ], header=[["공급형", "주택형", "공급대상", "임대보증금(천원)", "월임대료(원)", "전환가능 보증금 한도액(천원)"]])

    result = read(quantity, rent)

    assert cells(result) == [("", "55A", "신혼부부"), ("", "55B", "신혼부부"), ("", "55C", "신혼부부"),
                             ("", "55AS", "신혼부부(주거약자용)")]
    assert readable(result.sheet)["leaseTerms"] == [(66000000, 302500, ["55A/신혼부부"]),
                                                    (66000000, 302500, ["55B/신혼부부"]),
                                                    (66000000, 302500, ["55C/신혼부부"]),
                                                    (66000000, 302500, ["55AS/신혼부부(주거약자용)"])]
    assert [lease["convertedDeposit"] for lease in result.sheet["leaseTerms"]] == [36000000] * 4
    assert not {path for path in result.unresolved() if "rentalDeposit" in path or "monthlyRent" in path
                or path.startswith("targets")}

    # 공급대상 칸에 구분까지 적힌 행은 공급형 칸의 같은 구분을 다시 붙이지 않는다(모델 답 조립과 같은 이름).
    written = table(2, [*quantity.cells[1:4], ["55 (주거약자용)", "55AS", "신혼부부(주거약자용)", "19", "55.93", "24.1"]],
                    header=quantity.cells[:1])
    assert cells(read(written, rent))[-1] == ("", "55AS", "신혼부부(주거약자용)")

    # 금액 칸이 병합되지 않고 비어 있는('') 행은 위 행의 임대조건을 쓰지 않는다.
    blank = table(3, [rent.cells[1], [None, "55B", None, "", "", ""], *rent.cells[3:]], header=rent.cells[:1])
    result = read(quantity, blank)
    assert {"cells[1].rentalDeposit", "cells[1].monthlyRent"} <= result.unresolved()


def test_conflicting_rent_rows_for_one_target_stay_unresolved():
    quantity = table(4, [["Alpha", "26B", "청년", "5", "26.73", "13.07"]])
    rent = table(8, [
        ["Alpha", "26B", "청년", None, "40,000", "150,000"],
        ["Alpha", "26B", "청년", None, "41,000", "151,000"],
    ], header=RENT_HEADER)

    result = read(quantity, rent)

    assert result.sheet["leaseTerms"] == []
    assert {item["reason"] for item in result.sheet["unresolvedFields"]} == {
        "같은 대상의 임대조건이 여러 줄이라 하나로 정하지 못함"}
    assert result.unresolved() == {"cells[0].rentalDeposit", "cells[0].monthlyRent"}


@pytest.mark.parametrize("matched", [[], [["첨단 H-2BL", "16", "고령자"]]])
def test_rent_rows_that_split_the_targets_of_one_supply_cell_are_left_to_the_model(matched):
    # 광주첨단 행복주택: 수량표는 여러 대상을 한 칸에 적고 임대조건표는 대상마다 줄을 나눴다. 코드로 읽으면 보증금·임대료가 모두 빈다.
    quantities = table(2, [["첨단 H-2BL", "16", "대학생,청년", "30", "16.80", "10.88"], *([*row, "10", "16.80", "10.88"] for row in matched)])
    rents = table(3, [["첨단 H-2BL", "16", "대학생", None, "15,878", "86,000"], ["첨단 H-2BL", "16", "청년", None, "15,878", "86,000"],
                      *([*row, None, "17,000", "90,000"] for row in matched)],
                  header=RENT_HEADER)

    assert left_to_the_model(quantities, rents)


def test_tables_the_code_cannot_place_are_left_to_the_model():
    area_table = table(3, [["39", "44", "39.85", "15.5"]],
                       header=[["주택형", "건설호수", "주거전용", "주거공용"]])
    quantity = table(3, [["Alpha", "39", "대학생", "35", "39.85", "15.5"]])

    assert left_to_the_model(quantity, area_table)
    rent_only = table(4, [["Alpha", "39", "대학생", None, "56,780", "260,240"]], header=RENT_HEADER)
    assert left_to_the_model(rent_only)
    # 공급 열이 없는 불확실한 표(소득 기준표)는 무시하고 나머지를 코드로 묶는다.
    income = table(17, [["1 인", "4,576,036 원 이하"]], header=[["가구원수", "기준"]], ambiguous=True)
    assert not left_to_the_model(quantity, income)


def test_quantity_tables_without_a_complex_column_under_different_titles_are_left_to_the_model():
    # 같은 판단(supply_grouping.tables_titled_apart)으로 공급 단계 지시문에 표 위 글 머리글이 붙는다(test_pages).
    header = [["청약구분", "공급대상", "모집호수 예비자", "주거전용", "주거공용"]]

    def titled(page, title):
        return replace(table(page, [["16A", "청년", "30", "16.75", "8.96"]], header=header), title=title)

    # 단지마다 제목 아래 표를 따로 둔 공고(부천시 행복주택)는 같은 16A가 단지마다 있다. 한 단지로 묶으면 다른 단지의 값이 섞인다.
    assert left_to_the_model(titled(2, "■ 부천옥길 행복주택 : 양지로 151"), titled(3, "■ 부천상동 행복주택 : 부일로 232"))
    # 제목 없이 다음 쪽에 이어진 표, 같은 제목 아래의 표는 코드로 묶는다.
    assert not left_to_the_model(titled(2, "■ 임대대상 및 임대조건"), titled(3, ""))
    assert not left_to_the_model(titled(2, "■ 임대대상 및 임대조건"), titled(3, "■ 임대대상 및 임대조건"))
    # 머리글 없이 다음 쪽에 이어진 표는 표 위 글이 쪽 머리말이나 안내 문장이다. 다른 제목으로 세지 않는다.
    first = titled(2, "■ 임대대상 및 임대조건")
    continued = replace(table(3, [["26A", "청년", "10", "26.75", "12.10"]], inherit=first), title="- 3 -")
    assert not left_to_the_model(first, continued)
    # 수량표는 제목 아래 따로 두고 임대조건표에는 단지명 칸을 둔 공고(대구 수목원 호정포레스트)는 그 칸이 단지를 가린다.
    # 표 위 글까지 주면 모델이 제목 표기를 써서 칸의 표기와 어긋난다.
    named_rent = replace(table(4, [["수목원 호정포레스트", "16A", "청년", None, "56,780", "260,240"]], header=RENT_HEADER), title="■ 임대조건")
    apart = [titled(2, "■ 대구대곡 수목원 호정포레스트 : 1,124세대"), titled(3, "■ 대구대곡 수목원 풍경그린 : 395세대")]
    assert supply_grouping.tables_titled_apart(apart) == apart
    assert supply_grouping.tables_titled_apart([*apart, named_rent]) == []
    # 주택형 열이 없는 단지 총괄표(단지명·세대수)와 공급표인지 불확실한 표의 단지명 열은 주택형 행의 단지를 가리지 못한다.
    overview = replace(table(1, [["수목원 호정포레스트", "1,124"]], header=[["단지명", "건설호수"]]), title="■ 단지 개요")
    assert "complexName" in overview.columns and "housingType" not in overview.columns
    assert supply_grouping.tables_titled_apart([overview, *apart, replace(named_rent, ambiguous=True)]) == apart
    # 단지명 열이 있는 표는 그 칸이 단지를 가리므로 제목이 달라도 코드로 묶는다.
    named = [replace(table(page, [[name, "16A", "청년", "30", "16.75", "8.96"]]), title=title)
             for page, name, title in ((2, "Alpha", "가. 1차 모집"), (3, "Beta", "나. 2차 모집"))]
    assert not left_to_the_model(*named)
    # 공급표인지 불확실한 표와 수량 열이 없는 임대조건표의 제목은 세지 않는다(수량표 하나와 임대조건표 하나인 단지 한 곳 공고).
    uncertain = replace(table(17, [["2인", "청년", "30", "16.75", "8.96"]], header=header, ambiguous=True), title="《 소득 기준 》")
    rent = replace(table(4, [["Alpha", "16A", "청년", None, "56,780", "260,240"]], header=RENT_HEADER), title="■ 임대조건")
    assert supply_grouping.tables_titled_apart([titled(2, "■ 공급대상"), uncertain, rent]) == []
    # 서로 다른 제목 아래 수량표가 둘이면 그 수량표와, 같은 모양의 임대조건표까지 표 위 글로 단지를 가릴 표다. 불확실한 표는 뺀다.
    unnamed_rent = replace(table(4, [["16A", "청년", "56,780", "260,240"]],
                                 header=[["청약구분", "공급대상", "임대보증금(천원)", "월임대료(원)"]]), title="■ 부천옥길 임대조건")
    apart = [titled(2, "■ 부천옥길 행복주택"), unnamed_rent, uncertain, titled(3, "■ 부천상동 행복주택")]
    assert supply_grouping.tables_titled_apart(apart) == [apart[0], apart[1], apart[3]]


def test_rent_table_continued_on_next_page_keeps_the_header_unit():
    quantity = table(4, [["Alpha", "26B", "청년", "5", "26.73", "13.07"], [None, "36A", "고령자", "2", "36.9", "18.0"]])
    rent8 = table(8, [["Alpha", "26B", "청년", None, "40,000", "150,000"]], header=RENT_HEADER)
    rent9 = table(9, [[None, "36A", "고령자", None, "50,000", "200,000"]], inherit=rent8)

    result = read(quantity, rent8, rent9)

    assert readable(result.sheet)["leaseTerms"] == [(40000000, 150000, ["26B/청년"]), (50000000, 200000, ["36A/고령자"])]
    assert result.unresolved() == set()


def test_rent_without_a_unit_in_the_header_is_left_unresolved():
    quantity = table(4, [["Alpha", "26B", "청년", "5", "26.73", "13.07"]])
    rent = table(8, [["Alpha", "26B", "청년", None, "40,000", "150,000"]],
                 header=[["단지명", "청약구분", "공급대상", None, "임대보증금", "월임대료"]])

    result = read(quantity, rent)

    assert result.sheet["leaseTerms"] == []
    assert result.unresolved() == {"cells[0].rentalDeposit", "cells[0].monthlyRent"}


def test_income_split_rows_continued_on_next_page_are_still_two_targets():
    quantity = table(4, [["Alpha", "24ABC", "청년", "20", "24.97", "15.37"]])
    rent8 = table(8, [["Alpha", "24ABC", "청년", "소득 없음", "46,920", "178,670"]], header=RENT_HEADER)
    rent9 = table(9, [["", "", "", "소득 있음", "49,680", "189,910"]], inherit=rent8)

    result = read(quantity, rent8, rent9)

    assert readable(result.sheet) == {
        "cells": ["24ABC/청년(소득 없음)", "24ABC/청년(소득 있음)"],
        "quotas": [(kind, 20, ["24ABC/청년(소득 없음)", "24ABC/청년(소득 있음)"]) for kind in ("WINNER", "RESERVE")],
        "leaseTerms": [(46920000, 178670, ["24ABC/청년(소득 없음)"]), (49680000, 189910, ["24ABC/청년(소득 있음)"])],
    }


def test_income_split_rows_in_a_table_with_counts_and_rents_share_the_count():
    header = [["단지명", "청약구분", "공급대상", None, "모집호수 예비자", "임대보증금(천원)", "월임대료(원)"]]
    combined = table(4, [
        ["Alpha", "24ABC", "청년", "소득 없음", "20", "46,920", "178,670"],
        [None, None, None, "소득 있음", None, "49,680", "189,910"],
    ], header=header)

    result = read(combined)

    assert readable(result.sheet) == {
        "cells": ["24ABC/청년(소득 없음)", "24ABC/청년(소득 있음)"],
        "quotas": [(kind, 20, ["24ABC/청년(소득 없음)", "24ABC/청년(소득 있음)"]) for kind in ("WINNER", "RESERVE")],
        "leaseTerms": [(46920000, 178670, ["24ABC/청년(소득 없음)"]), (49680000, 189910, ["24ABC/청년(소득 있음)"])],
    }


def test_a_differing_rent_line_without_an_income_column_is_not_dropped():
    quantity = table(4, [["Alpha", "26B", "청년", "5", "26.73", "13.07"]])
    rent = table(8, [
        ["Alpha", "26B", "청년", "40,000", "150,000"],
        [None, None, None, "42,000", "160,000"],
    ], header=[["단지명", "청약구분", "공급대상", "임대보증금(천원)", "월임대료(원)"]])

    result = read(quantity, rent)

    assert result.sheet["leaseTerms"] == []
    assert result.unresolved() == {"cells[0].rentalDeposit", "cells[0].monthlyRent"}


def test_per_target_recruitment_counts_are_not_used_as_the_housing_type_count():
    header = [["단지명", "청약구분", "공급대상", "모집호수", "주거전용", "주거공용"]]
    quantity = table(4, [["Alpha", "26A", "청년", "5", "26.1", "13.0"], [None, None, "신혼부부", "5", None, None]],
                     header=header)
    merged = table(5, [["Beta", "26A", "청년", "8", "26.1", "13.0"], [None, None, "신혼부부", None, None, None]],
                   header=header)

    # 대상마다 적힌 모집수는 대상의 수이고, 주택형 모집수로 더하지 않는다.
    result = read(quantity)
    assert readable(result.sheet)["quotas"] == [("WINNER", 5, ["26A/청년"]), ("WINNER", 5, ["26A/신혼부부"])]
    # 한 칸이 그 주택형의 모든 대상을 덮으면 주택형 전체 모집수다.
    assert readable(read(merged).sheet)["quotas"] == [("WINNER", 8, ["26A/청년", "26A/신혼부부"])]


def test_subtotal_and_total_rows_are_not_supply_targets():
    quantity = table(4, [
        ["Alpha", "26B", "청년", "5", "26.73", "13.07"],
        [None, None, "계", "5", None, None],
        [None, "36A", "고령자", "", "36.9", "18.0"],
        ["합계", None, None, "35", None, None],
    ])

    result = read(quantity)

    assert cells(result) == [("Alpha", "26B", "청년"), ("Alpha", "36A", "고령자")]
    assert readable(result.sheet)["quotas"] == [("WINNER", 5, ["26B/청년"]), ("RESERVE", 5, ["26B/청년"])]


def test_cells_that_are_not_plain_numbers_are_unresolved_instead_of_dropped():
    quantity = table(4, [["Alpha", "26B", "청년", "20호", "26.73㎡", "13.07"]])
    rent = table(8, [["Alpha", "26B", "청년", None, "46,920천원", "178,670"]], header=RENT_HEADER)

    result = read(quantity, rent)

    assert {"housingTypes[0].exclusiveArea", "cells[0].reserve", "leaseTerms[0].rentalDeposit"} <= result.unresolved()
    assert areas(result) == [("26B", None, 13.07)]


def test_converted_deposit_is_read_only_from_an_increase_limit_column():
    quantity = table(4, [["Alpha", "26B", "청년", "5", "26.73", "13.07"], [None, "36A", "고령자", "2", "36.9", "18.0"]])
    limit = table(8, [["Alpha", "26B", "청년", None, "40,000", "150,000", "15,000"]],
                  header=[[*RENT_HEADER[0], "전환가능 보증금 한도액(천원)"]])
    maximum = table(8, [["Alpha", "26B", "청년", None, "40,000", "150,000", "55,000"]],
                    header=[[*RENT_HEADER[0], "최대전환시 임대보증금(천원)"]])
    maximum_next = table(9, [[None, "36A", "고령자", None, "50,000", "200,000", "65,000"]], inherit=maximum)

    limited = read(quantity, limit)
    result = read(quantity, maximum, maximum_next)

    assert limited.sheet["leaseTerms"][0]["convertedDeposit"] == 15000000
    assert not any("전환보증금" in warning for warning in limited.warnings)
    # 한도가 아닌 열은 대상마다 미확인을 쌓지 않고 표 단위 경고 1줄로 알린다(사용자 결정).
    assert [lease["convertedDeposit"] for lease in result.sheet["leaseTerms"]] == [None, None]
    assert not any(path.endswith("convertedDeposit") for path in result.unresolved())
    assert [warning for warning in result.warnings if "전환보증금" in warning] == [
        "원본 8, 9쪽 전환보증금 열은 증액 한도가 아닌 전환 뒤 금액이라 비워 두었습니다. 필요하면 원본에서 확인해 주세요."]


def test_converted_deposit_is_the_increase_limit_beside_the_deposit_after_maximum_conversion():
    quantity = table(4, [["Alpha", "26B", "청년", "5", "26.73", "13.07"]])
    # 증액(+)·감액(-) 한도를 위아래 줄로 적은 한도액 열과 전환 뒤 총액 열이 함께 있다(삼척도계 임대조건표 모양).
    rent = table(8, [["Alpha", "26B", "청년", None, "24,546", "92,720", "(+) 6,000,000", "30,546,000"],
                     [None, None, None, None, None, None, "(-) 20,000,000", "4,546,000"]],
                 header=[[*RENT_HEADER[0], "전환가능 보증금 한도액(원)", "최대전환시 임대보증금(원)"]])

    result = read(quantity, rent)

    assert result.sheet["leaseTerms"][0]["convertedDeposit"] == 6000000
    assert not any(path.endswith("convertedDeposit") for path in result.unresolved())
    assert not any("전환보증금" in warning for warning in result.warnings)


def test_uncertain_or_empty_supply_tables_are_left_to_the_model():
    quantity = table(4, [["Alpha", "26B", "청년", "5", "26.73", "13.07"]])
    uncertain = table(5, [["Alpha", "36A", "고령자", "2", "36.9", "18.0"]], ambiguous=True)
    empty = table(4, [["Alpha", "26B", "청년", "-", "-", "-"]])

    assert left_to_the_model(quantity, uncertain)
    assert left_to_the_model(empty)


def test_a_header_with_a_number_is_not_read_as_a_supply_row():
    quantity = table(4, [["Alpha", "26B", "청년", "5", "26.73", "13.07"]],
                     header=[["단지명", "청약구분", "공급대상", "예비자(2순위)", "주거전용", "주거공용"]])

    assert cells(read(quantity)) == [("Alpha", "26B", "청년")]


def test_income_line_without_its_own_values_is_still_a_target_sharing_the_merged_count():
    header = [["단지명", "청약구분", "공급대상", None, "모집호수 예비자", "주거전용"]]
    quantity = table(4, [
        ["Alpha", "24A", "청년", "소득 없음", "20", "24.9"],
        [None, None, None, "소득 있음", None, None],
    ], header=header)

    result = read(quantity)

    assert readable(result.sheet)["quotas"] == [
        (kind, 20, ["24A/청년(소득 없음)", "24A/청년(소득 있음)"]) for kind in ("WINNER", "RESERVE")]


def test_a_first_supply_row_without_a_plain_number_is_left_to_the_model():
    quantity = table(4, [
        ["Alpha", "26A", "청년", "39(3)", "26.4㎡", "13.1㎡"],
        [None, "36A", "고령자", "5", "36.9", "18.0"],
    ])

    assert left_to_the_model(quantity)


def test_merged_rent_cells_on_an_income_line_take_the_value_above():
    header = [["단지명", "청약구분", "공급대상", None, "모집호수 예비자", "임대보증금(천원)", "월임대료(원)"]]
    combined = table(4, [
        ["Alpha", "24A", "청년", "소득 없음", "20", "46,920", "178,670"],
        [None, None, None, "소득 있음", None, None, None],
    ], header=header)

    result = read(combined)

    assert readable(result.sheet)["leaseTerms"] == [(46920000, 178670, ["24A/청년(소득 없음)"]),
                                                    (46920000, 178670, ["24A/청년(소득 있음)"])]
    assert result.unresolved() == set()


def test_income_split_in_both_count_and_rent_tables_is_left_to_the_model():
    header = [["단지명", "청약구분", "공급대상", None, "모집호수 예비자", "주거전용"]]
    quantity = table(4, [
        ["Alpha", "24A", "청년", "소득 없음", "20", "24.9"],
        [None, None, None, "소득 있음", None, None],
    ], header=header)
    rent = table(8, [
        ["Alpha", "24A", "청년", "소득 없음", "46,920", "178,670"],
        [None, None, None, "소득 있음", "49,680", "189,910"],
    ], header=RENT_HEADER)

    assert left_to_the_model(quantity, rent)


def test_merged_area_cells_take_the_area_above_not_the_complex_row_area():
    # 경기행복주택 공고: 파주 35AB는 위 35A1,B1과 면적 칸이 병합돼 있고, 평택 26A1-1·26A1-2는 쪽을 넘은 병합 칸이라 빈칸이다.
    page4 = table(4, [
        ["파주", "26A", "청년", "10", "26.7900", "18.8200"],
        [None, "35A1,B1", "청년", "10", "35.0200", "24.4800"],
        [None, "35AB", "고령자", "10", None, None],
        ["평택", "26A1", "청년", "40", "26.7300", "13.0781"],
    ])
    page5 = table(5, [
        ["", "26A1-1", "주거급여 수급자", "5", "", ""],
        [None, "26A1-2", "고령자", "2", None, None],
        [None, "26B", "청년", "5", "26.7300", "13.0781"],
    ], inherit=page4)

    result = read(page4, page5)

    # 원문 대조가 물려받은 면적을 지우지 않는다(면적이 적힌 행도 그 주택형의 원문 행이다).
    assert {name: area for name, area, _ in areas(result)} == {
        "26A": 26.79, "35A1,B1": 35.02, "35AB": 35.02, "26A1": 26.73, "26A1-1": 26.73, "26A1-2": 26.73, "26B": 26.73}
    assert result.unresolved() == set()


def test_a_merged_looking_area_is_not_taken_from_the_row_above_when_the_complex_changes():
    page4 = table(4, [["파주", "26A", "청년", "10", "26.7900", "18.8200"]])
    page5 = table(5, [["수원", "17A", "청년", "1", "", ""]], inherit=page4)

    assert areas(read(page4, page5))[1] == ("17A", None, None)


def test_a_new_table_with_its_own_header_does_not_take_the_area_of_the_previous_table():
    page4 = table(4, [["파주", "26A", "청년", "10", "26.7900", "18.8200"]])
    page5 = table(5, [["", "17A", "청년", "1", "", ""]])

    assert areas(read(page4, page5))[1] == ("17A", None, None)


def test_an_area_inherited_twice_keeps_every_row_it_came_from():
    # 위 행이 전용은 물려받고 공용은 자기 칸에 있으면, 아래 행의 공용은 그 위 행에서 온다. 원문 대조가 둘 다 지키지 않으면 지워진다.
    page4 = table(4, [
        ["파주", "35A1", "청년", "10", "35.0200", "24.4800"],
        [None, "35A2", "청년", "5", None, "24.5000"],
        [None, "35AB", "고령자", "10", None, None],
    ])

    result = read(page4)

    assert areas(result)[2] == ("35AB", 35.02, 24.5)
    assert result.unresolved() == set()


def test_a_blank_area_on_the_first_row_of_the_next_page_is_not_filled_when_the_row_has_its_own_area():
    page4 = table(4, [["Alpha", "36AB1", "청년", "3", "36.2643", "20.9058"]])
    page5 = table(5, [["", "44A", "고령자", "3", "44.1269", ""]], inherit=page4)

    assert areas(read(page4, page5))[1] == ("44A", 44.1269, None)


def test_code_grouped_housing_type_row_gets_house_types_from_its_house_type_column():
    quantity = table(3, [
        ["Alpha", "059.9000A", "59A", "청년", "10", "59.98", "21.5309"],
        [None, None, "59A1", None, None, None, None],
        [None, None, "59C", None, None, "59.99", "21.5345"],
    ], header=[["단지명", "청약구분", "주택타입", "공급대상", "모집호수 예비자", "주거전용", "주거공용"]])

    housing_type, = read(quantity).sheet["housingTypes"]

    assert (housing_type["name"], housing_type["exclusiveArea"]) == ("059.9000A", 59.98)
    assert [(item["name"], item["exclusiveArea"], item["commonArea"]) for item in housing_type["houseTypes"]] == [
        ("59A", 59.98, 21.5309), ("59A1", 59.98, 21.5309), ("59C", 59.99, 21.5345)]


def test_target_recruitment_count_is_the_winners_and_reserves_stay_apart():
    # 모집수는 입주자(당첨자) 수이고 예비자는 넣지 않는다(사용자 결정). 코드 경로도 같다.
    header = [["단지명", "청약구분", "공급대상", "당첨자 수", "예비자", "주거전용", "주거공용"]]
    result = read(table(4, [["Alpha", "26A", "청년", "5", "15", "26.1", "13.0"]], header=header))

    assert readable(result.sheet)["quotas"] == [("WINNER", 5, ["26A/청년"]), ("RESERVE", 15, ["26A/청년"])]
    assert result.unresolved() == set()

    # 예비자 칸만 두 대상에 병합되어도 대상별 모집수는 각자의 당첨자 칸이고, 예비자 15는 두 대상이 함께 쓴다.
    result = read(table(4, [["Alpha", "26A", "청년", "5", "15", "26.1", "13.0"],
                            [None, None, "신혼부부", "4", None, None, None]], header=header))
    assert readable(result.sheet)["quotas"] == [("RESERVE", 15, ["26A/청년", "26A/신혼부부"]), ("WINNER", 5, ["26A/청년"]),
                                                ("WINNER", 4, ["26A/신혼부부"])]
    assert result.unresolved() == set()


@pytest.mark.parametrize("header, cells, expected", [
    # 계·입주자·예비자: 계(43)는 합이라 모집수가 아니다.
    (["단지명", "청약구분", "공급대상", "모집호수 계", "입주자", "예비자", "주거전용", "주거공용"],
     ["Alpha", "26A", "청년", "43", "2", "41", "26.1", "13.0"], (2, 41)),
    # 입주자 열 없이 계·예비자: 모집수는 계에서 예비자를 뺀 입주자 수다.
    (["단지명", "청약구분", "공급대상", "모집호수 계", "예비자", "주거전용", "주거공용"],
     ["Alpha", "26A", "청년", "43", "41", "26.1", "13.0"], (2, 41)),
    # 입주자가 모두 0인 표는 예비자만 모집하는 표라 예비자 수가 모집수다.
    (["단지명", "청약구분", "공급대상", "모집호수 계", "입주자", "예비자", "주거전용", "주거공용"],
     ["Alpha", "26A", "청년", "13", "0", "13", "26.1", "13.0"], (13, 13)),
])
def test_code_path_recruitment_count_is_the_entrants_for_each_count_column_layout(header, cells, expected):
    result = read(table(4, [cells], header=[header]))

    assert readable(result.sheet)["quotas"] == [("WINNER", expected[0], ["26A/청년"]), ("RESERVE", expected[1], ["26A/청년"])]
    assert result.unresolved() == set()


def test_recruitment_column_beside_a_separate_reserve_column_is_entrants():
    # 모집호수(하위 열 없음) | 예비자: 모집호수는 입주자 수이고 그것이 모집수다. 예비자는 따로 둔다(사용자 결정).
    header = [["단지명", "청약구분", "공급대상", "모집호수", "예비자", "주거전용", "주거공용"]]
    result = read(table(4, [["Alpha", "26A", "청년", "2", "41", "26.1", "13.0"]], header=header))

    assert readable(result.sheet)["quotas"] == [("WINNER", 2, ["26A/청년"]), ("RESERVE", 41, ["26A/청년"])]
    assert result.unresolved() == set()


def test_type_cells_reads_only_data_rows_of_quantity_tables():
    # PDF 공급표의 주택형을 셀 때 머리글 행과, 앞 표의 열 역할을 물려받았지만 제 머리글이 있는 다른 표(소득 기준표)는 넣지 않는다.
    quantity = table(3, [["Sample", "16A", "청년", "78", "26.37", "13.50"], ["", "", "고령자", "20", "26.37", "13.50"]])
    continuation = table(4, [["Sample", "31A", "청년", "12", "31.32", "12.60"]], inherit=quantity)
    income = table(5, [["가구 원수", "1구간", "2구간", "3구간", "4구간", "5구간"],
                       ["1인", "769,271", "1,282,119", "1,794,967", "2,564,238", "2,820,662"]], inherit=quantity)

    found = supply_grouping.type_cells([quantity, continuation, income])

    assert {row_id: values["housingType"] for row_id, values in found.items()} == {
        "P3:T1:R2": "16A", "P3:T1:R3": "", "P4:T1:R1": "31A"}


def test_code_read_sheet_goes_through_merge_and_review_on_the_same_cells():
    # 경계: 코드가 읽은 공급표(두 대상이 함께 쓰는 병합 수량 포함)가 신청 조건·대상 키(merge), 검산(checks)을
    # 지나 내보낼 때 같은 칸·수량을 가리키는지 본다.
    page = table(4, [
        ["Alpha", "26B", "청년", "39", "26.4422", "15.2435"],
        [None, "36AB", "신혼부부", "136", "36.1396", "20.1"],
        [None, "36AB1", "청년", None, "36.2643", "20.9058"],
    ])
    picked = selected([page])
    supply = code_stage(picked)
    notice = {"data": {"announcement": {"name": "공고", "postedDate": "2026-10-01"}, "receptionPlaces": [],
                       "schedules": [], "unresolvedFields": [], "complexes": [{"sourceComplexName": "Alpha"}]},
              "notApplicable": [], "evidence": []}
    tree, _ = merge.merge(supply.tree, supply.sheet, notice, Extracted(
        {"common": {}, "exclusions": [], "targets": [{"target": "청년", "supplyTarget": "청년"}]}))
    warnings = checks.review(tree, supply.sheet, [1, 2, 3, 4], ["", "", "", "\n".join(picked.supply_row_text.values())],
                             0)
    sheet = supply.sheet.emit(tree["data"]["eligibility"])

    assert readable(sheet)["quotas"] == [("RESERVE", 136, ["36AB/신혼부부", "36AB1/청년"]), ("WINNER", 136, ["36AB/신혼부부", "36AB1/청년"]),
                                         ("WINNER", 39, ["26B/청년"]), ("RESERVE", 39, ["26B/청년"])]
    assert [item["name"] for item in sheet["housingTypes"]] == ["26B", "36AB", "36AB1"]
    labels = {item["key"]: item["label"] for item in sheet["targets"]}
    assert [labels[key] for key in tree["data"]["eligibility"]["targets"][0]["supplyTargetKeys"]] == ["청년"]
    assert warnings == []
    assert sheet["unresolvedFields"] == []
    assert [(item["path"], item["page"]) for item in sheet["evidence"]] == [
        (path, 4) for path in ("housingTypes[0]", "cells[0]", "housingTypes[1]", "cells[1]", "housingTypes[2]", "cells[2]",
                               "quotas[2]", "quotas[3]", "quotas[0]", "quotas[1]")]
