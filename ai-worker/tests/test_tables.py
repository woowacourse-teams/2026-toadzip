import time

import pymupdf
import pytest

from ai_worker import pages, source_check, tables
from conftest import RENT_CELLS


def test_split_table_headers_map_reserve_count_to_its_own_column():
    rows = [
        ["단지명", "공급형", None, "공급 대상", "모집 호수", "세대 당 계약면적(㎡)", None],
        [None, "주택 구분", "청약 구분", None, "예비자", "주거 전용", "주거 공용"],
        [None, None, None, None, "일반 공급", None, None],
        ["Test", "26", "26A", "청년", "20", "26.0000", "15.0000"],
    ]

    values = tables.SupplyTable.of(4, 1, rows, None, False).rows[3].values

    assert values == {"complexName": "Test", "supplyType": "26", "housingType": "26A", "target": "청년", "reserveCount": "20",
                      "exclusiveArea": "26.0000", "commonArea": "15.0000"}



def test_winner_column_is_read_beside_reserve_winner_column():
    # 경주·영천 국민임대 공고문은 '당첨자'와 '예비당첨자'를 나란히 둔다. 예비당첨자 열이 당첨자 열 후보로 겹쳐 당첨자 수가 빠졌다.
    rows = [
        ["단지명", "주택형", "세대당 계약면적(㎡)", None, "건설 호수", "당첨자", "예비당첨자"],
        [None, None, "주거 전용", "주거 공용", None, None, None],
        ["경주건천", "33", "33.48", "16.0127", "172", "12", "6"],
    ]

    values = tables.SupplyTable.of(3, 1, rows, None, False).rows[2].values

    assert values["supplyHouseholdCount"] == "12"
    assert values["reserveCount"] == "6"


@pytest.mark.parametrize(("waiting", "recruited"), [
    ("대기 중인 예비 자수", "모집 호수 (40)"),  # 양산사송
    ("잔여 예비 자", "모집 호수 (396)"),  # 평택·안성 10년 공공임대
    ("공고일기준 예비자수", "예비자 모집호수"),  # 안성공도 참아름
])
def test_recruit_column_beside_the_waiting_applicants_is_the_new_reserve_count(waiting, recruited):
    table = tables.SupplyTable.of(2, 1, [["단지명", "주택형", "건설 호수", waiting, recruited], ["가람", "55A", "166", "3", "30"]], None, False)

    assert {name: value for name, value in table.rows[1].values.items() if name.endswith("Count")} == {
        "constructedHouseholdCount": "166", "reserveCount": "30"}
    assert table.recruits_reserve


@pytest.mark.parametrize("supplied", ["금회 공급호수", "공급호수", "공급가능 호수"])
def test_supplied_households_beside_the_waiting_applicants_stay_the_recruited_count(supplied):
    # 이번에 공급하는 집 수다. 새로 뽑는 예비자 수로 옮기면 모집수가 비고, 예비자로 잘못 답한 수가 확인된 값이 된다.
    table = tables.SupplyTable.of(2, 1, [["단지명", "주택형", "건설호수", "대기 예비자", supplied], ["가람", "55A", "166", "3", "10"]], None, False)

    assert table.rows[1].values["totalSupplyHouseholdCount"] == "10"
    assert "reserveCount" not in table.rows[1].values


def test_recruit_column_without_waiting_applicants_stays_the_recruited_count():
    table = tables.SupplyTable.of(2, 1, [["단지명", "주택형", "건설 호수", "모집 호수"], ["가람", "55A", "166", "30"]], None, False)

    assert table.rows[1].values["totalSupplyHouseholdCount"] == "30"
    assert not table.recruits_reserve


def test_waiting_applicants_beside_winner_and_reserve_columns_do_not_change_their_meaning():
    # 모집호수를 계·당첨자·예비자로 나눈 표는 대기 예비자 열이 있어도 그대로 읽는다.
    table = tables.SupplyTable.of(2, 1, [
        ["단지명", "주택형", "대기 예비자", "모집호수", None, None], [None, None, None, "계", "당첨자", "예비자"],
        ["가람", "55A", "0", "70", "14", "56"]], None, False)

    assert {name: value for name, value in table.rows[2].values.items() if name.endswith("Count")} == {
        "totalSupplyHouseholdCount": "70", "supplyHouseholdCount": "14", "reserveCount": "56"}


def test_available_supply_column_is_the_recruited_count():
    # 파주 행복주택: '공급가능 호수 (55호)' 열만 이번에 공급하는 호수를 적는다.
    table = tables.SupplyTable.of(2, 2, [["단지명", "금회공급 주택형 (㎡)", "공급가능 호수 (55호)"], ["파주 법원1단지", "16A", "5"]], None, False)

    assert table.rows[1].values["totalSupplyHouseholdCount"] == "5"


def test_reserve_column_is_not_the_target_column_naming_prospective_newlyweds():
    # 울산다운2 A-9블록 공급·임대조건표. 공급대상 칸의 '예비신혼부부'가 예비자 열 머리글로 읽혀 예비자 수가 빠지거나 공급대상 열에 붙었다.
    supply = [
        ["공급형", "주택 형", "공급대상", "금회 공급호수", None, "세대당 계약면적(㎡)", None],
        [None, None, None, None, None, "주거 전용", "주거 공용"],
        [None, None, None, "당첨자 (122)", "예비자 (110)", None, None],
        ["55", "55A", "신혼부부 예비신혼부부 한부모가족", "103", "100", "55.93", "24.1361"],
    ]
    rent = [
        ["공급형", "주택형", "공급대상", "임대조건", None, None, None],
        [None, None, None, "임대보증금", None, None, "월임대료 (원)"],
        [None, None, None, "계", "계약금(5%)", "잔금(95%)", None],
        ["55", "55A", "신혼부부 예비신혼부부 한부모가족", "66,000", "3,300", "62,700", "302,500"],
    ]

    supply_columns = tables.SupplyTable.of(2, 1, supply, None, False).columns
    rent_columns = tables.SupplyTable.of(2, 2, rent, None, False).columns

    assert supply_columns["supplyHouseholdCount"] == 3
    assert supply_columns["reserveCount"] == 4
    assert supply_columns["target"] == 2
    assert "reserveCount" not in rent_columns


def test_house_type_column_stays_the_housing_type_under_a_supply_type_cell_with_one_merged_count():
    # 울산다운2 A-9블록: 공급형 55 아래 주택형 55A·55B가 당첨자·예비자 칸 하나를 함께 쓴다. 병합된 수량 칸은 함께 모집하는 수이고
    # 주택형이 아니다. 공고문이 '주택형'이라 적은 55A·55B가 공고 주택형이고 공급형으로 바꿔 읽지 않는다(사용자 교정).
    rows = [
        ["공급형", "주택형", "공급대상", "당첨자", "예비자", "주거전용", "주거공용"],
        ["55", "55A", "신혼부부", "103", "100", "55.93", "24.1361"],
        [None, "55B", None, None, None, "55.97", "24.1534"],
        ["55 (주거약자용)", "55AS", None, "19", "10", "55.93", "24.1361"],
    ]

    table = tables.SupplyTable.of(2, 1, rows, None, False)

    assert [row.values.get("housingType") for row in table.rows[1:]] == ["55A", "55B", "55AS"]
    assert all(not row.subtypes for row in table.rows[1:])


def test_house_types_with_their_own_counts_stay_application_types_under_a_supply_type_cell():
    rows = [
        ["공급형", "주택형", "공급대상", "당첨자", "주거전용"],
        ["36", "36A1", "청년", "10", "36.59"],
        [None, "36A2", "청년", "8", "36.59"],
    ]

    table = tables.SupplyTable.of(2, 1, rows, None, False)

    assert [row.values.get("housingType") for row in table.rows[1:]] == ["36A1", "36A2"]

def test_table_header_mapping_distinguishes_base_rent_from_conversion_options():
    rows = [
        ["공급형", "공급대상", "임대조건", None, None, None, "임대보증금 최소화", "", "임대보증금 최대화", ""],
        ["", "", "임대보증금", "", "", "월 임대료", "임대보증금", "월임대료", "임대보증금", "월임대료"],
        ["39", "대학생", "계", "계약금", "잔금", None, None, None, None, None],
        [None, None, "56,780,000", "2,839,000", "53,941,000", "260,240", "9,780,000", "397,320",
         "87,780,000", "105,240"],
    ]

    columns = tables.SupplyTable.of(4, 1, rows, None, False).columns

    assert columns["rentalDeposit"] == 2
    assert columns["monthlyRent"] == 5
    assert columns["convertedDeposit"] == 8


# 일반형과 전세형(월임대료 없이 보증금만 내는 조건)의 임대조건을 나란히 둔 표를 PyMuPDF가 읽은 모양(행 일부만).
STANDARD_AND_LUMP_SUM_CELLS = [
    ["단지명", "주택형", "①일반형", None, None, None, None, None, None, "②전세형(월임대료X)", None, None],
    [None, None, "임대보증금(천원)", None, None, "월임대료 (원)", "전환가능 보증금 한도액 (천원)", "최대전환 시 임대조건", None,
     "임대보증금(천원)", None, None],
    [None, None, "계", "계약금", "잔금", None, None, "보증금 (천원)", "월임대료 (원)", "계", "계약금", "잔금"],
    ["경암부향", "39", "9,330", "300", "9,030", "82,630", "(+) 4,000", "13,330", "62,630", "25,856", "300", "25,556"],
]


def test_base_rent_beside_a_lump_sum_deposit_option_is_the_standard_option():
    # 전세형 열 머리글에도 임대보증금·월임대료가 있어 기본 임대조건 열을 정하지 못했고, 원문 대조가 맞는 금액을 모두 비웠다.
    table = tables.SupplyTable.of(4, 2, STANDARD_AND_LUMP_SUM_CELLS, None, False)

    assert (table.columns["rentalDeposit"], table.columns["monthlyRent"]) == (2, 5)
    values = table.rows[3].values
    assert (values["rentalDeposit"], values["rentalDepositUnit"]) == ("9,330", "천원")
    assert (values["monthlyRent"], values["monthlyRentUnit"]) == ("82,630", "원")


def test_lump_sum_deposit_columns_are_the_rent_columns_of_a_table_without_a_standard_option():
    # 전세형 조건만 적은 표에서는 그 열이 임대조건이다. 보증금 후보 열이 하나면 전세형이어도 거르지 않는다.
    rows = [["단지명", "주택형", "전세형", None], [None, None, "임대보증금(천원)", "월임대료 (원)"],
            ["경암부향", "39", "25,856", "0"]]

    assert tables.SupplyTable.of(4, 2, rows, None, False).rows[2].values["rentalDeposit"] == "25,856"


# 임대조건표의 전환가능 보증금 한도액 칸을 PyMuPDF가 읽은 모양(행 일부만). 옆에 전환 뒤 총액인 최대전환 시 보증금 열이 있다.
SAMCHEOK_CONVERSION_CELLS = [
    ["단지명", "주 택 형", "임대조건", None, None, None, "전환가능 보증금 한도액(원)", "최대전환시 임대조건", None],
    [None, None, "임대보증금(원)", None, None, "월임대료 (원)", None, None, None],
    [None, None, None, None, None, None, None, "보증금 (원)", "월임대료 (원)"],
    [None, None, "계", "계약금", "잔금", None, None, None, None],
    ["삼척도계", "46", "24,546,000", "1,200,000", "23,346,000", "92,720", "(+) 6,000,000", "30,546,000", "62,720"],
    [None, None, None, None, None, None, "(-) 20,000,000", "4,546,000", "151,050"],
]
# 한도액 머리글이 부호 칸과 금액 칸을 함께 덮는 표(광주첨단 행복주택)
CHEOMDAN_CONVERSION_CELLS = [
    ["단지명", "공급 형별 (㎡)", "공급대상", None, "임대조건(원)", None, None, None, "전환가능 보증금 한도액 (원)", None,
     "최대전환시 임대조건(원)", None, "최대 거주 기간 (년)"],
    [None, None, None, None, "임대보증금", None, None, "월임대료", None, None, None, None, None],
    [None, None, None, None, "계", "계약금", "잔금", None, None, None, "임대보증금", "월임대료", None],
    ["첨단 H-1BL", "39(창업인)", "청년 창업인", None, "41,848,000", "2,092,400", "39,755,600", "226,670", "(+)",
     "27,000,000", "68,848,000", "91,670", "10년(무자녀) 14년(유자녀))"],
    [None, None, None, None, None, None, None, None, "( - )", "34,000,000", "7,848,000", "325,830", None],
    [None, None, "청 년", "소득(×)", "35,570,000", "1,778,500", "33,791,500", "192,670", "(+)", "23,000,000",
     "58,570,000", "77,670", "10년"],
]
# 증액·감액 조건을 따로 둔 표(충북혁신4)
CHUNGBUK_CONVERSION_CELLS = [
    ["단지명 (블록)", "주택형 (타입)", "임대조건", None, None, None, "증액 (현행 전환요율 5% 적용 시)", None, None,
     "감액 (현행 전환요율 3.5% 적용 시)", None, None],
    [None, None, "임대보증금", None, None, "월 임대료", None, None, None, None, None, None],
    [None, None, "합계", "계약금 (계약 시)", "잔금 (입주 시)", None, "한도액", "보증금", "임대료", "한도액", "보증금", "임대료"],
    ["충북혁신4 (천년나무4)", "059.9800A (59A)", "33,148,000", "6,600,000", "26,548,000", "292,150", "42,000,000",
     "75,148,000", "117,150", "-24,000,000", "9,148,000", "362,150"],
]


def test_conversion_limit_column_is_the_converted_deposit_not_the_deposit_after_maximum_conversion():
    table = tables.SupplyTable.of(2, 3, SAMCHEOK_CONVERSION_CELLS, None, False)

    assert table.columns["convertedDeposit"] == 6
    assert table.rows[4].values["convertedDeposit"] == "6,000,000"
    assert table.rows[4].values["convertedDepositUnit"] == "원"
    # 감액(-) 한도 줄은 전환보증금(증액 한도)이 아니다.
    assert "convertedDeposit" not in table.rows[5].values


@pytest.mark.parametrize(("cell", "expected"), [
    ("(+) 5,000,000 (-) 26,000,000", "5,000,000"),
    ("( ) , (+) 4,000", "4,000"),
    ("27,000,000", "27,000,000"),
    ("( ) , (- ) 6,000", None),
    ("( ) , (+) -", None),
    ("( ) 31000000\n- , ,", None),
])
def test_converted_deposit_cell_is_read_as_its_increase_limit_only(cell, expected):
    rows = [*SAMCHEOK_CONVERSION_CELLS[:4], ["삼척도계", "46", "24,546,000", "1,200,000", "23,346,000", "92,720", cell,
                                             "30,546,000", "62,720"]]

    assert tables.SupplyTable.of(2, 3, rows, None, False).rows[4].values.get("convertedDeposit") == expected


def test_conversion_limit_split_into_sign_and_amount_cells_reads_the_increase_rows():
    table = tables.SupplyTable.of(3, 2, CHEOMDAN_CONVERSION_CELLS, None, False)

    assert table.columns["convertedDeposit"] == 9
    assert [row.values.get("convertedDeposit") for row in table.rows[3:]] == ["27,000,000", None, "23,000,000"]


def _damyang_rent(*rows):
    return [["구간", "임대보증금", "월임대료", "전환가능 보증금 한도액", None, "최대전환 시 임대조건", None],
            [None, None, None, None, None, "임대보증금", "월임대료"], *rows]


def test_conversion_limit_beside_a_bare_sign_cell_reads_the_increase_rows():
    # 담양 통합공공임대 4쪽은 부호를 괄호 없이 왼쪽 칸에 적는다. 1구간은 증액 한도가 없는데(-) 감액 한도 500만원을 한도로 채웠다.
    table = tables.SupplyTable.of(4, 1, _damyang_rent(
        ["1구간", "8,545,000", "93,890", "+", "-", "8,545,000", "93,890"], [None, None, None, "-", "5,000,000", "3,545,000", "108,470"],
        ["3구간", "12,208,000", "134,140", "+", "5,000,000", "17,208,000", "109,140"], [None, None, None, "-", "8,000,000", "4,208,000", "157,470"],
    ), None, False)

    assert table.columns["convertedDeposit"] == 4
    assert [row.values.get("convertedDeposit") for row in table.rows[2:]] == [None, None, "5,000,000", None]


@pytest.mark.parametrize("head", ["구분", "부호", ""])
def test_a_sign_column_under_its_own_header_still_marks_the_decrease_limit(head):
    table = tables.SupplyTable.of(4, 1, [
        ["주택형", "임대보증금(원)", "월임대료(원)", "전환가능 보증금 한도액(원)", None], [None, None, None, head, "한도액"],
        ["26A", "19,760,000", "99,780", "+", "7,000,000"], [None, None, None, "-", "16,000,000"]], None, False)

    assert [row.values.get("convertedDeposit") for row in table.rows[2:]] == ["7,000,000", None]


def test_a_dash_beside_the_conversion_limit_is_not_a_sign_without_an_increase_mark_in_that_column():
    # 월임대료가 없는 전세형의 '-'는 부호가 아니다.
    table = tables.SupplyTable.of(4, 1, [["주택형", "임대보증금", "월임대료", "전환가능 보증금 한도액"], ["59A", "120,000,000", "-", "30,000,000"]], None, False)

    assert table.rows[1].values["convertedDeposit"] == "30,000,000"


def test_a_decrease_line_alone_at_the_top_of_the_next_page_is_not_read_as_the_increase_limit():
    # 부호 칸이 괄호 없는 표(전주 통합공공임대)의 감액 줄만 다음 쪽으로 넘어가면 그 쪽에는 '+'가 없다.
    head = ["구간", "임대보증금", "월임대료", "전환가능 보증금 한도액", None, "전환 후 임대보증금", "전환 후 월임대료"]
    first = tables.SupplyTable.of(6, 1, [head, ["1구간", "12,438,000", "144,360", "+", "5,000,000", "17,438,000", "119,360"]], None, False)
    # 새 쪽 첫 줄의 병합 칸은 None으로도 빈칸으로도 읽힌다.
    for blank in (None, ""):
        rest = tables.SupplyTable.of(7, 1, [[blank, blank, blank, "-", "8,000,000", "4,438,000", "167,690"],
                                            ["2구간", "14,000,000", "150,000", "-", "9,000,000", "5,000,000", "177,000"]], first.columns, False)
        assert [row.values.get("convertedDeposit") for row in rest.rows] == [None, None]

    assert first.rows[1].values["convertedDeposit"] == "5,000,000"


@pytest.mark.parametrize("minus", ["-", "−", "–", "－", "(−)", "(–)", "(－)", "△", "▲", "▽", "▼", "(△)", "감액", "(감액)"])
def test_every_kind_of_minus_marks_the_decrease_limit(minus):
    table = tables.SupplyTable.of(4, 1, _damyang_rent(
        ["1구간", "8,545,000", "93,890", "+", minus, "8,545,000", "93,890"], [None, None, None, minus, "5,000,000", "3,545,000", "108,470"],
        ["3구간", "12,208,000", "134,140", "+", "5,000,000", "17,208,000", "109,140"], [None, None, None, minus, "8,000,000", "4,208,000", "157,470"],
    ), None, False)

    assert table.rows[4].values["convertedDeposit"] == "5,000,000"
    assert [table.rows[at].values.get("convertedDeposit") for at in (3, 5)] == [None, None]


@pytest.mark.parametrize(("cell", "limit"), [
    ("△ 19,000,000", None), ("▲19,000,000", None), ("▽19,000,000", None), ("▼19,000,000", None), ("(△)19,000,000", None),
    ("-19,000,000", None), ("감액 19,000,000", None), ("감액 시 19,000,000", None), ("(감액) 19,000,000", None), ("19,000,000(감액)", None),
    ("5,000,000 (감액 불가)", "5,000,000 (감액 불가)"), ("증액 5,000,000", "증액 5,000,000"), ("(+)5,000,000 △19,000,000", "5,000,000"),
])
def test_an_amount_marked_as_a_decrease_in_its_own_cell_is_not_the_increase_limit(cell, limit):
    table = tables.SupplyTable.of(4, 1, [["주택형", "임대보증금", "월임대료", "전환가능 보증금 한도액"], ["59A", "20,000,000", "300,000", cell]], None, False)

    assert table.rows[1].values.get("convertedDeposit") == limit


def test_the_sign_column_can_write_increase_and_decrease_in_words():
    table = tables.SupplyTable.of(4, 1, _damyang_rent(
        ["1구간", "8,545,000", "93,890", "증액", "5,000,000", "13,545,000", "68,890"], [None, None, None, "감액", "4,000,000", "4,545,000", "105,550"],
    ), None, False)

    assert [row.values.get("convertedDeposit") for row in table.rows[2:]] == ["5,000,000", None]


def test_a_dash_in_the_rent_column_of_the_jeonse_option_is_not_a_sign():
    # 전세형 월임대료 열은 기본 임대조건이 아니라 역할이 없지만, 그 '-'는 한도의 부호가 아니다.
    table = tables.SupplyTable.of(4, 1, [["주택형", "일반형 임대보증금", "일반형 월임대료", "전세형 임대보증금", "전세형 월임대료", "전환가능 보증금 한도액"],
                                         ["59A", "20,000,000", "300,000", "90,000,000", "-", "30,000,000"]], None, False)

    assert table.rows[1].values["convertedDeposit"] == "30,000,000"


def test_increase_limit_column_of_a_table_split_into_increase_and_decrease_is_the_converted_deposit():
    table = tables.SupplyTable.of(4, 1, CHUNGBUK_CONVERSION_CELLS, None, False)

    assert table.columns["convertedDeposit"] == 6
    assert table.rows[3].values["convertedDeposit"] == "42,000,000"


def test_additional_deposit_column_of_a_ten_year_public_rental_is_the_converted_deposit():
    # 평택·안성 10년 공공임대는 전환 한도를 "최대 추가납부 가능 임대보증금액"으로 적는다. 옆의 전환 뒤 보증금은 한도가 아니다.
    increase = tables.SupplyTable.of(7, 2, [
        ["블록", "주택형", "타입", "최대 추가납부 가능 임대보증금액", "보증금 최대 추가납부 시 월임대료 차감액",
         "보증금 최대 추가납부 시 임대보증금", "보증금 최대 추가납부 시 월임대료"],
        ["소사벌B-2", "074.8500A", "74A", "87,000,000", "362,500", "154,980,000", "245,200"]], None, False)
    # 월임대료를 더 내고 보증금을 돌려받는 감액 표에는 증액 한도가 없다.
    decrease = tables.SupplyTable.of(8, 1, [
        ["블록", "주택형", "타입", "최대 추가납부 가능 월임대료", "임대료 최대 추가납부시 임대보증금 환급액",
         "임대료 최대 추가납부시 임대보증금", "임대료 최대 추가납부시 월임대료"],
        ["소사벌B-2", "074.8500A", "74A", "142,910", "49,000,000", "18,980,000", "750,610"]], None, False)

    assert increase.rows[1].values["convertedDeposit"] == "87,000,000"
    assert "convertedDeposit" not in decrease.columns


def test_continued_table_page_reuses_the_previous_page_header_columns():
    headers = [
        ["단지명", "공급형", None, "공급 대상", "모집 호수", "세대 당 계약면적(㎡)", None],
        [None, "주택 구분", "청약 구분", None, "예비자", "주거 전용", "주거 공용"],
        [None, None, None, None, "일반 공급", None, None],
    ]
    continuation_rows = [["Test", "26", "26A", "청년", "20", "26.0000", "15.0000"]]

    inherited = tables.SupplyTable.of(4, 1, headers, None, False).columns
    values = tables.SupplyTable.of(5, 1, continuation_rows, inherited, False).rows[0].values

    assert values == {"complexName": "Test", "supplyType": "26", "housingType": "26A", "target": "청년", "reserveCount": "20",
                      "exclusiveArea": "26.0000", "commonArea": "15.0000"}


def found_on_page(monkeypatch, *cells, page_number=1, previous=None, bottom_first=False):
    """표 인식기가 그 쪽에서 위부터 cells 표들을 찾은 것처럼 해 쪽 표 읽기 결과를 돌려준다."""
    found = [tables.DetectedTable(table, (0, 100 * index, 600, 100 * index + 90)) for index, table in enumerate(cells)]
    monkeypatch.setattr(tables, "detected_tables", lambda page: (found[::-1] if bottom_first else found, False))
    return tables.page_tables(pymupdf.open().new_page(), page_number, previous)


def test_counts_rental_rows_by_housing_type_and_target_filling_merged_cells(monkeypatch):
    assert found_on_page(monkeypatch, RENT_CELLS).rental_keys == {
        ("16A", "대학생·청년(소득無)"), ("16A", "청년(소득有)"), ("16A", "기존거주자(철거민)"), ("21A", "기존거주자(철거민)"),
    }


def test_tables_without_rent_header_are_not_counted(monkeypatch):
    assert found_on_page(monkeypatch, [["형별", "공급호수"], ["16A", "78", "31786000"]]).rental_keys == set()


def test_continued_table_rows_without_housing_type_are_not_counted(monkeypatch):
    continued = [RENT_CELLS[0], RENT_CELLS[1], [None, "고령자", "48000000\n, ,", None, None, "210000\n,", None]]

    assert found_on_page(monkeypatch, continued).rental_keys == set()


def test_complex_location_column_is_mapped_as_address_but_reception_location_is_not():
    located = [["단지명", "주택형", "공급대상", "모집호수", "단지 소재지"], ["Test", "26A", "청년", "20", "서울특별시 중구 세종대로 110"]]
    reception = [["단지명", "주택형", "공급대상", "모집호수", "접수처 위치"], ["Test", "26A", "청년", "20", "서울특별시 강남구 테헤란로 1"]]

    assert tables.SupplyTable.of(4, 1, located, None, False).columns["address"] == 4
    assert "address" not in tables.SupplyTable.of(4, 1, reception, None, False).columns


def test_complex_name_column_that_also_names_the_location_is_not_used_as_address():
    rows = [["단지명(소재지)", "주택형", "공급대상", "모집호수"], ["Test(서울특별시 중구 세종대로 110)", "26A", "청년", "20"]]

    assert "address" not in tables.SupplyTable.of(4, 1, rows, None, False).columns


# 사천벌리1 영구임대 예비입주자 공고 공급표를 PyMuPDF가 읽은 모양 그대로 옮겼다. 병합 칸은 None이다.
SACHEON_SUPPLY_CELLS = [
    ["공급 형별 (㎡)", "건설 세대수 (호)", "세대별 계약면적(㎡)", None, None, None, None, "현재 공가 호수", "금회 모집 예비자", "해당동",
     "구조 및 난방"],
    [None, None, "전용", "주거 공용", "그 밖의 공용면적", None, "합계", None, None, None, None],
    [None, None, None, None, "기타 공용", "주차장", None, None, None, None, None],
    ["26", "298", "26.37", "10.76", "-", "-", "37.13", "77", "110", "101,102", "복도식 개별난방"],
    ["31", "149", "31.32", "10.87", "-", "-", "42.19", "9", "30", "103", None],
]


def test_supply_type_column_and_exclusive_sub_header_under_contract_area_are_read():
    table = tables.SupplyTable.of(1, 1, SACHEON_SUPPLY_CELLS, None, False)

    assert {name: table.columns.get(name) for name in ("housingType", "exclusiveArea", "commonArea")} == {
        "housingType": 0, "exclusiveArea": 2, "commonArea": 3}
    assert table.rows[3].values == {"housingType": "26", "constructedHouseholdCount": "298", "exclusiveArea": "26.37",
                                    "commonArea": "10.76", "reserveCount": "110"}


def test_exclusive_sub_header_under_a_merged_residential_parent_is_read_but_common_columns_are_not():
    rows = [["주택형", "주거", None, "기타 공용", "모집호수"], [None, "전용", "공용", None, None], ["26A", "26.37", "10.76", "3.1", "20"]]

    columns = tables.SupplyTable.of(1, 1, rows, None, False).columns

    assert (columns["housingType"], columns["exclusiveArea"], columns["commonArea"]) == (0, 1, 2)


def test_common_area_sub_header_that_mentions_exclusive_is_not_the_exclusive_area():
    rows = [["주택형", "계약면적", None, "모집호수"], [None, "전용", "공용 (전용 외 면적)", None], ["26A", "26.37", "10.76", "20"]]

    assert tables.SupplyTable.of(1, 1, rows, None, False).columns["exclusiveArea"] == 1


@pytest.mark.parametrize(("header", "expected"), [
    (["공급형", "공급대상", "모집호수"], 0),
    (["공급\n형별", "공급대상", "모집호수"], 0),
    # 다른 주택형 열이 있으면 "공급형"은 보지 않는다. 뒤에 다른 낱말이 붙은 머리글은 주택형 열이 아니다.
    (["공급형", "주택형", "모집호수"], 1),
    (["공급형별 임대보증금", "공급대상", "모집호수"], None),
    # 합계 줄 표기가 이어 붙은 머리글은 주택형 열이지만 '계약면적'처럼 '계'로 시작하는 낱말이 붙으면 아니다.
    (["공급형별총계", "공급대상", "모집호수"], 0),
    (["공급형별계약면적", "공급대상", "모집호수"], None),
])
def test_supply_type_header_is_the_housing_type_only_without_another_type_column(header, expected):
    columns = tables.SupplyTable.of(1, 1, [header, ["26", "청년", "20"]], None, False).columns

    assert columns.get("housingType") == expected


# 사천벌리1 임대조건표(2쪽)를 PyMuPDF가 읽은 모양. 신청자 묶음(가군·나군)이 금액 열을 나눠 덮는 병합 머리글이다.
SACHEON_RENT_CELLS = [
    ["공급형별 (㎡)", "가군(생계·의료급여수급자 등)", None, None, None, "나군(일반 등)", None, None, None],
    [None, "임대보증금(원)", None, None, "월 임대료 (원)", "임대보증금(원)", None, None, "월 임대료 (원)"],
    [None, "계", "계약금 (계약 시)", "잔금 (입주 시)", None, "계", "계약금 (계약 시)", "잔금 (입주 시)", None],
    ["26", "2,520,000", "126,000", "2,394,000", "50,160", "7,648,000", "382,400", "7,265,600", "115,940"],
    ["31", "2,993,000", "149,650", "2,843,350", "59,570", "8,692,000", "434,600", "8,257,400", "127,970"],
]


def test_money_columns_split_by_applicant_group_headers_are_read_per_group():
    row = tables.SupplyTable.of(2, 1, SACHEON_RENT_CELLS, None, False).rows[3]

    # 표 전체로는 보증금·월임대료 열이 둘씩이라 정하지 않고, 묶음마다 계 열(계약금·잔금 아님)과 월임대료 열을 읽는다.
    assert row.values == {"housingType": "26"}
    assert row.target_values == {
        "가군(생계·의료급여수급자 등)": {"rentalDeposit": "2,520,000", "rentalDepositUnit": "원",
                                "monthlyRent": "50,160", "monthlyRentUnit": "원"},
        "나군(일반 등)": {"rentalDeposit": "7,648,000", "rentalDepositUnit": "원",
                     "monthlyRent": "115,940", "monthlyRentUnit": "원"},
    }


@pytest.mark.parametrize("rows", [
    SACHEON_SUPPLY_CELLS,
    # 기본·최대 전환 조건은 신청자 묶음이 아니다. 두 칸이 덮는 금액 필드가 다르다.
    [["주택형", "기본 임대조건", None, "최대 전환 시", None],
     [None, "임대보증금", "월임대료", "임대보증금", "월임대료"],
     ["26A", "10,000,000", "100,000", "20,000,000", "50,000"]],
    # 금액 머리글 자체가 병합된 표(임대보증금 > 계·계약금·잔금)도 묶음이 아니다.
    [["주택형", "임대보증금", None, None, "월임대료"],
     [None, "계", "계약금", "잔금", None],
     ["26A", "10,000,000", "500,000", "9,500,000", "100,000"]],
])
def test_tables_without_applicant_group_headers_have_no_group_values(rows):
    assert all(not row.target_values for row in tables.SupplyTable.of(1, 1, rows, None, False).rows)


def test_block_column_is_the_complex_name():
    # 화성동탄2 리츠 공급표는 단지명 대신 첫 열 머리글이 '블록'이고 값이 '동탄2 A40BL'이다.
    rows = [
        ["블록", "최초 입주지정기간 종료일", "주택형", "세대당 주택면적(㎡)", None, "건설호수", "모집자수"],
        [None, None, None, "주거전용", "주거공용", None, None],
        ["동탄2 A40BL", "2017.04.14", "074.9900A", "74.99", "23.6028", "272", "2"],
    ]

    values = tables.SupplyTable.of(4, 2, rows, None, False).rows[2].values

    assert values["complexName"] == "동탄2 A40BL"
    assert values["housingType"] == "074.9900A"


def test_recruiting_complex_column_is_the_complex_name():
    # 전주 평화 영구임대 임대조건표는 단지명 열 머리글을 '모집 단지'로 둔다. 이 칸을 읽어야 공급행의 단지명을 원문에서 확인한다.
    rows = [
        ["모집 단지", "공급 형별 (㎡)", "가군(생계·의료급여수급자 등)", None, "나군(일반 등)", None],
        [None, None, "임대보증금(원)", "월 임대료 (원)", "임대보증금(원)", "월 임대료 (원)"],
        ["전주 평화 1단지", "26.37", "2,603,000", "51,760", "4,431,000", "82,270"],
    ]

    values = tables.SupplyTable.of(2, 2, rows, None, False).rows[2].values

    assert values["complexName"] == "전주 평화 1단지"
    assert values["housingType"] == "26.37"


def test_supply_type_header_followed_by_the_total_row_label_is_the_housing_type():
    # 대구연호 통합공공임대: 머리글 '공급형별' 아래 첫 줄이 '총계'라 머리글이 "공급형별총계"로 이어진다.
    rows = [
        ["공급형별", "세대당 계약면적(㎡)", None, "공급호수"],
        [None, "주거전용", "주거공용", None],
        ["총계", None, None, "522"],
        ["31A", "31.86", "12.10", "262"],
    ]

    values = tables.SupplyTable.of(4, 1, rows, None, False).rows[3].values

    assert values["housingType"] == "31A"


def test_merged_complex_cell_names_every_row_it_spans():
    # 화성동탄2 리츠: 블록 칸이 세로로 병합돼 아래 행은 칸이 비어(None) 있다. 병합 칸은 위 행 값과 같은 칸이다.
    rows = [
        ["블록", "주택형", "주거전용", "건설호수"],
        ["동탄2 A40BL", "074.9900A", "74.99", "272"],
        [None, "084.9600A", "84.96", "300"],
        ["동탄2 A50BL", "051.9900A", "51.99", "238"],
        ["", "059.6900A", "59.69", "278"],
    ]

    table = tables.SupplyTable.of(4, 2, rows, None, False)

    assert [row.values.get("complexName") for row in table.rows[1:]] == ["동탄2 A40BL", "동탄2 A40BL", "동탄2 A50BL", None]


def test_merged_target_and_rent_cells_belong_to_every_housing_type_row_but_merged_counts_do_not():
    # 광주선운2: 55A-1·55B-1이 공급대상·임대조건 칸 하나를 함께 쓰고 예비자 수는 형마다 따로다. 전환 한도는 위 행이 증액(+),
    # 아래 행이 감액(-) 줄이라 아래 행의 증액 한도도 위 행 값이다. 세로로 병합된 수량 칸(55C-1 예비자 수)은 이어받지 않는다.
    rows = [
        ["공급형별", "공급대상", "대기중인 예비자수", "금회모집 예비자수", "임대보증금(천원)", "월임대료(원)",
         "전환가능 보증금 한도액(천원)", None],
        ["55A-1", "신혼부부·한부모가족", "-", "20", "67,400", "342,610", "(+)", "41,000"],
        ["55B-1", None, "-", "20", None, None, "(-)", "55,000"],
        ["55C-1", None, "-", None, None, None, "(-)", "55,000"],
    ]

    lower, merged_count = tables.SupplyTable.of(4, 2, rows, None, False).rows[2:]

    assert {name: lower.values.get(name) for name in ("target", "reserveCount", "rentalDeposit", "monthlyRent",
                                                      "convertedDeposit")} == {
        "target": "신혼부부·한부모가족", "reserveCount": "20", "rentalDeposit": "67,400", "monthlyRent": "342,610",
        "convertedDeposit": "41,000"}
    assert "reserveCount" not in merged_count.values
    assert merged_count.values["target"] == "신혼부부·한부모가족"


def test_lower_row_keeps_its_own_increase_limit_when_rent_cells_are_merged():
    rows = [
        ["공급형별", "공급대상", "금회모집 예비자수", "임대보증금(천원)", "월임대료(원)", "전환가능 보증금 한도액(천원)", None],
        ["55A-1", "신혼부부", "20", "67,400", "342,610", "(+)", "41,000"],
        ["55B-1", None, "20", None, None, "(+)", "39,000"],
    ]

    lower = tables.SupplyTable.of(4, 2, rows, None, False).rows[2]

    assert lower.values["convertedDeposit"] == "39,000"


def test_supply_area_parent_header_over_exclusive_and_common_columns_is_not_the_supply_area():
    rows = [
        ["블록", "주택형", "세대당 주택면적(㎡)", None, "건설호수"],
        [None, None, "공급면적", None, None],
        [None, None, "주거전용", "주거공용", None],
        ["동탄2 A40BL", "074.9900A", "74.99", "23.6028", "272"],
    ]

    table = tables.SupplyTable.of(4, 2, rows, None, False)

    assert table.rows[3].values["exclusiveArea"] == "74.99"
    assert "supplyArea" not in table.rows[3].values


def test_application_category_column_of_a_permanent_rental_rent_table_is_the_target():
    # 홍성 영구임대: 임대조건표의 대상 열 머리글이 '적용구분'이고 값이 「가」군·「나」군이다.
    rows = [
        ["단지명", "주택형", "적용구분", "임대보증금", "월임대료"],
        ["도청이전신도시 RH10-2BL", "26", "「가」군", "2,669,000", "53,120"],
    ]

    assert tables.SupplyTable.of(1, 2, rows, None, False).rows[1].values["target"] == "「가」군"


# 대구 달서·달성 10년 공공임대 리츠: 주택형(신청형) 칸이 주택타입 행들에 걸쳐 세로 병합되고, 병합된 면적 칸은 None이다.
HOUSE_TYPE_ROWS = [
    ["주택형 (신청형)", "주택 타입", "세대당 주택면적(㎡)", None, "금회 예비입주자 모집 호수"],
    [None, None, "주거 전용", "주거 공용", None],
    ["합 계", None, None, None, "250"],
    ["049.7600A", "49A", "49.76", "17.8623", "35"],
    ["059.9000A", "59A", "59.98", "21.5309", "125"],
    [None, "59A1", None, None, None],
    [None, "59C", None, None, None],
    # 면적 행과 이름 행이 어긋나 이름 없이 면적만 있는 행. 아래 주택타입들이 이 면적을 이어받는다.
    [None, None, "59.99", "21.5345", None],
    [None, "59A2", None, None, None],
    [None, "59D", None, None, None],
    ["059.9000B", "59B", "59.93", "21.5130", "25"],
    [None, "59B1", "59.92", "21.5094", None],
    ["084.0000A", "84A", "84.67", "30.3939", "35"],
    [None, "84B", None, None, None],
    [None, "84A1", "84.96", "30.4980", None],
]


def subtypes_by_housing_type(table):
    return {row.values["housingType"]: [(item.name, item.exclusive_area, item.common_area) for item in row.subtypes]
            for row in table.rows if row.subtypes}


def test_house_type_rows_under_a_merged_housing_type_cell_become_one_subtype_per_house_type_name():
    table = tables.SupplyTable.of(3, 1, HOUSE_TYPE_ROWS, None, False)

    assert subtypes_by_housing_type(table) == {
        "049.7600A": [("49A", 49.76, 17.8623)],
        # 면적이 같아도 공고문이 이름을 나눈 주택타입은 따로다(면적으로 묶지 않음, docs/features/admin/guide.md).
        "059.9000A": [("59A", 59.98, 21.5309), ("59A1", 59.98, 21.5309), ("59C", 59.98, 21.5309),
                      ("59A2", 59.99, 21.5345), ("59D", 59.99, 21.5345)],
        "059.9000B": [("59B", 59.93, 21.513), ("59B1", 59.92, 21.5094)],
        "084.0000A": [("84A", 84.67, 30.3939), ("84B", 84.67, 30.3939), ("84A1", 84.96, 30.498)],
    }
    # 공급행 값은 지금처럼 신청형 행의 칸이다(첫 면적).
    assert table.rows[4].values["exclusiveArea"] == "59.98"


def test_house_type_read_twice_keeps_its_first_values_and_the_notice_order():
    subtypes = [tables.TableSubtype("55A", 55.93, None, None), tables.TableSubtype("55B", 55.97, None, None),
                tables.TableSubtype("55A", 55.99, None, None), tables.TableSubtype("55C", 55.93, None, None)]

    assert tables.unique_subtypes(subtypes) == (tables.TableSubtype("55A", 55.93, None, None),
                                                tables.TableSubtype("55B", 55.97, None, None),
                                                tables.TableSubtype("55C", 55.93, None, None))


def test_subtype_common_and_supply_areas_come_from_its_own_area_row():
    rows = [
        ["주택형", "주택타입", "주거전용", "주거공용", "공급면적", "예비자"],
        ["059.9000A", "59A", "59.98", "21.5309", "81.5109", "10"],
        [None, "59A1", "59.98", "21.5400", "81.5200", None],
        [None, "59C", None, None, None, None],
        ["074.9700A", "74A", "74.97", "26.9119", "101.8819", "5"],
    ]

    table = tables.SupplyTable.of(3, 1, rows, None, False)

    assert table.rows[1].subtypes == (tables.TableSubtype("59A", 59.98, 21.5309, 81.5109),
                                      tables.TableSubtype("59A1", 59.98, 21.54, 81.52),
                                      tables.TableSubtype("59C", 59.98, 21.54, 81.52))
    assert table.rows[4].subtypes == (tables.TableSubtype("74A", 74.97, 26.9119, 101.8819),)


def test_house_type_column_headed_as_housing_kind_is_read_when_its_cells_are_type_codes():
    # 부천시 행복주택: 공급형별(16) 옆에 주택타입을 '주택 유형'(16A, 36A·36B)으로 적는다. 이 열을 읽지 못하면 모델이 주택유형
    # 표기로 낸 주택형 이름이 공급형별 열과 달라 원문에서 확인되지 않고 비워진다.
    rows = [
        ["공급 형별", "공급 대상", "예비자 모집 호수", "주택 유형", "주거 전용", "임대보증금(천원)"],
        ["16", "청년 계층", "30", "16A", "16.75", "26,856"],
        ["36", "신혼부부", "60", "36A", "36.14", "69,624"],
        [None, None, None, "36B", None, None],
        ["44", "신혼부부", "10", "44", "44.98", "122,860"],
    ]

    table = tables.SupplyTable.of(2, 1, rows, None, False)

    assert (table.columns["housingType"], table.columns["houseType"]) == (0, 3)
    assert table.rows[2].subtypes == (tables.TableSubtype("36A", 36.14, None, None), tables.TableSubtype("36B", 36.14, None, None))
    # 주택타입 하나만 가리키는 행에서는 그 주택타입 표기도 주택형 이름으로 받는다. 둘을 가리키면 공급형별 표기만 받는다.
    values = {row.id: row.values for row in table.rows}
    assert source_check.source_texts("housingType", ["P2:T1:R2"], values) == ["16", "16A"]
    assert source_check.source_texts("housingType", ["P2:T1:R3", "P2:T1:R4"], values) == ["36"]
    # '주택 유형' 열에 임대유형을 적은 표는 주택타입 열이 아니다.
    kinds = [["주택형", "주택 유형", "주거 전용", "예비자"], ["26A", "행복주택", "26.77", "10"], ["36A", "국민임대", "36.96", "5"]]
    assert "houseType" not in tables.SupplyTable.of(2, 1, kinds, None, False).columns
    # 형 번호만 적은 열은 주택타입이 아니다. 주택형 칸에 묶어 적은 세부 타입(26B/C)을 그대로 읽는다.
    numbers = [["주택형", "주택 유형", "주거 전용", "예비자"], ["26A", "26", "26.77", "10"], ["26B/C", "26", "26.70/ 26.71", "5"]]
    numbered = tables.SupplyTable.of(2, 1, numbers, None, False)
    assert "houseType" not in numbered.columns and [subtype.name for subtype in numbered.rows[2].subtypes] == ["26B", "26C"]
    # 한 칸에 여러 표기를 쌓은 열은 칸 하나가 주택타입 하나가 아니다.
    stacked = [rows[0], rows[1], ["36", "신혼부부", "60", "36A\n36B", "36.14", "69,624"]]
    assert "houseType" not in tables.SupplyTable.of(2, 1, stacked, None, False).columns
    # 머리글을 다시 적고 병합된 주택타입 행(36B)으로 시작하는 다음 쪽 표는 앞 쪽 공급형별에 이어진 표다.
    continued = tables.SupplyTable.of(3, 1, [rows[0], [None, None, None, "36B", None, None], rows[1]], None, False)
    assert continued.columns["houseType"] == 3 and continued.continues_subtypes


def test_housing_type_with_a_house_type_whose_area_is_blank_has_no_subtypes():
    rows = [
        ["주택형", "주택타입", "주거전용", "예비자"],
        ["059.9000A", "59A", "59.98", "10"],
        [None, "59A1", "", None],
        ["074.9700A", "74A", "74.97", "5"],
    ]

    table = tables.SupplyTable.of(3, 1, rows, None, False)

    assert [row.subtypes for row in table.rows] == [(), (), (), (tables.TableSubtype("74A", 74.97, None, None),)]


def test_table_without_a_house_type_column_has_no_subtypes():
    rows = [
        ["주택형", "주거전용", "주거공용", "예비자"],
        ["059.9000A", "59.98", "21.5309", "10"],
        [None, "59.99", "21.5345", None],
    ]

    table = tables.SupplyTable.of(3, 1, rows, None, False)

    assert "houseType" not in table.columns
    assert all(row.subtypes == () for row in table.rows)


def test_single_cell_entrant_recruitment_header_is_the_recruitment_column():
    from ai_worker.tables import _table_field_columns
    # 한 칸짜리 "입주자 모집호수"는 모집호수 열이고, 모집호수 아래로 나뉜 입주자 하위 열만 당첨자 열이다.
    assert _table_field_columns([["단지명", "주택형", "입주자 모집호수"], ["A", "59", "10"]])["totalSupplyHouseholdCount"] == 2
    split = _table_field_columns([["단지명", "주택형", "모집호수", None, None], [None, None, "계", "입주자", "예비자"],
                                  ["A", "59", "13", "0", "13"]])
    assert (split["totalSupplyHouseholdCount"], split["supplyHouseholdCount"], split["reserveCount"]) == (2, 3, 4)


def test_ruled_supply_table_is_read_even_when_layout_analysis_calls_it_a_picture(monkeypatch):
    # 울산다운2 A-9블록 공고문은 레이아웃 분석이 선으로 그린 공급표를 그림으로 보고, 표 인식이 표를 0개로 돌려줘 추출이 멈췄다.
    from conftest import grid_page

    def picture_only(page):
        page.layout_information = [(*page.rect, "picture")]

    monkeypatch.setattr(pymupdf.Page, "get_layout", picture_only)
    document = pymupdf.open()
    page = grid_page(document, [
        ["공급형", "주택형", "공급대상", "당첨자", "주거전용", "주거공용"],
        ["55", "55A", "신혼부부", "103", "55.93", "24.1361"],
    ])

    detected, failed = tables.detected_tables(page)

    assert not failed
    assert len(detected) == 1
    assert detected[0].cells[1][1] == "55A"


def test_tables_found_only_without_layout_analysis_are_kept_only_when_they_look_like_supply_tables(monkeypatch):
    # 자산 기준표는 셀 문장 속 '임대보증금' 때문에 공급표로 분류된다. 레이아웃 분석이 버린 쪽에서 다시 찾을 때는 받지 않는다.
    from conftest import grid_page

    monkeypatch.setattr(pymupdf.Page, "get_layout",
                        lambda page: setattr(page, "layout_information", [(*page.rect, "picture")]))
    asset_rules = grid_page(pymupdf.open(), [
        ["구분", "산정 기준", "비고"],
        ["부채", "임대보증금 및 대출금", "차감"],
    ])
    schedule = grid_page(pymupdf.open(), [
        ["단지명", "동호지정일정", "접수장소"],
        ["경주건천", "2026.11.24.", "지사"],
        ["경주안강", "2026.11.25.", "지사"],
    ])

    assert tables.detected_tables(asset_rules) == ([], False)
    assert tables.detected_tables(schedule) == ([], False)


def _only_first_table_found(monkeypatch):
    """레이아웃 분석이 쪽의 첫 표만 찾은 것처럼 한다. 선 기준 찾기(use_layout=False)는 그대로 둔다."""
    find_tables = pymupdf.Page.find_tables

    def layout_misses_the_rest(page, *args, use_layout=True, **options):
        found = find_tables(page, *args, use_layout=False, **options)
        if use_layout:
            found.tables = found.tables[:1]
        return found

    monkeypatch.setattr(pymupdf.Page, "find_tables", layout_misses_the_rest)


def _stacked_page(*grids):
    """표 여럿을 위에서 아래로 그린 쪽."""
    page = pymupdf.open().new_page(width=700, height=800)
    top = 40
    for rows in grids:
        width = 640 / len(rows[0])
        for row_index, row in enumerate(rows):
            for column, value in enumerate(row):
                rect = pymupdf.Rect(30 + column * width, top + row_index * 30, 30 + (column + 1) * width, top + (row_index + 1) * 30)
                page.draw_rect(rect)
                page.insert_text((rect.x0 + 3, rect.y0 + 18), value, fontname="korea", fontsize=8)
        top += len(rows) * 30 + 50
    return page


_COMPLEXES = [["단지명", "단지위치", "건설호수"], ["양산물금2 H-1BL", "물금읍 청운로 42", "900호"], ["양산사송 H-1BL", "동면 내송큰들로 94", "200호"]]
_MULGEUM = [["공급형별", "공급대상", "모집 예비자수", "임대보증금", "월임대료", "주거전용"],
            ["26", "고령자", "20", "19,760", "99,780", "26.17"], ["39", "신혼부부", "50", "32,000", "161,600", "39.68"]]
_SASONG = [["공급형별", "공급대상", "모집 예비자수", "임대보증금", "월임대료", "주거전용"], ["26", "고령자", "15", "16,720", "84,430", "26.07"]]


def test_supply_table_missed_by_layout_analysis_is_read_beside_the_tables_it_found(monkeypatch):
    # 양산시 행복주택 공고문 3쪽은 레이아웃 분석이 단지 개요표만 찾고 물금2 공급표를 놓쳐, 그 단지의 주택형·보증금이 모두 빠졌다.
    _only_first_table_found(monkeypatch)

    detected, failed = tables.detected_tables(_stacked_page(_COMPLEXES, _MULGEUM, _SASONG))

    assert not failed
    assert [table.cells for table in detected] == [_COMPLEXES, _MULGEUM, _SASONG]


def test_missed_supply_table_counting_households_by_applicant_is_added(monkeypatch):
    # 익산 부송에코르 공급표는 공급세대수를 신청 대상별 열로만 나눠 적어, 모집수로 읽히는 열이 없다.
    _only_first_table_found(monkeypatch)
    supply = [["주택형", "주거전용", "다자녀가구", "신혼부부"], ["59A", "59.9288", "8", "8"], ["59B", "59.3359", "8", "8"]]

    detected, _ = tables.detected_tables(_stacked_page(_COMPLEXES, supply))

    assert [table.cells for table in detected] == [_COMPLEXES, supply]


def test_tables_are_kept_in_reading_order_when_the_missed_one_comes_first(monkeypatch):
    # 표 번호와 열 역할 물려받기, 표 위 제목 읽기는 표가 위에서 아래 순서라고 본다.
    find_tables = pymupdf.Page.find_tables

    def layout_finds_the_last(page, *args, use_layout=True, **options):
        found = find_tables(page, *args, use_layout=False, **options)
        if use_layout:
            found.tables = found.tables[-1:]
        return found

    monkeypatch.setattr(pymupdf.Page, "find_tables", layout_finds_the_last)

    detected, _ = tables.detected_tables(_stacked_page(_MULGEUM, _SASONG))

    assert [table.cells for table in detected] == [_MULGEUM, _SASONG]


@pytest.mark.parametrize("other", [
    pytest.param([["단지명", "주택형", "신청접수", "당첨발표"], ["울산우진", "33", "2026.10.14", "2027.01.30"]], id="일정표"),
    pytest.param([["단지명", "주택형", "신청접수", "당첨발표"], ["울산우진", "33", "10.14(수)", "01.30"]], id="월.일로 적은 일정표"),
    pytest.param([["구분", "산정 기준", "금액"], ["부채", "임대보증금 및 대출금", "33,700"]], id="자산 기준표"),
])
def test_missed_table_that_is_not_a_supply_table_is_not_added(monkeypatch, other):
    _only_first_table_found(monkeypatch)

    page = _stacked_page(_SASONG, other)

    detected, _ = tables.detected_tables(page)

    assert [table.cells for table in detected] == [_SASONG]
    # 표로 넣지 않은 글은 본문 글에 남아야 접수·발표 날짜를 읽는다.
    assert other[1][-1] in tables._words_outside(page, [table.bbox for table in detected])


@pytest.mark.parametrize(("applied", "announced"), [("10.14(수)", "11.20(금)"), ("2026.10.14", "2026.11.20"), ("'26.10.14.(수)", "'26.11.20.(금)")])
def test_schedule_table_is_not_sent_as_a_supply_table(applied, announced):
    # 면적은 소수점 있는 수라 날짜와 모양이 같다. 일정표를 공급표로 보면 공급 단계에 모집과 상관없는 줄이 섞인다.
    schedule = [["구분", "신청접수", "서류제출대상자 발표", "서류제출", "당첨자 발표"], ["일정", applied, applied, applied, announced]]

    found = tables.page_tables(_stacked_page(schedule), 9, None)

    assert found.supply_tables == []
    assert announced in found.notice_tables[0].text


@pytest.mark.parametrize("schedule", [
    # 제천장락1 50년 공공임대: 마지막 열 '예비입주자 당첨발표'를 예비자 수 열로 읽었다.
    pytest.param([["단지명", "주택형", "신청순위", "신청접수", "예비입주자 당첨발표"],
                  ["제천장락1", "49", "1순위", "2026.11.24", "2027.02.02"], [None, None, "2순위", "2026.11.25", None]], id="순위마다 다른 접수일"),
    # 충주 국민(매입)임대: 단지마다 하루씩 접수한다.
    pytest.param([["단지명", "주택형", "신청일시", "신청장소"], ["더푸른", "28㎡", "2026.12.29", "101동"],
                  ["호암부강", "26,27㎡", "2026.11.25", "101동"]], id="단지마다 다른 신청일"),
    pytest.param([["단지명", "주택형", "신청접수", "당첨자 발표"], ["가람", "26A", "2026.11.24", "2027.02.02"],
                  ["나래", "36A", "2026.11.25", "2027.02.02"]], id="당첨자 발표일"),
])
def test_schedule_table_per_housing_type_reaches_the_notice_stage(schedule):
    found = tables.page_tables(_stacked_page(schedule), 4, None)

    assert found.supply_tables == []
    assert "2026.11.25" in found.notice_tables[0].text


@pytest.mark.parametrize("supply", [
    [["단지명", "주택형", "모집가구", "신청접수"], ["가람", "26A", "20", "2026.11.24"]],
    [["단지명", "주택형", "모집호수", None, "신청접수"], [None, None, "남", "여", None], ["가람", "26A", "12", "8", "2026.11.24"]],
])
def test_a_supply_table_with_an_application_date_column_stays_in_the_supply_stage(supply):
    assert len(tables.page_tables(_stacked_page(supply), 4, None).supply_tables) == 1


def test_a_continued_supply_table_whose_common_area_looks_like_a_date_is_still_a_supply_table():
    head = ["단지명", "주택형", "공급대상", "모집호수", "주거전용", "주거공용"]
    selected = _notice(([head, ["가람", "26A", "청년", "20", "26.73", "13.07"]],), ([["가람", "36A", "고령자", "3", "36.92", "12.10"]],))

    assert [row.values.get("housingType") for table in selected.supply_tables for row in table.rows][-1] == "36A"


_RENT_BY_RANK = [["임대조건", "1순위", "2·3순위"], ["임대보증금", "1,000,000", "2,000,000"]]


@pytest.mark.parametrize(("criteria", "written"), [
    ([["순위", "소득기준", "자산기준"], ["2순위", "100% 이하 4,576,036원", "총자산 34,500만원 이하"], ["3순위", "4,576,036원", "4,084,215원"]],
     "총자산 34,500만원 이하"),
    ([["평가항목", "평가요소", "배점"], ["소득수준", "2,669,354원, 3,519,762원, 4,084,215원", "3점"]], "2,669,354원"),
    ([["가구\n원수", "50%", "100%"], ["1인", "2,669,354", "4,576,036"], ["2인", "3,519,762", "6,452,897"]], "6,452,897"),
    ([["구분", "1인가구", "2인가구"], ["130%", "5,720,045원", "8,212,778원"], ["200%", "8,389,399원", "12,319,167원"]], "12,319,167원"),
    ([["구분", "총자산", "자동차"], ["청년", "251,000,000원", "45,420,000원"], ["신혼부부", "345,000,000원", "45,420,000원"]], "345,000,000원"),
    ([["신청할 수 있는 금액 상한", None, None], ["순위", "소득기준", "자산기준"], ["2순위", "4,576,036원", "345,000,000원"], ["3순위", "4,576,036원", "-"]],
     "345,000,000원"),
    ([["가구원수", "1", "2"], ["100%", "4,576,036원", "6,452,897원"], ["120%", "5,491,243원", "7,743,476원"]], "7,743,476원"),
    # 머리글이 표 밖 글에만 있는 기준표는 가구원 수나 순위로 시작한다.
    ([["4인", "8,802,202", "9,682,422"], ["5인", "9,326,985", "10,259,684"]], "10,259,684"),
    ([["3순위", "4,576,036원", "251,000,000원"], ["4순위", "-", "251,000,000원"]], "251,000,000원"),
])
def test_eligibility_criteria_after_a_supply_table_with_as_many_columns_reach_the_eligibility_stage(monkeypatch, criteria, written):
    # 전북 청년 매입임대: 앞 쪽 임대조건 표와 칸 수가 같은 소득·자산 기준표를 그 이어짐으로 보고 신청자격 단계에서 뺐다.
    # 총자산·자동차 상한이 경고 없이 사라졌다.
    before = found_on_page(monkeypatch, _RENT_BY_RANK)
    assert before.supply_tables

    found = found_on_page(monkeypatch, criteria, page_number=2, previous=before.continuation)

    assert written in "".join(table.text for table in found.notice_tables)


@pytest.mark.parametrize("rest", [
    [["4인", "8,802,202", "9,682,422"], ["5인", "9,326,985", "10,259,684"]],
    [["100%", "4,576,036원", "6,452,897원"], ["120%", "5,491,243원", "7,743,476원"]],
    [["청년", "251,000,000원", "45,420,000원"], ["신혼부부", "345,000,000원", "45,420,000원"]],
])
@pytest.mark.parametrize("bottom_first", [False, True])
def test_the_rest_of_criteria_that_began_below_a_rent_table_reach_the_eligibility_stage(monkeypatch, rest, bottom_first):
    # 다음 쪽 첫 표는 앞 쪽의 맨 아래 표에서 이어진다. 그 위의 임대조건 표에서 이어진 것이 아니다. 표 인식기는 표를 위부터 주지 않기도 한다.
    before = found_on_page(monkeypatch, _RENT_BY_RANK, [["구분", "소득기준", "자산기준"], ["장애인", "상담", "상담"]], bottom_first=bottom_first)

    found = found_on_page(monkeypatch, rest, page_number=2, previous=before.continuation)

    assert rest[1][1] in "".join(table.text for table in found.notice_tables)


def test_the_rest_of_criteria_on_the_next_page_reach_the_eligibility_stage(monkeypatch):
    # 광주첨단 행복주택: 최종 소득·자산 기준표가 두 쪽에 걸친다. 다음 쪽에는 머리글이 없다.
    head = ["구분", "가구원 수", "출생자녀 수", "최종 소득·자산기준", "총자산", "자동차"]
    rows = [["세대원(본인)", size, "0인", "120%", "251,000,000원", "45,420,000원"] for size in ("1인", "2인", "3인")]
    before = found_on_page(monkeypatch, [head, *rows])

    found = found_on_page(monkeypatch, rows, page_number=2, previous=before.continuation)

    assert "45,420,000원" in "".join(table.text for table in found.notice_tables)


@pytest.mark.parametrize("target", ["청년(소득기준 100% 이하)", "1인가구, 2인가구 청년"])
def test_a_continued_rent_row_that_names_an_income_criterion_is_still_only_a_supply_table(monkeypatch, target):
    before = found_on_page(monkeypatch, [["주택형", "공급대상", "임대보증금", "월임대료"], ["26A", "청년", "15,878,000", "86,000"]])

    found = found_on_page(monkeypatch, [["36A", target, "25,878,000", "126,000"], ["36B", "고령자", "24,000,000", "120,000"]],
                          page_number=2, previous=before.continuation)

    assert [row.values.get("housingType") for row in found.supply_tables[0].rows] == ["36A", "36B"]
    assert not found.supply_tables[0].ambiguous and found.notice_tables == []


def test_a_continued_supply_table_whose_first_row_has_no_area_or_amount_is_still_only_a_supply_table(monkeypatch):
    # GH 행복주택: 이어진 공급표의 첫 줄은 면적 칸이 위 칸과 병합돼 비어 있다.
    head = ["주택형", "공급대상", "모집호수", "주거전용", "주거공용"]
    before = found_on_page(monkeypatch, [head, ["26A", "청년", "39", "26.44", "15.24"]])

    found = found_on_page(monkeypatch, [["26B", "고령자", "2", None, None], ["36A", "청년", "10", "36.59", "20.32"]],
                          page_number=2, previous=before.continuation)

    assert [row.values.get("housingType") for row in found.supply_tables[0].rows] == ["26B", "36A"]
    assert found.notice_tables == []


@pytest.mark.parametrize("first_row", [["26B", "고령자", None, None, None], [None, "1인가구 청년", "2", "26.44", "15.24"]])
def test_a_supply_table_that_continues_over_three_pages_is_only_a_supply_table_on_each_page(monkeypatch, first_row):
    # 불확실한 표로 두면 주택형 누락 검사(type_cells)가 그 쪽과 뒤쪽의 주택형을 세지 않는다.
    first = found_on_page(monkeypatch, [["주택형", "공급대상", "모집호수", "주거전용", "주거공용"], ["26A", "청년", "39", "26.44", "15.24"]])
    second = found_on_page(monkeypatch, [first_row, ["36A", "청년", "10", "36.59", "20.32"]], page_number=2, previous=first.continuation)

    third = found_on_page(monkeypatch, [["46A", "청년", "10", "46.59", "20.32"]], page_number=3, previous=second.continuation)

    assert [table.ambiguous for found in (second, third) for table in found.supply_tables] == [False, False]
    assert third.supply_tables[0].rows[0].values["housingType"] == "46A"


@pytest.mark.parametrize("counts", [("우선공급", "일반공급"), ("다자녀가구", "신혼부부")])
def test_a_missed_table_that_splits_its_count_beside_the_constructed_households_is_a_supply_table(monkeypatch, counts):
    _only_first_table_found(monkeypatch)
    supply = [["주택형", "건설호수", "주거전용", *counts], ["59A", "100", "59.92", "8", "8"]]

    found = tables.page_tables(_stacked_page(_COMPLEXES, supply), 2, None)

    assert supply in [table.cells for table in found.supply_tables]


def test_complex_overview_gives_only_the_areas_of_its_housing_types(monkeypatch):
    # 익산 행복주택은 16형만 모집하는데 단지전체현황에는 26형도 있다. 공급표로 더하면 모집하지 않는 주택형이 생긴다. 면적은 이 표에만 있다.
    _only_first_table_found(monkeypatch)
    overview = [["공급형별", "공급대상", "건설호수", "주거전용"], ["16", "대학생", "216", "16.85"], ["26", "대학생", "86", "26.65"]]

    found = tables.page_tables(_stacked_page(_SASONG, overview), 2, None)

    assert [table.cells for table in found.supply_tables] == [_SASONG]
    assert len(found.table_boxes) == 1
    assert [(area.housing_type, area.area, area.page) for area in found.type_areas] == [("16", 16.85, 2), ("26", 26.65, 2)]


def test_unreadable_missed_table_does_not_lose_the_tables_already_found(monkeypatch):
    # 칸을 읽지 못한 표 하나로 쪽 전체가 실패하면, 레이아웃 분석이 잘 찾은 공급표까지 버리고 추출이 멈춘다.
    _only_first_table_found(monkeypatch)
    table_cells = tables._table_cells

    def broken_below_the_first(page, table):
        if table.bbox[1] > 100:
            raise ValueError("표 셀의 원문을 좌표에서 읽지 못했습니다.")
        return table_cells(page, table)

    monkeypatch.setattr(tables, "_table_cells", broken_below_the_first)

    detected, failed = tables.detected_tables(_stacked_page(_SASONG, _MULGEUM))

    assert (failed, [table.cells for table in detected]) == (False, [_SASONG])


def test_page_frame_around_found_tables_is_not_added_as_a_table(monkeypatch):
    # 부송에코르 공고문은 쪽 테두리를 선 기준으로 찾으면 표를 품은 55열짜리 표가 된다.
    page = _stacked_page(_SASONG, _MULGEUM)
    found = pymupdf.Page.find_tables(page, use_layout=False).tables

    class Frame:
        bbox = (0, 0, 700, 800)
        rows = found[0].rows
        extract = staticmethod(found[0].extract)

    monkeypatch.setattr(pymupdf.Page, "find_tables", lambda page, use_layout=True, **options:
                        type("Found", (), {"tables": found[:1] if use_layout else [Frame, *found]}))

    detected, _ = tables.detected_tables(page)

    assert [table.cells for table in detected] == [_SASONG, _MULGEUM]


@pytest.mark.parametrize("header, field", [
    ("공급 호수", "totalSupplyHouseholdCount"), ("금회 공급호수", "totalSupplyHouseholdCount"),
    ("공급세대수", "totalSupplyHouseholdCount"),
    ("건설 호수", "constructedHouseholdCount"), ("대기 중인 예비 자수", None),
])
def test_supply_count_column_is_the_recruitment_count_only_without_other_count_columns(header, field):
    # 학익 SK VIEW: '공급 호수'만 있는 표의 공급호수는 이번 공고 모집수다. 건설호수·대기 중인 예비자수는 모집수가 아니다.
    columns = tables.SupplyTable.of(1, 1, [["주택형", header, "주거전용"], ["38", "80", "38.9945"]], None, False).columns

    assert {name for name, column in columns.items() if column == 1} == ({field} if field else set())


def test_supply_count_column_is_not_the_recruitment_count_next_to_a_recruitment_column():
    columns = tables.SupplyTable.of(1, 1, [["주택형", "공급호수", "모집호수"], ["38", "100", "80"]], None, False).columns

    assert columns["totalSupplyHouseholdCount"] == 2



def test_construction_and_supply_count_columns_side_by_side_keep_their_roles():
    columns = tables.SupplyTable.of(1, 1, [["주택형", "건설호수", "공급호수", "주거전용"], ["38", "120", "80", "38.9945"]],
                                    None, False).columns

    assert (columns["constructedHouseholdCount"], columns["totalSupplyHouseholdCount"]) == (1, 2)


def test_complex_candidates_come_only_from_the_complex_name_column():
    # 단지 한 곳 공고(학익 SK VIEW)는 단지명 열이 없고 첫 열이 주택유형이다. 그 값을 단지명 후보로 주면 모델이 단지 개요를 만들지 않는다.
    one_complex = [["주택유형", "주택형", "공급 호수", "주거전용", "주거공용"],
                   ["국민임대 (재개발임대주택)", "38", "80", "38.9945", "13.6271"]]
    several = [["단지명", "주택형", "공급 호수", "주거전용", "주거공용"],
               ["단지A", "26", "10", "26.44", "15.20"], [None, "36", "5", "36.00", "17.00"], ["단지B", "26", "4", "26.44", "15.20"]]

    def candidates(cells):
        return tables._complex_name_candidates(cells, tables.SupplyTable.of(1, 1, cells, None, False).columns)

    assert candidates(one_complex) == []
    assert candidates(several) == ["단지A", "단지B"]
    # 첫 열이 아니라 단지명 역할 열을 읽는다.
    second = [["구분", "단지명", "주택형", "공급 호수", "주거전용"], ["국민임대", "단지D", "26", "10", "26.44"]]
    assert candidates(second) == ["단지D"]
    district = [["지구", "주택형", "공급 호수", "주거전용", "주거공용"], ["화성동탄2", "26", "10", "26.44", "15.20"]]
    assert candidates(district) == ["화성동탄2"]
    # 단지명 열 역할을 읽지 못한 표는 첫 열을 본다(전주 평화 공고의 '모집 단지' 머리글).
    recruiting = [["모집 단지", "주택형", "공급 호수", "주거전용", "주거공용"], ["전주 평화 1단지", "26", "10", "26.44", "15.20"]]
    assert candidates(recruiting) == ["전주 평화 1단지"]
    assert tables._complex_name_candidates([["단지C", "26", "10"]], {}) == ["단지C"]
    # 일정표가 공급표로 잡혀도 첫 열 머리글이 신청자격이면 단지명이 아니다(학익 SK VIEW 4쪽).
    schedule = [["신청자격", "신청접수", "당첨자 발표"], ["당해 사업지구 철거민·세입자", "26.12.01", "27.01.13"]]
    assert tables._complex_name_candidates(schedule, {"supplyHouseholdCount": 1}) == []
    # 첫 열 머리글이 단지명 역할 규칙에 없어도 단지를 가리키면 첫 열을 본다(다산메트로3단지 임대조건표의 '주택명').
    named = [["주택명", "주 택 형", "임대보증금"], ["다산 메트로3단지", "59", "10,000"]]
    assert tables._complex_name_candidates(named, {"housingType": 1, "rentalDeposit": 2}) == ["다산 메트로3단지"]


def test_first_column_under_a_header_that_does_not_name_a_complex_gives_no_complex_candidates(monkeypatch):
    # 부천시 행복주택: 공급표로 잡힌 소득 기준표·청약 절차 표의 첫 열이 단지명 후보로 넘어가 본문 단계가 단지 개요를 만들지 않았다.
    income = [["가구원수", "일반 신혼부부", None, "맞벌이 신혼부부", None],
              ["2인", "5,416,000", "6,499,000", "6,499,000", "7,583,000"],
              ["3인", "7,198,000", "8,638,000", "8,638,000", "10,077,000"]]
    steps = [["1단계", "주택형 선택", "2단계"], ["지구(블록) 선택", "26A", "신청서 작성"]]
    # 구간별 임대조건표는 머리글에 임대조건이 있어 공급표로 확실히 잡히고 금액 열도 읽힌다. 그래도 첫 열 '구간'은 단지가 아니다.
    brackets = [["구간", "임대보증금", "월임대료"], ["1구간", "10,000,000", "100,000"], ["2구간", "20,000,000", "200,000"]]
    found = found_on_page(monkeypatch, income, steps, brackets)
    assert len(found.supply_tables) == 3 and found.complex_candidates == []


# SH 제52차 장기전세주택 공고의 공급표 모양. '전용 면적' 열에는 형 번호(49)를, '세대당 계약면적 > 주거 전용' 열에 실제 면적을 적고
# 보증금은 '전세금액 > 계'(천원)다.
_JEONSE_HEADER = [
    ["자치구", "단지명", "전용 면적\n(㎡)", "유형", "공급\n호수", "전세금액(천원)", None, None, "세대 당 계약면적(㎡)", None, None, None],
    [None, None, None, None, None, "계", "계약금\n(계약시)\n10%", "잔금\n(입주시)\n90%", "주거\n전용", "주거\n공용", "기타\n공용", "합계"],
]
_JEONSE_ROWS = [
    ["", "계", "", "", "240", "", "", "", "", "", "", ""],
    ["강서구", "마곡 16단지", "51", "일반", "60", "426,660", "42,666", "383,994", "51.30", "22.63", "45.05", "118.98"],
    [None, None, "59", "일반", "134", "483,600", "48,360", "435,240", "59.55", "25.91", "52.29", "137.75"],
    [None, None, None, "주거약자", "12", "483,600", "48,360", "435,240", "59.55", "25.91", "52.29", "137.75"],
]


def test_jeonse_supply_table_reads_type_number_area_and_deposit_from_their_own_columns():
    rows = _JEONSE_HEADER + _JEONSE_ROWS

    values = [tables._table_row_field_values(rows, index) for index in (3, 4, 5)]

    assert [row.get("housingType") for row in values] == ["51", "59", None]
    assert [row["exclusiveArea"] for row in values] == ["51.30", "59.55", "59.55"]
    assert [row["commonArea"] for row in values] == ["22.63", "25.91", "25.91"]
    # 계약금·잔금이 아니라 전세금 전체이고 단위는 머리글의 천원이다.
    assert [row["rentalDeposit"] for row in values] == ["426,660", "483,600", "483,600"]
    assert {row["rentalDepositUnit"] for row in values} == {"천원"}
    # 앞의 데이터 줄 숫자가 머리글 뒤에 이어 붙어도 공급호수 열을 놓치지 않는다.
    assert [row["totalSupplyHouseholdCount"] for row in values] == ["60", "134", "12"]


def test_two_exclusive_area_columns_with_decimal_areas_are_not_split_into_a_type_number():
    rows = [row[:2] + [area] + row[3:] for row, area in zip(_JEONSE_HEADER + _JEONSE_ROWS,
                                                         ["전용 면적", None, "", "51.30", "59.55", None])]

    columns = tables._table_field_columns(rows)

    assert "housingType" not in columns and "exclusiveArea" not in columns


def test_a_housing_type_column_is_kept_beside_a_type_number_column():
    rows = [["주택형", *row[1:]] if index == 0 else [f"{51 + index}A", *row[1:]] for index, row in
            enumerate(_JEONSE_HEADER + _JEONSE_ROWS)]

    columns = tables._table_field_columns(rows)

    assert (columns["housingType"], columns["exclusiveArea"]) == (0, 8)


@pytest.mark.parametrize("winner, value, added", [("-", 4, True), ("-", 0, False), ("3", 7, True), ("3", 3, False)])
def test_total_that_adds_reserve_is_recognized_even_when_the_winner_cell_is_a_dash(winner, value, added):
    assert source_check.adds_reserve(value, {"supplyHouseholdCount": winner, "reserveCount": "4"}) is added


def test_application_type_column_holding_only_type_numbers_is_the_housing_type():
    rows = [["자치구", "연번", "단지명", "신청 유형\n(㎡)", "모집세대수", "주거 전용"],
            ["", "", "합 계", "", "3,821", ""],
            ["강동구", "1", "천호동아코아", "29", "7", "29.25"],
            [None, "2", "천호삼성", "32", "4", "32.10"]]

    assert tables._table_row_field_values(rows, 2)["housingType"] == "29"
    assert tables._table_row_field_values(rows, 3)["housingType"] == "32"


def test_application_type_column_naming_applicants_is_not_the_housing_type():
    rows = [["단지명", "신청 유형", "보증금"], ["천호동아코아", "일반", "1,000"], ["천호삼성", "29", "1,000"]]

    assert "housingType" not in tables._table_field_columns(rows)


# SH 영구임대 예비입주자 모집 공고: 전용 면적 열에 형 번호만 있고, 금액은 신청자 묶음마다 나뉜다.
_PERMANENT_RENTAL = [
    ["구별", "단지명", "단지\n규모\n(호)", "전용\n면적\n(㎡)", "예비입주자 모집호수", "임대가격(원)", None, None, None],
    [None, None, None, None, None, "생계·의료급여 수급자 등", None, "일반 등", None],
    [None, None, None, None, None, "임대보증금", "월임대료", "임대보증금", "월임대료"],
    ["강남", "대치1", "1,623", "25", "155", "1,700,000", "41,900", "5,120,000", "70,700"],
]


def test_table_with_only_type_numbers_in_its_area_column_reads_them_as_the_housing_type_beside_the_complex_size():
    values = tables._table_row_field_values(_PERMANENT_RENTAL, 3)

    assert (values["complexName"], values["housingType"], values["exclusiveArea"]) == ("대치1", "25", "25")


def test_reference_table_of_past_cutoff_scores_has_no_housing_type():
    rows = [["단지명", "전용면적\n(㎡)", "모집호수", "당락점수"], ["성산", "25", "50", "86"], [None, "32", "100", "86"]]

    assert "housingType" not in tables._table_field_columns(rows)


@pytest.mark.parametrize("condition, deposit", [
    ("생계·의료급여 수급자 등", "1,700,000"), ("일반 등", "5,120,000"), ("고령, 일반 등", "5,120,000"), (None, None)])
def test_amounts_split_by_applicant_group_are_found_by_the_application_condition(condition, deposit):
    groups = {"row": tables._row_target_group_values(_PERMANENT_RENTAL, 3)}

    cells = source_check.target_cells("무장애 고령자", "row", {"row": {}}, groups, condition)

    assert cells.get("rentalDeposit") == deposit


# 매입임대 공고: 주택형 대신 집마다 호수를 한 줄씩 적고, 금액은 소득 구간 머리글 아래에 나뉜다.
_HOMES = [
    ["주소", "호수", "전용면적\n(㎡)", "월평균소득 50%이하 및 자산기준 충족", None, "월평균소득 50%초과 ~100%이하", None],
    [None, None, None, "임대보증금\n(원)", "월임대료\n(원)", "임대보증금\n(원)", "월임대료\n(원)"],
    ["경인로70 도전숙", "604", "49.97", "28,660,000", "295,400", "47,780,000", "492,300"],
    [None, "609\n(청년)", "37.2", "22,570,000", "232,600", "37,620,000", "388,000"],
]


def test_table_listing_homes_reads_the_home_number_as_the_housing_type_and_its_building_as_the_complex():
    values = tables._table_row_field_values(_HOMES, 3)

    assert (values["complexName"], values["housingType"], values["target"]) == ("경인로70 도전숙", "609", "청년")


def test_household_count_column_named_like_home_numbers_is_not_a_housing_type():
    rows = [["단지", "호수", "전용면적(㎡)"], ["가람", "604", "49.97"], ["나래", "1,250", "37.20"]]

    assert "housingType" not in tables._table_field_columns(rows)


def test_continued_table_without_headers_keeps_the_income_groups_of_its_amount_columns():
    first = tables.SupplyTable.of(1, 1, _HOMES, {}, False)
    following = [["경인로70 도전숙", "612", "49.97", "28,660,000", "295,400", "47,780,000", "492,300"]]

    continued = tables.SupplyTable.of(2, 1, following, first.columns, False, first.applicant_groups)

    assert continued.rows[0].target_values["월평균소득 50%초과 ~100%이하"]["rentalDeposit"] == "47,780,000"


def test_header_cell_holding_both_the_income_group_and_its_amount_names_splits_into_deposit_and_rent():
    rows = [["주소", "호", "전용면적(㎡)", "소득 50% 이하 임대보증금 월임대료 (단위:원)", None, "소득 50% 초과 임대보증금 월임대료 (단위:원)", None],
            ["인수봉로72길", "202", "42.24", "20,120,000", "262,100", "33,540,000", "437,000"]]

    assert tables._row_target_group_values(rows, 1)["소득 50% 초과"] == {
        "rentalDeposit": "33,540,000", "monthlyRent": "437,000", "rentalDepositUnit": "원", "monthlyRentUnit": "원"}


def test_income_band_condition_written_shorter_than_the_header_finds_its_amounts():
    groups = {"row": tables._row_target_group_values(_HOMES, 2)}

    cells = source_check.target_cells("전체", "row", {"row": {}}, groups, "소득 50% 초과 ~ 소득 100% 이하")

    assert cells["monthlyRent"] == "492,300"


# SH 신정도시마을: 대상 열 없이 공급호수 아래 열을 대상으로 나눈다. '(예비) 신혼부부'는 예비자가 아니다.
_COUNTS_BY_TARGET = [
    ["단지", "주택형", "금회 공급호수", None, "주거 전용"],
    [None, None, "일반공급", "(예비) 신혼부부 우선공급", None],
    ["신정도시마을", "39 (일반형)", "6", "2", "39.37"],
]


def test_supply_count_split_into_applicant_columns_gives_each_applicant_its_count():
    table = tables.SupplyTable.of(3, 1, _COUNTS_BY_TARGET, {}, False)

    assert "reserveCount" not in table.columns
    assert table.rows[2].target_values == {
        "일반공급": {"supplyHouseholdCount": "6"}, "(예비) 신혼부부 우선공급": {"supplyHouseholdCount": "2"}}


def test_priority_and_general_columns_that_add_up_to_the_count_are_not_applicants():
    rows = [["단지명", "주택형", "공급호수", None, None], [None, None, "계", "일반", "우선"], ["서한포레스트", "49", "10", "7", "3"]]

    assert tables.SupplyTable.of(13, 1, rows, {}, False).rows[2].target_values == {}


def test_supply_count_split_into_kinds_of_count_is_not_split_by_applicant():
    # SH 국민임대: 모집세대수를 합계·공가 입주자·예비 입주자로 나눈다. 예비자 수가 어떤 대상의 모집수로 확인되면 안 된다.
    rows = [["단지명", "신청 유형\n(㎡)", "모집세대수", None, None, "주거 전용"],
            [None, None, "합계 (A+B)", "공가 입주자 (A)", "금회 공급할 예비 입주자 (B)", None],
            ["천호동아코아", "29", "7", "5", "2", "29.25"]]

    row = tables.SupplyTable.of(10, 1, rows, {}, False).rows[2]

    assert row.target_values == {}
    assert (row.values["supplyHouseholdCount"], row.values["reserveCount"]) == ("5", "2")

    # LH 10년 임대(충북혁신): 공급세대수를 건설 호수·기존 예비자·예비자 모집 호수로 나눈다.
    rows = [["단지명", "주택형", "공급세대수", None, None], [None, None, "건설 호수", "기존 예비자", "예비자 모집 호수 (100)"],
            ["충북혁신", "059.9800A", "532", "0", "45"]]

    row = tables.SupplyTable.of(3, 1, rows, {}, False).rows[2]

    assert (row.target_values, row.values["reserveCount"]) == ({}, "45")


def test_income_band_in_the_condition_does_not_override_the_amounts_under_the_applicant_name():
    groups = {"row": {"신혼부부": {"rentalDeposit": "1,000,000"}, "청년(소득 70% 이하)": {"rentalDeposit": "3,000,000"}}}

    assert source_check.target_cells("신혼부부", "row", {}, groups, "소득 70% 이하")["rentalDeposit"] == "1,000,000"
    # 자기 이름의 묶음이 없어도 다른 신청자 이름이 붙은 묶음의 금액은 이 대상의 금액이 아니다.
    assert source_check.target_cells("고령자", "row", {}, groups, "소득 70% 이하") == {}


def test_building_name_column_comes_before_the_address_and_household_counts_are_not_homes():
    named = [["주소", "공급대상(호점)", "호", "전용면적(㎡)"], ["충신동 1-136", "4호점", "101", "10.54"], ["충신동 1-137", "5호점", "201", "11.2"]]
    counted = [["단지명", "주소", "호수", "전용면적(㎡)"], ["가람", "수유동 1", "120", "26.24"]]

    assert tables._table_row_field_values(named, 1)["complexName"] == "4호점"
    assert "unitNumber" not in tables._table_field_columns(counted)


def test_support_limit_of_a_jeonse_loan_is_not_the_deposit():
    rows = [["단지명", "주택형", "전세금 지원한도액"], ["가람", "26A", "130,000,000"]]

    assert "rentalDeposit" not in tables._table_field_columns(rows)


def test_supply_count_written_with_its_unit_is_the_recruited_count():
    # 종로구 충신동 두레주택: 금회 공급 칸에 '3호'라고 적고 건물(호점)마다 병합한다.
    rows = [["공급대상(호점)", "위치", "금회 공급", "호", "전용면적(㎡)"], ["4호점", "충신동 1-136", "3호", "101", "10.54"],
            [None, None, None, "102", "10.72"]]

    values = tables._table_row_field_values(rows, 1)

    assert (values["complexName"], values["housingType"]) == ("4호점", "101")
    assert source_check.source_cell_matches(3, values, "supplyHouseholdCount")


def applicant_type_table(header, *names):
    """SH 장기전세·국민임대: 대상 열 이름이 '유형'·'공급 구분'이고 주택형 칸은 두 대상이 함께 쓴다."""
    return [["단지명", "전용 면적 (㎡)", header, "모집 호수 (예비)", "세대 당 계약면적(㎡)"], [None, None, None, None, "주거 전용"],
            *[["천왕이펜하우스" if not at else None, "84" if not at else None, name, str(30 - at), "84.96"] for at, name in enumerate(names)]]


@pytest.mark.parametrize("header", ["유형", "공급 구분"])
def test_applicant_column_under_a_vague_header_is_read_on_every_row(header):
    table = tables.SupplyTable.of(16, 1, applicant_type_table(header, "일반", "주거약자", "일반"), None, False)

    assert [row.values.get("target") for row in table.rows[2:]] == ["일반", "주거약자", "일반"]


@pytest.mark.parametrize("header, names", [
    ("유형", ["원룸형", "투룸형"]), ("유형", ["일반", "투룸형"]), ("공급 구분", ["우선공급", "일반공급"]), ("유형", ["", ""])])
def test_vague_header_over_other_values_is_not_the_applicant_column(header, names):
    table = tables.SupplyTable.of(16, 1, applicant_type_table(header, *names), None, False)

    assert "target" not in table.columns
    assert all("target" not in row.values for row in table.rows)


def test_built_or_purchased_count_is_the_number_of_homes_built():
    # LH 32번: 건설임대와 매입임대를 한 공고에 모아 머리글이 건설/매입 호수다.
    table = tables.SupplyTable.of(2, 1, [["단지명", "주 택 형", "건설/매입 호수", "공가 호수", "모집할 예비자 수"], ["삼척도계", "46", "153", "15", "50"]], None, False)

    assert table.rows[1].values["constructedHouseholdCount"] == "153"


_RENT = [["공급형", "임대보증금", "월임대료", "전환가능 보증금 한도액"], ["31A", "12,438,000", "144,360", "5,000,000"]]
_RENT_LIMIT = [["공급형", "임대보증금", "월임대료", "전환가능 보증금 한도액"], ["31A", "3,204,000", "63,750", "-"]]
_LIMIT_TITLE = "[주거급여 수급자가 아닌 경우] 상한 임대조건"
_RUNNING_HEAD = "통합공공임대 입주자 모집공고"
_LIMIT_NOTE = "• 공급형별 영구임대주택 생계·의료급여 수급자 등의 표준임대보증금에 따른 상한 임대조건은 다음과 같습니다."


def _notice(*sheets):
    """쪽마다 글 줄과 표를 위에서 아래로 놓은 공고문."""
    document = pymupdf.open()
    for sheet in sheets:
        page, top = document.new_page(width=700, height=800), 40
        for part in sheet:
            if isinstance(part, str):
                page.insert_text((30, top + 10), part, fontname="korea", fontsize=8)
                top += 20
                continue
            if isinstance(part, tuple):  # (x, 글)은 그 자리에서 시작하는 줄, (x, y, 글)은 머리말·꼬리말처럼 따로 놓은 줄
                x, *y, line = part
                page.insert_text((x, *y) if y else (x, top + 10), line, fontname="korea", fontsize=8)
                top += 0 if y else 20
                continue
            width = 640 / len(part[0])
            for row in part:
                for column, value in enumerate(row):
                    rect = pymupdf.Rect(30 + column * width, top, 30 + (column + 1) * width, top + 30)
                    page.draw_rect(rect)
                    page.insert_text((rect.x0 + 3, rect.y0 + 18), value, fontname="korea", fontsize=8)
                top += 30
            top += 20
    return pages.prompt_pages(document, list(range(1, len(sheets) + 1)), time.monotonic() + 60)


def _deposits(selected):
    return [row.values["rentalDeposit"] for table in selected.supply_tables for row in table.rows[1:]]


@pytest.mark.parametrize("sheets", [
    [("■ 임대조건", _RENT, _LIMIT_TITLE, _LIMIT_NOTE, _RENT_LIMIT)],
    [("■ 임대조건", _RENT, _LIMIT_TITLE, _LIMIT_NOTE), (_RENT_LIMIT,)],  # 대구연호: 제목은 앞 쪽 끝, 표는 다음 쪽
    [("■ 임대조건", _RENT, _LIMIT_TITLE, _RENT_LIMIT), (_RENT_LIMIT,)],  # 다음 쪽으로 이어진 상한표
    [("■ 임대조건", _RENT, _LIMIT_TITLE, _RENT_LIMIT, _RENT_LIMIT)],
    [("■ 임대조건", _RENT, f"{_LIMIT_TITLE}        (단위 : 원)", _RENT_LIMIT)],
    [("■ 임대조건", _RENT, (12, _LIMIT_TITLE), _RENT_LIMIT)],
    [("■ 임대조건", _RENT, f"■ {_LIMIT_TITLE}", _RENT_LIMIT)],
    [("■ 임대조건", _RENT, _LIMIT_TITLE, _RENT_LIMIT, (300, 780, "28 | 한국토지주택공사")), (_RENT_LIMIT, (300, 780, "29 | 한국토지주택공사"))],
    [((30, 20, _RUNNING_HEAD), "■ 임대조건", _RENT, _LIMIT_TITLE, _RENT_LIMIT), ((30, 20, _RUNNING_HEAD), _RENT_LIMIT)],
], ids=["same-page", "title-on-earlier-page", "continued", "two-tables", "unit-beside-title", "title-left-of-table", "bulleted-title",
        "continued-over-footer", "continued-under-running-head"])
def test_rent_limits_for_housing_benefit_recipients_are_not_sent_as_a_supply_table(sheets):
    # 전주 통합공공임대 28쪽: 수급자의 상한 금액을 모델이 '일자리 연계형'의 또 다른 공급대상 금액으로 옮겼다(12번 중 5번).
    # 열이 기본 임대조건표와 같아 표 위 제목으로만 가릴 수 있다.
    selected = _notice(*sheets)

    assert _deposits(selected) == ["12,438,000"]
    assert "3,204,000" in selected.notice_text and "3,204,000" not in selected.supply_text
    # 뺀 표의 줄을 임대조건 줄로 세면 '공급대상이 임대조건표보다 적다'는 경고가 거짓으로 난다.
    assert selected.rental_rows == 1


_OTHER_TITLES = ["○ 기본 임대조건", "가. 기본 임대조건", "2) 기본 임대조건", "(1) 기본 임대조건", "▷ 기본 임대조건", "<나래단지>"]


@pytest.mark.parametrize("sheets", [
    [(_LIMIT_TITLE, _RENT_LIMIT), ("■ 나래단지 임대조건", _RENT)],
    [(_LIMIT_TITLE, _RENT_LIMIT, "• 자세한 내용은 문의하여 주시기 바랍니다."), (_RENT,)],
    [(_LIMIT_TITLE, _LIMIT_NOTE, "■ 기본 임대조건", _RENT)],
    [(f"※ {_LIMIT_TITLE} 참고", _RENT)],
    [(f"※ {_LIMIT_TITLE}(28쪽) 참조", _RENT)],
    [("주거급여 수급자인 경우 임대료가 달라질 수 있습니다.", _RENT)],
    *([(_LIMIT_TITLE, "해당 없음", title, _RENT)] for title in _OTHER_TITLES),
], ids=["own-title", "text-after-limits", "newer-title", "see", "see-page", "sentence", *_OTHER_TITLES])
def test_a_rent_table_that_is_not_under_the_rent_limit_title_stays_a_supply_table(sheets):
    assert _deposits(_notice(*sheets)) == ["12,438,000"]


def test_a_title_at_the_same_place_on_every_page_is_not_a_running_head():
    sheet = ("■ 임대조건", _RENT, _LIMIT_TITLE, _RENT_LIMIT)

    assert _deposits(_notice(sheet, sheet)) == ["12,438,000", "12,438,000"]
