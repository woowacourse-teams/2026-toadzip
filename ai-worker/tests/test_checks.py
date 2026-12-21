import json
from dataclasses import dataclass
from decimal import Decimal

import pytest

from ai_worker import checks
from ai_worker.extraction import PermanentError
from ai_worker.supply_sheet import Cite, Entry, Shared, SupplySheet, Unit


def row(housing_type="26A", common_area=13.5, supply_area=None, move_in=None, target="일반", count=None, area=None,
        complex_name="여수미평1", subtypes=()):
    """공급표 모집 단위 하나. subtypes는 (주택타입 이름, 전용면적)이다."""
    return Unit(complex_name, housing_type,
                {"expectedMoveInMonth": move_in, "exclusiveArea": area, "commonArea": common_area,
                 "supplyArea": supply_area, "totalSupplyHouseholdCount": count},
                entries=[Entry(target, {})],
                house_types=[{"name": name, "exclusiveArea": value} for name, value in subtypes])


@dataclass
class Case:
    tree: dict
    sheet: SupplySheet


def response(rows=None, evidence=(), cites=(), shared=(), announcement=None, complexes=None) -> Case:
    """검산할 결과. cites는 모집 단위 근거 (단위 순번, 쪽, 인용), shared는 공통 수량 (단위 순번들, 수, 쪽, 인용)이다."""
    units = rows if rows is not None else [row(target="가군(생계·의료급여수급자 등)")]
    tree = {
        "data": {
            "announcement": announcement or {"name": "여수미평1 영구임대주택 예비입주자 모집", "postedDate": "2026-10-20",
                                             "applicationStartDate": "2026-11-10",
                                             "applicationEndDate": "2026-11-12", "winnerAnnouncementDate": None},
            "complexes": complexes or [{"sourceComplexName": "여수미평1"}],
            "schedules": [],
        },
        "notApplicable": [],
        "evidence": list(evidence),
    }
    return Case(tree, SupplySheet(
        units=units,
        shared=[Shared("WINNER", count, [units[at] for at in owners], page, quote) for owners, count, page, quote in shared],
        evidence=[Cite(units[at], "", page, quote) for at, page, quote in cites]))


def review(case, pages=(1, 2, 10), texts=None, rental_rows=0):
    texts = texts if texts is not None else [""] * 10
    return checks.review(case.tree, case.sheet, list(pages), texts, rental_rows)


def test_remaps_evidence_pages_to_original_pdf_and_keeps_supply_pages():
    # 본문 근거는 첨부 쪽 번호라 원본 쪽으로 바꾼다. 공급표 근거는 원문 행 ID에서 원본 쪽을 복원했으므로 그대로다.
    case = response(
        shared=[([0], 20, 3, "20")],
        evidence=[{"path": "announcement.name", "page": 1, "quote": "모집"},
                  {"path": "schedules[0]", "page": 3, "quote": "‘26.11.10"}],
    )
    texts = ["예비입주자 모집", "공급 20호"] + [""] * 7 + ["신청기간 ‘26. 11. 10"]

    assert review(case, texts=texts) == []
    assert case.tree["evidence"][1]["page"] == 10
    assert case.sheet.shared[0].page == 3


# 원본 2쪽을 빼고 보낸 공고(양산 국민임대 정정공고): 첨부 11쪽이 원본 12쪽(일정표)이다.
SENT_PAGES = [1, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14]
SCHEDULE_TEXTS = [""] * 11 + ["접수기간 2026.12.01.(화) 10:00 ~ 16:00 인터넷 모바일 (LH청약플러스)", "청약 유의사항 (LH청약플러스)", ""]


def remap(evidence, texts=SCHEDULE_TEXTS):
    warnings = []
    remapped = checks.remap_pages(evidence, SENT_PAGES, warnings, texts)
    return [item["page"] for item in remapped], warnings


def test_uses_original_page_when_model_cites_original_number_instead_of_attached():
    # 모델이 [첨부 11쪽 / 원본 12쪽]에서 12를 적었다. 첨부 번호로 바꾸면 원본 13쪽인데 인용이 없고 원본 12쪽에 있다.
    assert remap([{"path": "announcement.applicationStartDate", "page": 12, "quote": "2026.12.01.(화) 10:00 ~ 16:00"},
                  {"path": "receptionPlaces[0]", "page": 12, "quote": "인터넷 모바일 (LH청약플러스)"}]) == ([12, 12], [])


def test_keeps_attached_page_when_its_quote_is_found_there():
    # 첨부 번호로 바꾼 쪽(원본 13쪽)에 인용이 있으면 원본 12쪽에도 있어도 첨부 번호를 따른다.
    assert remap([{"path": "receptionPlaces[1]", "page": 12, "quote": "(LH청약플러스)"}]) == ([13], [])


def test_keeps_attached_page_when_quote_is_on_neither_page():
    # 어느 쪽에도 없는 인용은 바로잡지 않아 뒤의 근거 검사가 경고한다.
    assert remap([{"path": "schedules[0]", "page": 12, "quote": "2027.02.26.(금)"},
                  {"path": "schedules[1]", "page": 12, "quote": ""}]) == ([13, 13], [])


def test_does_not_use_original_page_that_was_not_sent():
    # 원본 2쪽은 보내지 않았다. 모델이 2를 적었고 인용이 원본 2쪽 글에만 있어도 모델이 보지 않은 쪽은 근거로 붙이지 않는다.
    texts = ["", "접수 2026.12.01", ""] + [""] * 11
    assert remap([{"path": "schedules[0]", "page": 2, "quote": "2026.12.01"}], texts) == ([3], [])


def test_uses_original_page_beyond_attached_range_only_when_quoted_there():
    texts = [""] * 13 + ["계약 2027.03.02"]
    assert remap([{"path": "schedules[0]", "page": 14, "quote": "2027.03.02"},
                  {"path": "schedules[1]", "page": 14, "quote": "2027.04.01"}], texts) == (
        [14], ["schedules[1]: 첨부한 쪽 범위를 벗어난 근거 쪽 번호(14)"])


def test_out_of_range_page_is_left_as_is_with_warning():
    case = response(evidence=[{"path": "receptionPlaces[1]", "page": 7, "quote": "x"}], cites=[(0, 11, "x")],
                    shared=[([0], 20, 0, "20")])

    assert review(case) == [
        "여수미평1 26A: 첨부한 쪽 범위를 벗어난 근거 쪽 번호(11)",
        "공통 수량(여수미평1 26A): 첨부한 쪽 범위를 벗어난 근거 쪽 번호(0)",
        "receptionPlaces[1]: 첨부한 쪽 범위를 벗어난 근거 쪽 번호(7)",
    ]
    assert case.tree["evidence"][0]["page"] == 7
    assert case.sheet.evidence[0].page == 11


def test_warns_rules_the_model_often_breaks():
    case = response(
        announcement={"name": "사천벌리1 영구임대주택 예비입주자 모집", "postedDate": "2026-10-16",
                      "applicationStartDate": "2026-10-28T09:00:00", "applicationEndDate": "2026-10-30",
                      "winnerAnnouncementDate": "2027-01-22"},
        complexes=[{"sourceComplexName": "사천벌리1 영구임대주택 예비입주자 모집"}],
        rows=[row("26.37", 13.5, 39.87, "2025-06", "「가」군", complex_name="사천벌리1")],
    )

    assert review(case, pages=[1]) == [
        "announcement.applicationStartDate: 날짜 형식이 아님(2026-10-28T09:00:00)",
        "complexes[0].sourceComplexName: 단지명이 공고 제목 전체와 같음",
        "사천벌리1 26.37 주택형 이름: 면적 숫자만 있음(26.37)",
        "사천벌리1 26.37 공급면적: 공용면적이 있는데 공급면적도 채워짐",
        "사천벌리1 26.37 입주 예정 연월: 공고일보다 이른 연월(2025-06)",
        "사천벌리1 26.37 공급대상: 표기 규칙 위반(「가」군)",
    ]


def test_warns_quote_words_missing_from_its_original_page():
    case = response(cites=[(0, 3, "26A 13.50 20")],
                    evidence=[{"path": "announcement.name", "page": 1, "quote": "여수미평1 모집"}])
    texts = ["여수미평1  모집", "", "주택형 26A 공용 13.50 모집호수 19"] + [""] * 7

    # 본문 첨부 1쪽은 원본 1쪽이다. 공급표 근거는 원본 쪽에서 낱말마다 찾는다.
    assert review(case, pages=[1, 3], texts=texts) == ["여수미평1 26A: 근거 인용문의 20이(가) 3쪽 원문에 없음"]


def test_quote_differing_from_its_page_only_in_quotation_mark_shape_is_not_warned():
    case = response(cites=[(0, 3, "26A 13.50 19")],
                    evidence=[{"path": "announcement.applicationEndDate", "page": 1, "quote": "'26.09.28.(월)"}])
    texts = ["접수 ’26.09.28.(월)", "", "주택형 26A 공용 13.50 모집호수 19"] + [""] * 7

    assert review(case, pages=[1, 3], texts=texts) == []


def test_quote_shortened_with_ellipsis_is_matched_by_the_words_around_it():
    case = response(evidence=[
        {"path": "complexes[0]", "page": 1, "quote": "물금읍 청운로 41 ... 1105호"},
        {"path": "complexes[1]", "page": 1, "quote": "동면 금산2길 12…1,300호"},
        {"path": "complexes[2]", "page": 1, "quote": "번영로 435 ... 999호"},
        {"path": "complexes[3]", "page": 1, "quote": "동면⋯1,300호 .. 937호"},
        {"path": "complexes[4]", "page": 1, "quote": " … "},
    ])
    texts = ["양산시 물금읍 청운로 41 (가촌리) 공공임대 1105호 동면 금산2길 12 1,300호 번영로 435 937호"]

    # 줄임표 자체는 원문에 없어도 되지만, 줄임표 앞뒤 낱말은 여전히 원문에 있어야 한다.
    assert review(case, pages=[1], texts=texts) == ["complexes[2]: 근거 인용문의 999호이(가) 1쪽 원문에 없음",
                                                    "complexes[4]: 근거 인용문의 …이(가) 1쪽 원문에 없음"]


def test_quote_of_only_an_ellipsis_is_not_evidence_for_any_page():
    item = {"path": "complexes[0]", "page": 1, "quote": "..."}

    assert not checks._quoted_on(item, ["물금읍 청운로 41"], 1)


def test_quote_of_table_row_matches_cells_extracted_in_other_order():
    case = response(cites=[(0, 1, "경암부향 39 39.95 717")])
    texts = ["39.95\n경암부향\n717 39"]

    assert review(case, pages=[1], texts=texts) == []


@pytest.mark.parametrize(("value", "expected"), [
    # 26.375·84.9600은 백엔드 HousingTypeAreas 단위 테스트와 같은 경계값이다. 26.125·26.365는 round()·float 오차로 틀어지는 값이다.
    (26.375, Decimal("26.38")), ("26.375", Decimal("26.38")), ("84.9600", Decimal("84.96")), (84.96, Decimal("84.96")),
    (26.125, Decimal("26.13")), (26.365, Decimal("26.37")),
    (26.3749, Decimal("26.37")), (59, Decimal("59.00")), ("", None), ("면적", None), (None, None), (True, None),
])
def test_area_key_rounds_half_up_at_two_decimals(value, expected):
    assert checks.area_key(value) == expected


def test_numeric_housing_type_with_decimal_area_is_warned_but_integer_is_not():
    case = response(rows=[row(housing_type="39"), row(housing_type="26.37")])

    assert review(case) == [
        "여수미평1 26.37 주택형 이름: 면적 숫자만 있음(26.37)",
    ]


def test_fewer_targets_than_rental_rows_is_warned():
    case = response(rows=[row(target="대학생"), row(target="청년")])

    assert review(case, rental_rows=3) == ["공급표: 공급대상 2개가 임대조건표 3줄보다 적어 빠진 대상이 있을 수 있음"]
    assert review(response(rows=[row(target="대학생"), row(target="청년")]), rental_rows=2) == []


def test_malformed_items_do_not_stop_review():
    case = response(evidence=[{"path": "a", "page": "2"}, "evidence", {"path": "b"}])
    case.tree["data"]["complexes"] = "complexes"

    assert review(case) == ["a: 첨부한 쪽 범위를 벗어난 근거 쪽 번호(2)", "b: 첨부한 쪽 범위를 벗어난 근거 쪽 번호(None)"]


def test_reads_first_json_object_and_ignores_trailing_text():
    tree = response().tree

    assert checks.first_json_object("\n" + json.dumps(tree) + "\n{\"extra\": 1} 끝") == tree


def test_reads_json_object_after_an_explanation_with_braces():
    # 공급 단계 모델이 지시와 달리 JSON 앞에 판단을 글로 먼저 쓰고, 그 글에 중괄호를 쓰는 경우가 있다(동해천곡5 예비입주자 모집).
    tree = response().tree
    reply = "정리하면, 49.69 두 행 {h2, h3}이 수량 칸 하나를 함께 씁니다.\n\n" + json.dumps(tree, ensure_ascii=False)

    assert checks.first_json_object(reply) == tree


@pytest.mark.parametrize("reply", [
    "```json", "{\"data\": ", "정리하면 {h2, h3}\n{\"data\": ", "[1, 2]", "{\"result\": {}}", "{\"data\": []}", "{\"data\": {\"count\": NaN}}",
])
def test_reply_without_extraction_object_is_permanent_error(reply):
    with pytest.raises(PermanentError) as error:
        checks.first_json_object(reply)

    assert error.value.code == checks.INVALID_CODE


@pytest.mark.parametrize("field, value", [
    ("announcement", None), ("announcement", []), ("schedules", None), ("schedules", "없음"),
])
def test_reply_with_wrong_data_shape_is_permanent_error(field, value):
    tree = response().tree
    if value is None:
        del tree["data"][field]
    else:
        tree["data"][field] = value

    with pytest.raises(PermanentError) as error:
        checks.first_json_object(json.dumps(tree, ensure_ascii=False))

    assert error.value.code == checks.INVALID_CODE


def test_note_paths_are_made_readable_by_the_admin_screen():
    tree = {"data": {"unresolvedFields": [
        {"path": "complexes[].parkingCount", "reason": "a"},
        {"path": "data.complexes[0].주차대수", "reason": "b"},
        {"path": "schedules[1]", "reason": "c"},
        {"path": "!!!", "reason": "d"},
    ]}, "notApplicable": [{"path": "$.receptionPlaces[0].address", "reason": "e"},
                          {"path": "receptionPlaces[1].주소", "reason": "f"}, {"path": None, "reason": "g"}]}
    warnings = []

    checks.normalize_note_paths(tree, warnings)

    # 미확인은 범위를 넓혀도 보수적이라 앞부분까지 줄이고 경고한다.
    assert [item["path"] for item in tree["data"]["unresolvedFields"]] == [
        "complexes[*].parkingCount", "complexes[0]", "schedules[1]"]
    # 해당 없음을 상위로 넓히면 그 아래 값이 모두 반영에서 빠지므로 줄이지 않고 뺀다.
    assert [item["path"] for item in tree["notApplicable"]] == ["receptionPlaces[0].address"]
    assert warnings == [
        "unresolvedFields: 읽을 수 없는 경로 data.complexes[0].주차대수를 complexes[0]로 넓혔습니다.",
        "unresolvedFields: 경로를 읽을 수 없는 항목을 뺐습니다(!!!: d)",
        "notApplicable: 경로를 읽을 수 없는 항목을 뺐습니다(receptionPlaces[1].주소: f)",
        "notApplicable: 경로를 읽을 수 없는 항목을 뺐습니다(None: g)",
    ]


def sheet(*types):
    """공급표 주택형 목록. 항목은 (이름, 전용면적, [(주택타입 이름, 전용면적)])다."""
    return {"housingTypes": [{"name": name, "exclusiveArea": area,
                              "houseTypes": [{"name": house, "exclusiveArea": house_area} for house, house_area in houses]}
                             for name, area, houses in types]}


def cells(*rows):
    """원문 표 행 ID마다 읽은 칸. 항목은 (행 ID, 주택형 칸, 주택타입 칸)이다."""
    return {row_id: {"housingType": housing, **({"houseType": house} if house is not None else {})}
            for row_id, housing, house in rows}


def test_a_pdf_housing_type_left_out_of_the_sheet_is_warned_once():
    # 저장은 PDF에 없는 주택형을 지우므로, 모델이 공급표의 형 하나를 빠뜨리면 관리자가 저장 전에 알아야 한다.
    warnings = checks.missing_housing_types(
        sheet(("16A", 16.37, [])),
        cells(("P2:T1:R2", "16A", None), ("P2:T1:R3", "31A", None), ("P2:T1:R4", "31A", None)))

    assert warnings == ["원본 2쪽 공급표의 주택형 31A이(가) 추출 결과에 없어 "
                        "저장하면 지금 공급표의 그 주택형이 지워질 수 있음"]


def test_a_housing_type_whose_name_was_not_confirmed_counts_as_missing():
    # 원문에서 확인하지 못한 이름은 null로 나간다. 그 형은 저장에서 지금 공급표의 형과 짝지어지지 않는다.
    assert checks.missing_housing_types(sheet((None, None, [])), cells(("P3:T1:R2", "16A", None))) == [
        "원본 3쪽 공급표의 주택형 16A이(가) 추출 결과에 없어 저장하면 지금 공급표의 그 주택형이 지워질 수 있음"]


@pytest.mark.parametrize("extracted", [
    sheet(("84", 84.9, [])),  # 주택형 단위로 뽑았다
    sheet(("84A", 84.9, []), ("84B", 84.8, [])),  # 주택타입 단위로 뽑았다
    sheet(("84", None, [("84A", 84.9), ("84B", 84.8)])),
], ids=["housing-type", "house-types", "house-type-list"])
def test_a_merged_housing_type_cell_is_found_by_either_column(extracted):
    # 주택형 칸이 세로로 병합되면 아래 행은 주택형 칸이 비고 주택타입 칸만 있다. 윗행 주택형을 잇는다.
    rows = cells(("P4:T1:R2", "84", "84A"), ("P4:T1:R3", "", "84B"))

    assert checks.missing_housing_types(extracted, rows) == []


def test_an_applicant_mark_wrapped_into_the_next_row_is_not_a_missing_type():
    # 공급대상 열이 없는 표에서 '29 (주거약자)'의 표기가 줄바꿈되어 다음 행 칸에 붙는다. 신청자 표기는 공급대상이 되어 결과 주택형은 29·37이다.
    rows = cells(("P4:T1:R2", "29", None), ("P4:T1:R3", "29 (주거약자)", None), ("P4:T1:R4", "(주거약자) 37", None))

    assert checks.missing_housing_types(sheet(("29", 29.39, []), ("37", 37.28, [])), rows) == []
    assert checks.missing_housing_types(sheet(("29", 29.39, [])), rows) == [
        "원본 4쪽 공급표의 주택형 (주거약자) 37이(가) 추출 결과에 없어 저장하면 지금 공급표의 그 주택형이 지워질 수 있음"]


def test_a_missing_house_type_row_names_both_columns():
    rows = cells(("P4:T1:R2", "84", "84A"), ("P4:T1:R3", "", "84B"))

    assert checks.missing_housing_types(sheet(("84A", 84.9, [])), rows) == [
        "원본 4쪽 공급표의 주택형 84(주택타입 84B)이(가) 추출 결과에 없어 "
        "저장하면 지금 공급표의 그 주택형이 지워질 수 있음"]


def test_total_rows_and_cells_listing_several_types_are_not_missing_types():
    rows = cells(("P5:T1:R2", "26A/26B", None), ("P5:T1:R3", "49A·49B", None), ("P5:T1:R4", "계", None),
                 ("P5:T1:R5", "", None), ("P5:T2:R2", "-", None))

    assert checks.missing_housing_types(sheet(("26A", 26.1, []), ("26B", 26.2, []), ("49A·49B", None, [])), rows) == []


def test_a_total_row_read_as_one_joined_cell_is_not_a_missing_type():
    # 대구대곡 공급표: 합계 행 칸들이 붙어 주택형 칸 하나로 읽혔다. '합 계'로 시작하는 칸은 합계 행이다.
    rows = cells(("P3:T1:R2", "59A", None), ("P3:T1:R9", "합 계 59A 59 19 20 573", None), ("P3:T1:R10", "", None))

    assert checks.missing_housing_types(sheet(("59A", 59.9, [])), rows) == []
    # 합계로 시작하지 않는 이름은 그대로 센다(총계약면적처럼 낱말이 이어지는 칸 포함).
    assert checks.missing_housing_types(sheet(("59A", 59.9, [])), cells(("P3:T1:R2", "총계약 84", None))) == [
        "원본 3쪽 공급표의 주택형 총계약 84이(가) 추출 결과에 없어 저장하면 지금 공급표의 그 주택형이 지워질 수 있음"]


def test_a_complex_name_written_in_the_housing_type_column_is_not_a_missing_type():
    # 전주 평화 공고: '공급 형별' 열에 단지명을 적고 형은 전용면적(26.37)으로만 적었다. 결과의 단지명과 같은 칸은 형이 아니다.
    extracted = {"housingTypes": [{"name": "26.37", "complexName": "전주 평화 1단지", "houseTypes": []},
                                  {"name": "26.37", "complexName": "전주 평화 4단지", "houseTypes": []}]}
    rows = cells(("P2:T1:R4", "전주 평화 1단지", None), ("P2:T1:R5", "", None), ("P2:T1:R6", "전주평화 4단지", None))

    assert checks.missing_housing_types(extracted, rows) == []
    # 단지명을 확인하지 못해 비운 결과에서는 그 칸을 형과 구별하지 못해 경고한다.
    blank = {"housingTypes": [{"name": "26.37", "complexName": "", "houseTypes": []}]}
    assert len(checks.missing_housing_types(blank, rows)) == 2


def test_a_merged_cell_does_not_carry_over_to_another_table():
    rows = cells(("P6:T1:R2", "16A", None), ("P6:T2:R2", "", "36A"))

    assert checks.missing_housing_types(sheet(("16A", 16.37, [])), rows) == [
        "원본 6쪽 공급표의 주택형 36A이(가) 추출 결과에 없어 저장하면 지금 공급표의 그 주택형이 지워질 수 있음"]


def test_a_trailing_note_in_parentheses_does_not_make_a_type_missing():
    # 공급표가 31AS (주거약자용)으로 적고 결과가 31AS로 냈다. 화면도 끝 괄호를 떼고 주택형을 짝짓는다.
    assert checks.missing_housing_types(sheet(("31AS", 31.96, [])), cells(("P4:T1:R2", "31AS (주거약자용)", None))) == []


def held(warnings):
    return [warning for warning in warnings if checks.holds_publication(warning)]


def test_only_pdf_defects_among_the_review_warnings_hold_publication():
    case = response(
        announcement={"name": "사천벌리1 영구임대주택 예비입주자 모집", "postedDate": "2026-10-16",
                      "applicationStartDate": "2026-10-28T09:00:00", "applicationEndDate": "2026-10-30",
                      "winnerAnnouncementDate": "2027-01-22"},
        complexes=[{"sourceComplexName": "사천벌리1 영구임대주택 예비입주자 모집"}],
        rows=[row("26.37", 13.5, 39.87, "2025-06", "「가」군", complex_name="사천벌리1")],
        cites=[(0, 1, "26.37 20")], shared=[([0], 20, 0, "20")],
        evidence=[{"path": "receptionPlaces[0]", "page": 7, "quote": "x"}],
    )

    warnings = review(case, pages=[1], texts=["26.37 13.5"], rental_rows=2)

    assert sorted(held(warnings)) == sorted([
        "사천벌리1 26.37: 근거 인용문의 20이(가) 1쪽 원문에 없음",
        "공통 수량(사천벌리1 26.37): 첨부한 쪽 범위를 벗어난 근거 쪽 번호(0)",
        "receptionPlaces[0]: 첨부한 쪽 범위를 벗어난 근거 쪽 번호(7)",
        "공급표: 공급대상 1개가 임대조건표 2줄보다 적어 빠진 대상이 있을 수 있음",
        "announcement.applicationStartDate: 날짜 형식이 아님(2026-10-28T09:00:00)",
        "complexes[0].sourceComplexName: 단지명이 공고 제목 전체와 같음",
        "사천벌리1 26.37 공급대상: 표기 규칙 위반(「가」군)",
    ])
    # 면적 숫자만 있는 이름, 공용·공급면적 중복, 이른 입주 연월은 경고로만 남는다.
    assert len(warnings) == len(held(warnings)) + 3


def test_missing_source_table_housing_type_holds_publication():
    warnings = checks.missing_housing_types(
        {"housingTypes": [{"name": "29", "exclusiveArea": 29.39}]},
        {"P3:T1:R2": {"housingType": "37"}})

    assert [checks.holds_publication(warning) for warning in warnings] == [True]
