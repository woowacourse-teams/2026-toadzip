"""모델이 비워 둔 보증금·월임대료를 원문 표에서 채우는지, 어느 금액인지 하나로 정하지 못하면 비워 두는지 본다."""

import dataclasses

import pytest

from conftest import model_supply
from test_supply_assembly import table_pages, two_tables

SUPPLY = ["단지명", "주택형", "공급대상", "모집호수"]
RENT = ["단지명", "주택형", "공급대상", "임대보증금(원)", "월임대료(원)"]


def notice(supply, rent):
    """2쪽 공급표와 3쪽 임대조건표. 금액 열을 대상으로 나눈 표도 있어 대상별 칸까지 싣는다."""
    selected = two_tables(supply, rent)
    return dataclasses.replace(selected, supply_row_target_values={
        row.id: row.target_values for table in selected.supply_tables for row in table.rows if row.target_values})


def answer(*homes):
    """공급표만 옮기고 금액은 적지 않은 답. homes는 (단지, 주택형, 대상, 모집수, 원문 행)이다."""
    data = {"housingTypes": [], "targets": [], "quotas": [], "leaseTerms": []}
    for number, (complex_name, name, target, count, row) in enumerate(homes):
        home, label = f"h{number}", f"t{number}"
        data["housingTypes"].append({"key": home, "complexName": complex_name, "name": name, "rowIds": [row], "targets": [label]})
        data["targets"].append({"key": label, "label": target})
        data["quotas"].append({"kind": "WINNER", "count": count, "members": [[home, label]], "rowIds": [row]})
    return {"data": data}


def prices(result):
    """대상마다 (보증금, 월임대료, 확인할 칸으로 표시했는지)"""
    sheet = result.sheet
    names = {home["key"]: f"{home['complexName']} {home['name']}" for home in sheet["housingTypes"]}
    labels = {target["key"]: target["label"] for target in sheet["targets"]}
    flagged = {finding["path"].split(".")[0] for finding in sheet["unresolvedFields"]
               if finding["path"].endswith(("rentalDeposit", "monthlyRent"))}
    return {f"{names[member['housingType']]} {labels[member['target']]}": (term["rentalDeposit"], term["monthlyRent"], f"leaseTerms[{at}]" in flagged)
            for at, term in enumerate(sheet["leaseTerms"]) for member in term["members"]}


def entries(result):
    """채우지 못한 대상도 (None, None)으로 센다."""
    sheet = result.sheet
    names = {home["key"]: f"{home['complexName']} {home['name']}" for home in sheet["housingTypes"]}
    labels = {target["key"]: target["label"] for target in sheet["targets"]}
    found = {name: price[:2] for name, price in prices(result).items()}
    return {name: found.get(name, (None, None)) for cell in sheet["cells"]
            for name in [f"{names[cell['housingType']]} {labels[cell['target']]}"]}


def test_amount_written_in_another_table_is_filled_and_cited():
    # LH 49번·51번: 모집 줄은 옮기고 다음 쪽 임대조건표의 금액은 통째로 빠뜨린 답.
    selected = notice([SUPPLY, ["가람", "36A", "고령자", "7"], ["가람", "44A", "고령자", "5"]],
                           [RENT, ["가람", "36A", "고령자", "80,370,000", "348,270"], ["가람", "44A", "고령자", "105,960,000", "459,160"]])

    result = model_supply(selected, answer(("가람", "36A", "고령자", 7, "P2:T1:R2"), ("가람", "44A", "고령자", 5, "P2:T1:R3")))

    assert prices(result) == {"가람 36A 고령자": (80370000, 348270, False), "가람 44A 고령자": (105960000, 459160, False)}
    quotes = " ".join(cite["quote"] for cite in result.sheet["evidence"])
    assert "80,370,000" in quotes and "105,960,000" in quotes


def test_amount_in_thousands_and_a_deposit_without_a_rent_column():
    selected = notice([SUPPLY, ["가람", "59", "일반", "7"]],
                           [["단지명", "주택형", "전세금(천원)"], ["가람", "59", "253,500"]])

    assert prices(model_supply(selected, answer(("가람", "59", "일반", 7, "P2:T1:R2")))) == {"가람 59 일반": (253500000, None, False)}


@pytest.mark.parametrize("rows, filled, told", [
    ([["가람", "59", "청년", "1,000,000", "10,000"]], (1000000, 10000), False),
    # 같은 이름의 줄 둘이 다른 금액을 말한다.
    ([["가람", "59", "청년", "1,000,000", "10,000"], ["가람", "59", "청년", "2,000,000", "20,000"]], (None, None), True),
    # 같은 이름의 줄 둘 가운데 하나를 읽지 못한다.
    ([["가람", "59", "청년", "1,000,000", "10,000"], ["가람", "59", "청년", "2,000,000~3,000,000", "20,000"]], (None, None), True),
    # 다른 대상의 금액
    ([["가람", "59", "고령자", "1,000,000", "10,000"]], (None, None), True),
    # 다른 단지의 금액
    ([["나래", "59", "청년", "1,000,000", "10,000"]], (None, None), True),
    # 다른 주택형의 금액. 이 주택형의 금액은 원문에 없어 알릴 것이 없다.
    ([["가람", "49", "청년", "1,000,000", "10,000"]], (None, None), False),
    # 범위로 적은 금액
    ([["가람", "59", "청년", "1,000,000~2,000,000", "10,000~20,000"]], (None, None), True),
])
def test_amount_is_filled_only_when_the_rows_of_this_target_give_one(rows, filled, told):
    # 채우지 못한 금액이 원문에 있으면 관리자가 볼 수 있게 확인할 칸으로 남긴다.
    selected = notice([SUPPLY, ["가람", "59", "청년", "7"]], [RENT, *rows])

    result = model_supply(selected, answer(("가람", "59", "청년", 7, "P2:T1:R2")))

    assert entries(result) == {"가람 59 청년": filled}
    flagged = {finding["path"] for finding in result.sheet["unresolvedFields"]}
    assert flagged & {"cells[0].rentalDeposit", "cells[0].monthlyRent"} == (
        {"cells[0].rentalDeposit", "cells[0].monthlyRent"} if told else set())


@pytest.mark.parametrize("target, condition, filled", [
    ("대학생", None, (31994000, 138640)),
    ("청년", "소득 없음", (31994000, 138640)),
    ("청년", "소득(有)", (33876000, 146790)),
    # 소득 구분을 옮기지 않은 청년은 어느 줄의 금액인지 모른다.
    ("청년", None, (None, None)),
])
def test_income_beside_the_last_applicant_belongs_to_that_applicant_only(target, condition, filled):
    # LH 49번 임대조건표
    selected = notice([SUPPLY, ["가람", "16A", "대학생", "19"], [None, None, "청년", "19"]],
                      [RENT, ["가람", "16A", "대학생· 청년(소득無)", "31,994,000", "138,640"], [None, None, "청년(소득有)", "33,876,000", "146,790"]])
    reply = answer(("가람", "16A", target, 19, "P2:T1:R2" if target == "대학생" else "P2:T1:R3"))
    reply["data"]["housingTypes"][0]["rowIds"] = ["P2:T1:R2"]
    if condition:
        reply["data"]["targets"][0]["applicationCondition"] = condition

    assert set(entries(model_supply(selected, reply)).values()) == {filled}


def test_target_holding_several_applicants_is_not_filled_with_the_amount_of_one():
    # LH 7번: 공급표의 '대학생, 청년'을 대상 하나로 옮긴 답. 임대조건표는 대학생과 청년의 금액을 따로 적는다.
    supply = [SUPPLY, ["가람", "16", "대학생, 청년", "30"]]
    reply = answer(("가람", "16", "대학생, 청년", 30, "P2:T1:R2"))
    apart = [RENT, ["가람", "16", "대학생", "15,878,000", "86,000"]]
    together = [RENT, ["가람", "16", "대학생, 청년", "15,878,000", "86,000"]]
    pointing = answer(("가람", "16", "대학생, 청년", 30, "P2:T1:R2"))
    pointing["data"]["housingTypes"][0]["rowIds"].append("P3:T1:R2")

    assert entries(model_supply(notice(supply, together), reply)) == {"가람 16 대학생, 청년": (15878000, 86000)}
    assert entries(model_supply(notice(supply, apart), reply)) == {"가람 16 대학생, 청년": (None, None)}
    # 모델이 한 신청자만의 줄을 가리켰어도 같다.
    assert entries(model_supply(notice(supply, apart), pointing)) == {"가람 16 대학생, 청년": (None, None)}


@pytest.mark.parametrize("deposit, rent, filled", [
    # SH 266번: 단위 없이 원 단위 금액을 적은 표
    ("37,870,000", "147,200", (37870000, 147200)),
    # 4만 원인지 4천만 원인지 알 수 없다.
    ("40,000", "150,000", (None, None)),
])
def test_amount_without_a_unit_is_read_only_when_it_can_only_be_won(deposit, rent, filled):
    selected = notice([SUPPLY, ["가람", "59", "청년", "7"]],
                      [["단지명", "주택형", "공급대상", "임대보증금", "월임대료"], ["가람", "59", "청년", deposit, rent]])

    assert entries(model_supply(selected, answer(("가람", "59", "청년", 7, "P2:T1:R2")))) == {"가람 59 청년": filled}


def test_row_without_a_complex_name_does_not_fill_the_same_type_of_two_complexes():
    rent = [["주택형", "임대보증금(원)", "월임대료(원)"], ["59", "1,000,000", "10,000"]]
    homes = (("가람", "59", "일반", 7, "P2:T1:R2"), ("나래", "59", "일반", 9, "P2:T1:R3"))

    alone = entries(model_supply(notice([SUPPLY, ["가람", "59", "일반", "7"]], rent), answer(homes[0])))
    both = entries(model_supply(notice([SUPPLY, ["가람", "59", "일반", "7"], ["나래", "59", "일반", "9"]], rent), answer(*homes)))

    assert alone == {"가람 59 일반": (1000000, 10000)}
    assert both == {"가람 59 일반": (None, None), "나래 59 일반": (None, None)}


def test_blank_rent_is_filled_only_from_a_row_with_the_same_deposit():
    selected = table_pages([[*SUPPLY, "임대보증금(원)", "월임대료(원)"], ["가람", "59", "일반", "7", "1,000,000", "10,000"]], page=2)
    for deposit, rent in ((1000000, 10000), (9999000, None)):
        reply = answer(("가람", "59", "일반", 7, "P2:T1:R2"))
        reply["data"]["leaseTerms"] = [{"members": [["h0", "t0"]], "rentalDeposit": deposit, "rowIds": ["P2:T1:R2"]}]

        assert prices(model_supply(selected, reply))["가람 59 일반"] == (deposit, rent, rent is None)


def test_amount_split_by_applicant_columns_is_filled_from_the_targets_own_column():
    # LH 46번: 대상 열 없이 가군·나군 묶음 열로 금액을 나눈 표
    selected = notice([SUPPLY[:2] + ["모집호수"], ["가람", "26", "20"]],
                           [["단지명", "주택형", "가군(생계·의료급여수급자 등)", None, "나군(일반 등)", None],
                            [None, None, "임대보증금(원)", "월임대료(원)", "임대보증금(원)", "월임대료(원)"],
                            ["가람", "26", "2,801,000", "55,750", "6,488,000", "89,640"]])
    reply = {"data": {"housingTypes": [{"key": "h", "complexName": "가람", "name": "26", "rowIds": ["P2:T1:R2"], "targets": ["a", "b"]}],
                      "targets": [{"key": "a", "label": "가군"}, {"key": "b", "label": "나군"}],
                      "quotas": [{"kind": "WINNER", "count": 20, "members": [["h", "a"], ["h", "b"]], "rowIds": ["P2:T1:R2"]}], "leaseTerms": []}}

    assert prices(model_supply(selected, reply)) == {"가람 26 가군": (2801000, 55750, False), "가람 26 나군": (6488000, 89640, False)}


def test_home_whose_name_is_not_in_the_rows_it_points_at_is_not_filled_by_name():
    # 가리킨 행이 표에 없는 주택형은 이름을 확인하지 못해, 그 이름으로 금액 줄을 찾지 않는다.
    selected = notice([SUPPLY, ["가람", "59", "청년", "7"]], [RENT, ["가람", "59", "청년", "1,000,000", "10,000"]])

    assert entries(model_supply(selected, answer(("가람", "59", "청년", 7, "P9:T9:R9")))) == {"가람 59 청년": (None, None)}


def test_homes_recruited_together_are_filled_only_when_the_amount_is_everyones():
    # 모집 칸 하나를 함께 쓰는 59A·59B. 59B의 금액 줄이 없으면 59A의 금액을 함께 쓰는지 모른다.
    supply = [SUPPLY, ["가람", "59A", "청년", "7"], ["가람", "59B", "청년", None]]
    reply = answer(("가람", "59A", "청년", 7, "P2:T1:R2"), ("가람", "59B", "청년", 7, "P2:T1:R3"))
    reply["data"]["targets"] = [{"key": "t0", "label": "청년"}]
    reply["data"]["housingTypes"][1]["targets"] = ["t0"]
    reply["data"]["quotas"] = [{"kind": "WINNER", "count": 7, "members": [["h0", "t0"], ["h1", "t0"]], "rowIds": ["P2:T1:R2"]}]
    both = [RENT, ["가람", "59A", "청년", "1,000,000", "10,000"], ["가람", "59B", "청년", "1,000,000", "10,000"]]

    assert set(entries(model_supply(notice(supply, both), reply)).values()) == {(1000000, 10000)}
    assert set(entries(model_supply(notice(supply, both[:2]), reply)).values()) == {(None, None)}


LIMITS = [[*RENT, "전환가능 보증금 한도액(원)"], ["가람", "36A", "고령자", "80,370,000", "348,270", "(+) 41,000,000 (-) 67,000,000"]]


@pytest.mark.parametrize("lease, limit", [
    # 금액을 통째로 비운 대상, 한도만 비운 대상, 보증금이 원문과 달라 그 줄의 대상인지 모르는 대상
    (None, 41000000),
    ({"rentalDeposit": 80370000, "monthlyRent": 348270}, 41000000),
    ({"rentalDeposit": 80000000, "monthlyRent": 348270}, None),
])
def test_conversion_limit_is_filled_from_the_row_that_gives_the_amount(lease, limit):
    reply = answer(("가람", "36A", "고령자", 7, "P2:T1:R2"))
    reply["data"]["leaseTerms"] = [{"members": [["h0", "t0"]], "rowIds": ["P3:T1:R2"], **lease}] if lease else []

    [term] = model_supply(notice([SUPPLY, ["가람", "36A", "고령자", "7"]], LIMITS), reply).sheet["leaseTerms"]

    assert term["convertedDeposit"] == limit


def test_deposit_after_maximum_conversion_is_not_filled_as_the_limit():
    after = [[*RENT, "최대전환시 임대보증금(원)"], ["가람", "36A", "고령자", "80,370,000", "348,270", "121,370,000"]]

    [term] = model_supply(notice([SUPPLY, ["가람", "36A", "고령자", "7"]], after), answer(("가람", "36A", "고령자", 7, "P2:T1:R2"))).sheet["leaseTerms"]

    assert (term["rentalDeposit"], term["convertedDeposit"]) == (80370000, None)


@pytest.mark.parametrize("label, condition, target, filled", [
    # 표의 전세형 열은 읽지 않으므로 적힌 금액은 일반형의 것이다(LH 30번).
    ("일반", "전세형(월임대료 없음)", None, False),
    ("일반", "일반형", None, True),
    # 분류할 수 없는 대상은 신청자가 적힌 줄의 대상인지 모른다. 반대로 줄의 이름을 분류할 수 없어도 같다.
    ("전체", None, "대학생", False),
    ("청년", None, "청년 창업인", False),
    ("청년 창업인", None, "청년 창업인", True),
    # 줄에만 있는 구분은 이 대상의 구분이 아닐 수 있다.
    ("고령자", None, "고령자(주거약자)", False),
    ("고령자(주거약자용)", None, "고령자(주거약자)", True),
    ("고령자(주거약자용)", None, "고령자", False),
    ("신혼부부", None, "신혼부부(맞벌이)", False),
    ("신혼부부", "맞벌이", "신혼부부(맞벌이)", True),
])
def test_amount_of_a_row_is_filled_only_when_the_row_is_for_this_applicant(label, condition, target, filled):
    selected = notice([SUPPLY, ["가람", "36A", label, "7"]], [RENT, ["가람", "36A", target, "80,370,000", "348,270"]])
    reply = answer(("가람", "36A", label, 7, "P2:T1:R2"))
    reply["data"]["targets"][0]["applicationCondition"] = condition
    reply["data"]["housingTypes"][0]["rowIds"].append("P3:T1:R2")  # 모델이 임대조건표의 줄도 가리켰다.

    [deposit] = [price[0] for price in entries(model_supply(selected, reply)).values()]

    assert deposit == (80370000 if filled else None)
