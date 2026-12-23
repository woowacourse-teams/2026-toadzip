"""표에는 있는데 답에 없는 모집 줄·신청자 열을 관리자에게 알리는지 본다."""

import copy
import dataclasses

import pytest

from ai_worker import checks, tables
from conftest import model_supply
from test_supply_assembly import split_pages, table_pages, two_tables

HEADER = ["단지명", "주택형", "공급대상", "모집호수", "임대보증금(원)", "월임대료(원)"]
ROWS = [["가람", "59", "일반", "7", "1,000,000", "10,000"], [None, None, "주거약자", "2", "1,100,000", "11,000"],
        ["나래", "59", "일반", "9", "2,000,000", "20,000"]]
HOMES = [("가람", "일반", 7, 1000000, 10000), ("가람", "주거약자", 2, 1100000, 11000), ("나래", "일반", 9, 2000000, 20000)]


def answer(*positions):
    """HOMES 가운데 positions만 옮긴 답. 원문 행은 P2:T1:R(position + 2)다."""
    data = {"housingTypes": [], "targets": [{"key": "일반", "label": "일반"}, {"key": "주거약자", "label": "주거약자"}], "quotas": [], "leaseTerms": []}
    for at in positions:
        complex_name, target, count, deposit, rent = HOMES[at]
        row = [f"P2:T1:R{at + 2}"]
        home = next((item for item in data["housingTypes"] if item["key"] == complex_name), None)
        if home is None:
            home = {"key": complex_name, "complexName": complex_name, "name": "59", "rowIds": [], "targets": []}
            data["housingTypes"].append(home)
        home["rowIds"] += row
        home["targets"].append(target)
        data["quotas"].append({"kind": "WINNER", "count": count, "members": [[complex_name, target]], "rowIds": row})
        data["leaseTerms"].append({"members": [[complex_name, target]], "rentalDeposit": deposit, "monthlyRent": rent, "rowIds": row})
    return {"data": data}


def unread(selected, reply):
    warnings = [warning for warning in model_supply(selected, reply).warnings if "모집 줄이" in warning]
    assert all(checks.holds_publication(warning) for warning in warnings)
    return [warning.split(": ", 1)[1] for warning in warnings]


@pytest.mark.parametrize("positions, missing", [
    ((0, 1, 2), []),
    # 다른 단지에 같은 59가 있어 주택형 이름만으로는 빠진 줄을 모른다.
    ((0, 1), ["나래 59 일반"]),
    ((2,), ["가람 59 일반 / 가람 59 주거약자"]),
    # 주택형은 있고 공급대상 하나만 빠졌다.
    ((0, 2), ["가람 59 주거약자"]),
])
def test_recruiting_row_the_answer_left_out_is_told(positions, missing):
    assert unread(table_pages([HEADER, *ROWS], page=2), answer(*positions)) == missing


def test_target_left_out_is_told_even_when_its_row_gives_the_amount_the_others_share():
    # SH 180번: 보증금은 일반 줄에만 적혀 주거약자가 함께 쓴다. 주거약자만 옮긴 답도 일반 줄을 가리킨다.
    selected = table_pages([HEADER, ROWS[0], [None, None, "주거약자", "2", None, None], ROWS[2]], page=2)
    reply = answer(1, 2)
    reply["data"]["leaseTerms"][0].update(rentalDeposit=1000000, monthlyRent=10000, rowIds=["P2:T1:R2"])

    assert unread(selected, reply) == ["가람 59 일반"]


def test_totals_and_headers_and_rows_without_a_count_are_not_recruiting_rows():
    selected = table_pages([HEADER, ["합계", "", "", "18", "", ""], [None, None, "일반", "16", None, None], *ROWS,
                            ["다온", "59", "일반", "-", "", ""]], page=2)
    reply = copy.deepcopy(answer(0, 1, 2))
    for name in ("housingTypes", "quotas", "leaseTerms"):
        for item in reply["data"][name]:
            item["rowIds"] = [f"P2:T1:R{int(row.rsplit('R', 1)[1]) + 2}" for row in item["rowIds"]]

    assert unread(selected, reply) == []


def test_table_no_unit_points_at_counts_only_when_it_gives_both_counts_and_deposits():
    # 지난 모집의 당락점수 표에도 모집호수가 있다. 쪽 하나를 통째로 빠뜨리면 그 쪽의 모집 표를 아무도 가리키지 않는다.
    past = [["단지명", "주택형", "모집호수", "당락점수"], ["다온", "36", "50", "86"]]
    page = [HEADER, ["다온", "36", "일반", "5", "3,000,000", "30,000"]]

    assert unread(two_tables([HEADER, *ROWS], past), answer(0, 1, 2)) == []
    assert unread(two_tables([HEADER, *ROWS], page), answer(0, 1, 2)) == ["다온 36 일반"]


def four_tables(*cells):
    """모집수 표와 임대조건표를 단지마다 따로 적은 입력. 표마다 한 쪽이고 첫 표가 2쪽이다."""
    first = two_tables(*cells[:2])
    rest = [tables.SupplyTable.of(page, 1, rows, None, False) for page, rows in enumerate(cells[2:], 4)]
    rows = [row for table in rest for row in table.rows]
    return dataclasses.replace(
        first, supply_pages=[2, 3, 4, 5], supply_tables=[*first.supply_tables, *rest], supply_row_ids=first.supply_row_ids | {row.id for row in rows},
        supply_row_text=first.supply_row_text | {row.id: row.text for row in rows},
        supply_row_values=first.supply_row_values | {row.id: row.values for row in rows})


@pytest.mark.parametrize("left_out, missing", [((), []), (("나래",), ["나래 59 일반", "나래 59 일반"])])
def test_complex_left_out_with_both_of_its_tables_is_told(left_out, missing):
    # LH 7번: 단지마다 모집수 표와 임대조건표가 따로라, 한 단지를 통째로 빠뜨리면 그 단지의 두 표를 아무도 가리키지 않는다.
    amounts = [HEADER[:3] + HEADER[4:], ["가람", "59", "일반", "1,000,000", "10,000"]]
    selected = four_tables([HEADER[:4], ROWS[0][:4]], amounts, [HEADER[:4], ROWS[2][:4]], [amounts[0], ["나래", "59", "일반", "2,000,000", "20,000"]])
    reply = answer(0, 2)
    for name in ("housingTypes", "quotas", "leaseTerms"):
        for item, page in zip(reply["data"][name], (2, 4)):
            item["rowIds"] = [f"P{page + (name == 'leaseTerms')}:T1:R2"]
        reply["data"][name] = [item for item, home in zip(reply["data"][name], ("가람", "나래")) if home not in left_out]

    assert unread(selected, reply) == missing


@pytest.mark.parametrize("name, missing", [("나래", []), ("나래(국민)", []), ("다온", ["다온 59 일반"])])
def test_row_of_a_separate_amount_table_is_read_when_it_may_be_the_same_home(name, missing):
    # 임대조건표는 단지 이름을 조금 다르게 적기도 한다. 이 공고의 다른 단지 줄은 그 단지의 답이 없으면 빠진 줄이다.
    counts = [HEADER[:4], *[row[:4] for row in ROWS], ["다온", "36", "일반", "4"]]
    amounts = [["단지명", "주택형", "공급대상", "임대보증금(원)", "월임대료(원)"], ["가람", "59", "일반", "1,000,000", "10,000"],
               [None, None, "주거약자", "1,100,000", "11,000"], [name, "59", "일반", "2,000,000", "20,000"]]
    reply = answer(0, 1, 2)
    for at, lease in enumerate(reply["data"]["leaseTerms"]):
        lease["rowIds"] = [f"P3:T1:R{at + 2}"]
    reply["data"]["housingTypes"].append({"key": "다온", "complexName": "다온", "name": "36", "rowIds": ["P2:T1:R5"], "targets": ["일반"]})
    reply["data"]["quotas"].append({"kind": "WINNER", "count": 4, "members": [["다온", "일반"]], "rowIds": ["P2:T1:R5"]})

    assert unread(two_tables(counts, amounts), reply) == missing


INCOME_COLUMNS = [["단지명", "주택형", "모집호수", "생계·의료급여 수급자 등", None, "일반 등", None],
                  [None, None, None, "임대보증금(원)", "월임대료(원)", "임대보증금(원)", "월임대료(원)"],
                  ["가람", "25", "30", "1,000,000", "10,000", "2,000,000", "20,000"]]


@pytest.mark.parametrize("labels, missing", [
    (("생계·의료급여 수급자 등", "일반 등"), []),
    (("일반 등",), ["가람 25 생계·의료급여 수급자 등"]),
    # 열 이름을 하나도 쓰지 않은 답은 대상을 다르게 부른 것이라 어느 열이 빠졌는지 정하지 않는다.
    (("전체",), []),
])
def test_amount_column_no_target_uses_is_told(labels, missing):
    reply = {"data": {"housingTypes": [{"key": "h1", "complexName": "가람", "name": "25", "rowIds": ["P2:T1:R3"], "targets": list(labels)}],
                      "targets": [{"key": label, "label": label} for label in labels],
                      "quotas": [{"kind": "WINNER", "count": 30, "members": [["h1", label] for label in labels], "rowIds": ["P2:T1:R3"]}]}}

    assert unread(split_pages(INCOME_COLUMNS), reply) == missing


def test_pair_of_a_count_column_and_an_amount_column_no_target_uses_is_told():
    # SH 영구임대: 모집호수는 일반·무장애 고령자 열로, 금액은 수급자·일반 등 열로 나뉘어 대상이 넷이다.
    selected = split_pages([["단지명", "주택형", "모집호수", None, "생계·의료급여 수급자 등", None, "일반 등", None],
                            [None, None, "일반", "무장애 고령자", "임대보증금(원)", "월임대료(원)", "임대보증금(원)", "월임대료(원)"],
                            ["가람", "25", "150", "5", "1,000,000", "10,000", "2,000,000", "20,000"]])
    pairs = [(label, condition) for label in ("일반", "무장애 고령자") for condition in ("생계·의료급여 수급자 등", "일반 등")]

    def reply(kept):
        targets = [{"key": f"t{at}", "label": label, "applicationCondition": condition} for at, (label, condition) in enumerate(kept)]
        return {"data": {"housingTypes": [{"key": "h1", "complexName": "가람", "name": "25", "rowIds": ["P2:T1:R3"], "targets": [item["key"] for item in targets]}],
                         "targets": targets, "quotas": []}}

    assert unread(selected, reply(pairs)) == []
    assert unread(selected, reply(pairs[1:])) == ["가람 25 일반(생계·의료급여 수급자 등)"]


def test_many_missing_rows_of_a_page_are_told_in_one_warning():
    rows = [[f"단지{at}", "59", "일반", "3", "1,000,000", "10,000"] for at in range(12)]
    [warning] = [warning for warning in model_supply(table_pages([HEADER, *ROWS, *rows], page=2), answer(0, 1, 2)).warnings]

    assert warning.startswith("원본 2쪽 표의 모집 줄이 추출 결과에 없을 수 있음: 단지0 59 일반 / ") and warning.endswith("단지9 59 일반 외 2줄")


INCOME_ROWS = [["주택형", "공급대상", "모집호수", "임대보증금(원)", "월임대료(원)"], ["16A", "대학생, 청년(소득無)", "10", "1,000,000", "10,000"],
               [None, "청년(소득有)", "5", "2,000,000", "20,000"]]


@pytest.mark.parametrize("kept, missing", [
    # (대상, 신청 조건, 모집수, 보증금, 원문 행)
    ([("대학생", None, 10, 1000000, 2), ("청년", "소득無", 10, 1000000, 2), ("청년", "소득有", 5, 2000000, 3)], []),
    # 소득 유무로 나눈 청년 두 줄을 하나로 합치면 한 줄의 값이 남지 않는다(LH 49번).
    ([("대학생", None, 10, 1000000, 2), ("청년", None, 5, 2000000, 3)], ["16A 청년(소득 없음)"]),
    ([("대학생", None, 10, 1000000, 2), ("청년", None, 10, 1000000, 2)], ["16A 청년(소득有)"]),
    # 두 신청자를 적은 줄에서 하나만 옮겼다.
    ([("청년", "소득無", 10, 1000000, 2), ("청년", "소득有", 5, 2000000, 3)], ["16A 대학생"]),
    # 이름은 비었어도 그 줄의 값이 있으면 이름이 미확인으로 표시되므로 빠진 줄이 아니다(LH 7번).
    ([("대학생", None, 10, 1000000, 2), ("청년", "소득無", 10, 1000000, 2), (None, None, 5, 2000000, 3)], []),
])
def test_applicant_whose_value_is_in_no_target_is_told(kept, missing):
    targets = [{"key": f"t{at}", "label": label, "applicationCondition": condition} for at, (label, condition, *_) in enumerate(kept)]
    reply = {"data": {"housingTypes": [{"key": "h1", "name": "16A", "rowIds": ["P2:T1:R2", "P2:T1:R3"], "targets": [target["key"] for target in targets]}],
                      "targets": targets,
                      "quotas": [{"kind": "WINNER", "count": count, "members": [["h1", f"t{at}"]], "rowIds": [f"P2:T1:R{row}"]}
                                 for at, (_, _, count, _, row) in enumerate(kept)],
                      "leaseTerms": [{"members": [["h1", f"t{at}"]], "rentalDeposit": deposit, "monthlyRent": deposit // 100, "rowIds": [f"P2:T1:R{row}"]}
                                     for at, (_, _, _, deposit, row) in enumerate(kept)]}}

    assert unread(table_pages(INCOME_ROWS, page=2), reply) == missing


def test_missing_target_is_told_even_when_a_nameless_target_points_at_its_rows():
    # LH 7번: 이름을 비운 대상이 있어도 금액만 있는 주거급여수급자 줄이 그 대상의 줄로 읽히지 않는다.
    counts = [["단지명", "주택형", "공급대상", "모집호수"], ["가람", "36", "청년, 주거급여수급자", "7"]]
    amounts = [["단지명", "주택형", "공급대상", None, "임대보증금(원)", "월임대료(원)"], ["가람", "36", "청 년", "소득(×)", "1,000,000", "10,000"],
               [None, None, None, "소득(○)", "2,000,000", "20,000"], [None, None, "주거급여 수급자", None, "3,000,000", "30,000"]]
    reply = {"data": {"housingTypes": [{"key": "h1", "complexName": "가람", "name": "36", "rowIds": ["P2:T1:R2"], "targets": ["t1", "t2"]}],
                      "targets": [{"key": "t1", "label": "청 년"}, {"key": "t2", "label": None}],
                      "quotas": [{"kind": "WINNER", "count": 7, "members": [["h1", "t1"], ["h1", "t2"]], "rowIds": ["P2:T1:R2"]}],
                      "leaseTerms": [{"members": [["h1", key]], "rentalDeposit": deposit, "monthlyRent": deposit // 100, "rowIds": [f"P3:T1:R{row}"]}
                                     for key, deposit, row in (("t1", 1000000, 2), ("t2", 2000000, 3))]}}

    assert "가람 36 주거급여 수급자" in unread(two_tables(counts, amounts), reply)


@pytest.mark.parametrize("kept, missing", [
    (("청년 창업인", "신혼부부·한부모"), []),
    # 신혼부부의 보증금이 같아도 창업인의 줄을 읽은 것은 아니다.
    (("신혼부부·한부모",), ["가람 39 청년 창업인"]),
])
def test_applicant_no_group_knows_is_told_even_when_another_target_has_the_same_amount(kept, missing):
    # LH 7번 H-1BL: 창업인은 신청자 분류에 없다.
    rows = [["단지명", "주택형", "공급대상", "임대보증금(원)", "월임대료(원)"], ["가람", "39", "청년 창업인", "41,848,000", "226,670"],
            [None, None, "신혼부부·한부모", "41,848,000", "226,670"]]
    lines = {"청년 창업인": "P2:T1:R2", "신혼부부·한부모": "P2:T1:R3"}
    reply = {"data": {"housingTypes": [{"key": "h1", "complexName": "가람", "name": "39", "rowIds": ["P2:T1:R2"], "targets": list(kept)}],
                      "targets": [{"key": label, "label": label} for label in kept], "quotas": [],
                      "leaseTerms": [{"members": [["h1", label]], "rentalDeposit": 41848000, "monthlyRent": 226670, "rowIds": [lines[label]]} for label in kept]}}

    assert unread(table_pages(rows, page=2), reply) == missing


@pytest.mark.parametrize("left_out, missing", [(None, []), ("경암부향", ["경암부향 39"]), ("산북부향1차", ["산북부향1차 39"])])
def test_complex_left_out_of_an_amount_table_is_told_even_when_another_complex_has_the_same_type(left_out, missing):
    # LH 30번: 집마다 모집수를 적은 표가 없어 단지가 빠진 것을 임대조건표만 말해 준다. 보증금이 같아도 남은 단지의 줄이 아니다.
    rows = [["단지명", "주택형", "임대보증금(원)", "월임대료(원)"], ["경암부향", "39", "9,330,000", "82,630"], ["산북부향1차", "39", "9,330,000", "85,310"]]
    names = [name for name in ("경암부향", "산북부향1차") if name != left_out]
    lines = {"경암부향": ("P2:T1:R2", 9330000, 82630), "산북부향1차": ("P2:T1:R3", 9330000, 85310)}
    reply = {"data": {"housingTypes": [{"key": name, "complexName": name, "name": "39", "rowIds": [lines[name][0]], "targets": ["t"]} for name in names],
                      "targets": [{"key": "t", "label": "일반"}], "quotas": [],
                      "leaseTerms": [{"members": [[name, "t"]], "rentalDeposit": lines[name][1], "monthlyRent": lines[name][2], "rowIds": [lines[name][0]]}
                                     for name in names]}}

    assert unread(table_pages(rows, page=2), reply) == missing
