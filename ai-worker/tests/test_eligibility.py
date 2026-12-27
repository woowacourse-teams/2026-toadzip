import re
from importlib.resources import files

import pytest

from ai_worker import eligibility
from ai_worker.eligibility import SupplyGroups

# 첨부 순번 N은 원본 N + 10쪽이다. 쪽 번호를 그대로 쓰면 첨부 순번을 원본 쪽으로 바꾸지 않아도 테스트가 통과한다.
_FIRST_SOURCE_PAGE = 11


def _normalize(requirements, routes=(), pages=None, posted="2026-09-30", outside=(), supply_groups=None, **rest):
    """requirements에 id(r1, r2 …)와 첨부 1쪽을 기본으로 붙여 정리한다. pages는 첨부 순서대로의 쪽 글이고,
    주지 않으면 요건·자격·제한 문구가 모두 적힌 한 쪽이다. outside는 모델에 보내지 않은, 그 뒤 원본 쪽들의 글이다."""
    requirements = [{"id": f"r{index}", "page": 1, **item} for index, item in enumerate(requirements, 1)]
    if pages is None:
        written = [*requirements, *rest.get("qualifications", []), *rest.get("exclusions", []), rest.get("rankLimit") or {}]
        pages = ["\n".join(str(item.get(key, "")) for item in written for key in ("text", "name", "title", "body"))]
    numbers = list(range(_FIRST_SOURCE_PAGE, _FIRST_SOURCE_PAGE + len(pages)))
    return eligibility.normalize({"requirements": requirements, "routes": list(routes), **rest}, posted, numbers,
                                 dict(enumerate([*pages, *outside], _FIRST_SOURCE_PAGE)), supply_groups)


def _common(result):
    return result.data["common"]["requirements"]


def _unverified(result):
    """숫자 확인 필요 경고에 적힌 이유들. 근거가 있어도 원문과 맞는지 확정하지 못한 숫자는 비우고 이 경고로 알린다."""
    return [warning for warning in result.warnings if "숫자 확인 필요" in warning]


@pytest.mark.parametrize("written, expected", [
    ("10,800만원", 108_000_000), ("3억 3,700만원", 337_000_000), ("37,080천원", 37_080_000),
    ("1억원", 100_000_000), ("45,420,000원", 45_420_000), ("24,500만원 이하", 245_000_000), ("약 3억", None), ("만원", None),
    # 빈칸 양식 표기를 모델이 그대로 옮겨도 읽는다(공주옥룡 실측: 이 표기를 읽지 못해 자산·자동차 기준이 비었다).
    ("( 24,500 )만원", 245_000_000), ("( 4,542 )만원 이하", 45_420_000),
    # 국민임대 표준 양식은 총자산을 백만원 단위로 적는다(인천논현2단지: 이 표기를 읽지 못해 자산 기준이 원문 그대로 목록에 남았다).
    ("( 345 )백만원 이하", 345_000_000), ("345백만원", 345_000_000),
    # SH·민간임대 공고는 만 단위 안에 천·백을 한글로 적는다(SH 178번: 이 표기를 읽지 못해 총자산 기준이 목록에 남았다).
    ("2억4천5백만원 이하", 245_000_000), ("1억 6천만원", 160_000_000), ("3천만원", 30_000_000), ("4천5백42만원", 45_420_000),
    ("2백5십만원", 2_500_000), ("5천원", 5_000), ("3억만원", None), ("천만원", None),
])
def test_amount_written_in_korean_units_becomes_won(written, expected):
    assert eligibility.amount_krw(written) == expected


def test_numbers_not_in_the_requirement_text_are_cleared_with_a_number_check_warning():
    """근거가 있는 요건도 원문과 맞는지 확정하지 못한 숫자는 판정에 쓰지 않는다. 보정을 적용하면 곧바로 공개되므로 잘못 옮긴 숫자로
    판정하지 않고, 숫자를 비워 목록으로 보이며 모델이 읽은 숫자는 경고에 남긴다. 경고는 JSON 경로가 아니라 요건 문구로 가리킨다."""
    result = _normalize([
        {"kind": "AGE", "scope": "APPLICANT", "minimum": 19, "maximum": 39, "text": "만 19세 이상 만 40세 이하인 자"},
        {"kind": "INCOME", "scope": "HOUSEHOLD", "standard": "URBAN_WORKER_MONTHLY_INCOME", "year": "전년도", "percent": 70,
         "extraBySize": [{"size": 1, "extra": 20}], "text": "70% 이하(1인 가구 90%)"},
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "3억 3,700만원", "text": "총자산가액 3억 3,700만원 이하"},
        {"kind": "CAR_VALUE", "scope": "HOUSEHOLD", "amount": "3,708만원", "text": "자동차가액 3,557만원 이하"},
    ])

    age, income, assets, car = _common(result)
    assert (age["minimum"], age["maximum"]) == (None, None)
    assert (income["percent"], income["incomeBaseYear"], income["householdSizeExtraPercent"]) == (
        70, 2025, [{"householdSize": 1, "percent": 20}])
    assert (assets["maximumKrw"], car["maximumKrw"]) == (337_000_000, None)
    assert result.warnings == [
        "신청자격 요건 '만 19세 이상 만 40세 이하인 자'(나이): 숫자 확인 필요. 모델이 적은 문구와 원문 p.11 글에 대조했지만 이 숫자가 맞는지 확정하지 못해 판정하지 않고 목록으로 남깁니다(문구에 없는 숫자(39)).",
        "신청자격 요건 '자동차가액 3,557만원 이하'(자동차가액): 숫자 확인 필요. 모델이 적은 문구와 원문 p.11 글에 대조했지만 이 숫자가 맞는지 확정하지 못해 판정하지 않고 목록으로 남깁니다(문구에 없는 금액(3,708만원)).",
    ]
    assert [item["path"] for item in result.evidence] == [f"eligibility.common.requirements[{index}]" for index in range(4)]


def test_an_unreadable_number_clears_every_number_of_the_requirement():
    """숫자로 읽을 수 없는 값이 하나라도 있으면 그 요건의 숫자를 모두 비운다(서버가 직접 확인으로 둔다).
    나이 상한만 비우고 하한을 남기면 서버가 상한을 제한 없음으로 읽어 판정이 넓어진다."""
    result = _normalize([
        {"kind": "AGE", "scope": "APPLICANT", "minimum": 19, "maximum": "39세", "text": "만 19세 이상 39세 이하"},
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "약 3억", "text": "총자산 약 3억"},
        {"kind": "INCOME", "scope": "HOUSEHOLD", "year": "최근", "percent": 70, "text": "월평균소득 70% 이하"},
    ])

    age, assets, income = _common(result)
    assert (age["minimum"], age["maximum"]) == (None, None)
    assert assets["maximumKrw"] is None
    assert (income["percent"], income["incomeBaseYear"]) == (None, None)
    assert result.warnings == [
        "신청자격 요건 '만 19세 이상 39세 이하'(나이): 숫자를 읽지 못해 판정하지 않고 목록으로 남깁니다(숫자가 아닌 값(39세)).",
        "신청자격 요건 '총자산 약 3억'(자산): 숫자를 읽지 못해 판정하지 않고 목록으로 남깁니다(원 단위로 읽지 못한 금액 표기(약 3억)).",
        "신청자격 요건 '월평균소득 70% 이하'(소득): 숫자를 읽지 못해 판정하지 않고 목록으로 남깁니다(정하지 못한 소득 기준 연도(최근)).",
    ]


def test_secondary_numbers_are_checked_against_the_evidence_page_and_amounts_on_a_number_boundary():
    """가구원 수별 최종 비율과 거주 개월은 짧은 요건 문구 대신 근거 쪽 글에서 찾는다. 금액은 10,800만원 안의 800만원처럼 숫자 중간에서 맞추지 않는다."""
    income_page = "월평균소득의 100퍼센트 이하 단, 가구원수가 1인인 경우에는 120퍼센트, 2인인 경우 110퍼센트 총자산가액 10,800만원 이하"
    income = {"kind": "INCOME", "scope": "HOUSEHOLD", "standard": "URBAN_WORKER_MONTHLY_INCOME", "year": "전년도",
              "percent": 100, "text": "월평균소득의 100퍼센트 이하"}

    result = _normalize([
        {**income, "percentBySize": [{"size": 1, "percent": 120}, {"size": 2, "percent": 110}]},
        {"kind": "RESIDENCE", "regions": ["인천광역시"], "months": 24, "text": "인천광역시에 거주", "page": 2},
        {"kind": "ASSETS", "scope": "APPLICANT", "amount": "800만원", "text": "총자산가액 10,800만원 이하"},
        {**income, "extraBySize": [{"size": 1, "extra": 50}]},
    ], pages=[income_page, "인천광역시에 거주 입주자모집공고일 현재 2년 이상 계속 거주"])
    by_final, residence, assets, wrong_extra = _common(result)

    # 계약의 가구원 수별 값은 기본 비율에 더하는 값이다(120% → 20).
    assert (by_final["percent"], by_final["householdSizeExtraPercent"]) == (
        100, [{"householdSize": 1, "percent": 20}, {"householdSize": 2, "percent": 10}])
    assert residence["minimumMonths"] == 24
    # 10,800만원 안의 800만원, 근거 쪽에 없는 가구원 수별 최종 비율(150%)은 맞지 않아 숫자를 비우고 경고한다.
    assert assets["maximumKrw"] is None
    assert (wrong_extra["percent"], wrong_extra["householdSizeExtraPercent"]) == (None, [])
    reasons = " ".join(_unverified(result))
    assert "문구에 없는 금액(800만원)" in reasons and "원문 쪽에 없는 가구원 수별 소득 비율(1인 150%)" in reasons
    assert "120%" not in reasons and "110%" not in reasons


def test_final_percents_by_household_size_without_a_base_use_the_largest_size_as_the_base():
    """원문이 '1인 120%, 2인 110%, 3인 이상 100%'처럼 가구원 수별 비율만 적으면 가장 큰 가구원 수의 비율이 기본 비율이다.
    기본으로 볼 비율이 없으면(1·2인만 있음) 숫자를 비운다."""
    text = "가구원수별 가구당 월평균소득 1인 120%, 2인 110%, 3인 이상 100% 이하"
    sizes = [{"size": 1, "percent": 120}, {"size": 2, "percent": 110}, {"size": 3, "percent": 100}]

    result = _normalize([{"kind": "INCOME", "scope": "HOUSEHOLD", "year": "전년도", "text": text, "percentBySize": sizes},
                         {"kind": "INCOME", "scope": "HOUSEHOLD", "year": "전년도", "text": text, "percentBySize": sizes[:2]}])

    with_base, without_base = _common(result)
    assert (with_base["percent"], with_base["householdSizeExtraPercent"]) == (
        100, [{"householdSize": 1, "percent": 20}, {"householdSize": 2, "percent": 10}])
    assert (without_base["percent"], without_base["householdSizeExtraPercent"]) == (None, [])
    assert [warning for warning in result.warnings if "기본 소득 비율이 없는 가구원 수별 비율" in warning]


@pytest.mark.parametrize("written, expected", [
    ("전년도", 2025), ("2026년", 2026), ("당해연도", 2026), ("당해년도", 2026), ("최근", None)])
def test_income_base_year_is_resolved_from_the_posted_date(written, expected):
    [income] = _common(_normalize([{"kind": "INCOME", "year": written, "text": "소득"}]))

    assert income["incomeBaseYear"] == expected


def test_unknown_kinds_and_nested_any_of_become_other_and_scopes_are_closed():
    other, any_of, no_house, family = _common(_normalize([
        {"kind": "SAVINGS_ACCOUNT", "text": "청약통장 가입"},
        {"kind": "ANY_OF", "text": "대학생 또는 취업준비생", "options": ["r3", "r4", "없는 요건"]},
        {"kind": "UNIVERSITY_STUDENT", "text": "대학 재학"},
        {"kind": "ANY_OF", "text": "중첩", "options": []},
        {"kind": "NO_HOUSE", "scope": "FAMILY", "text": "무주택"},
        {"kind": "FAMILY_TYPE", "familyTypes": ["COUPLE_OR_ENGAGED", "DIVORCED", "UNMARRIED"], "text": "혼인 중이 아닐 것"},
    ]))

    assert other == {"kind": "OTHER", "asWritten": "청약통장 가입"}
    # 선택 요건(r3, r4)은 ANY_OF 안에만 있고 공고 전체 요건으로 따로 나오지 않는다.
    # 중첩된 선택 요건(r4)과 응답에 없는 선택 요건은 빼지 않고 직접 확인(OTHER)으로 남긴다.
    assert [option["kind"] for option in any_of["options"]] == ["UNIVERSITY_STUDENT", "OTHER", "OTHER"]
    assert no_house["scope"] is None
    assert family["familyTypes"] == ["UNMARRIED", "COUPLE_OR_ENGAGED"]


def test_requirements_shared_by_every_route_become_common_and_the_rest_stay_with_their_route():
    """모델은 요건을 한 번만 쓰고 경로가 id로 가리킨다. 모든 경로가 가리키는 요건은 공고 전체(common), 나머지는 그 경로의 요건이 되고
    근거 쪽은 첨부 순번에서 원본 쪽 번호로 바뀐다. 경로 요약은 그 경로 첫 근거와 함께 공급대상 신청 조건이 된다."""
    result = _normalize(
        [{"kind": "NO_HOUSE", "scope": "HOUSEHOLD", "text": "무주택세대구성원"},
         {"kind": "AGE", "scope": "APPLICANT", "minimum": 65, "text": "만 65세 이상", "page": 2},
         {"kind": "UNIVERSITY_STUDENT", "text": "대학에 재학 중인 사람", "page": 3}],
        routes=[{"name": "고령자", "requires": ["r1", "r2"], "anyOfQualifications": ["q1"], "summary": "65세 이상"},
                {"name": "취업준비생", "supplyTarget": "대학생", "requires": ["r1", "r3"], "summary": "재학 중"}],
        qualifications=[{"id": "q1", "name": "주거급여 수급자", "law": "「주거급여법」", "text": "주거급여 수급자", "page": 2}],
        exclusions=[{"title": "재당첨 제한", "body": "공공임대 당첨자", "page": 3}, {"title": "", "body": "제목 없음", "page": 3}],
        pages=["무주택세대구성원", "만 65세 이상 주거급여 수급자", "대학에 재학 중인 사람 공공임대 당첨자"])

    assert [requirement["kind"] for requirement in _common(result)] == ["NO_HOUSE"]
    assert result.data["common"]["summary"] is None
    assert [(target["target"], target["supplyTarget"], [item["kind"] for item in target["requirements"]])
            for target in result.data["targets"]] == [("고령자", "고령자", ["AGE"]), ("취업준비생", "대학생", ["UNIVERSITY_STUDENT"])]
    # 경로 분류는 경로 이름에서 읽는다(서버가 이 분류로 공급대상에 잇는다).
    assert [target["groups"] for target in result.data["targets"]] == [["ELDERLY"], ["UNIVERSITY_STUDENT"]]
    assert result.data["targets"][0]["qualifications"] == [
        {"exactName": "주거급여 수급자", "legalBasis": "「주거급여법」", "conditionsAsWritten": "주거급여 수급자"}]
    assert result.data["exclusions"] == [{"title": "재당첨 제한", "body": "공공임대 당첨자"}]
    assert [(item["path"], item["page"], item["quote"]) for item in result.evidence] == [
        ("eligibility.common.requirements[0]", 11, "무주택세대구성원"),
        ("eligibility.targets[0].requirements[0]", 12, "만 65세 이상"),
        ("eligibility.targets[0].qualifications[0]", 12, "주거급여 수급자"),
        ("eligibility.targets[1].requirements[0]", 13, "대학에 재학 중인 사람"),
        ("eligibility.exclusions[0]", 13, "공공임대 당첨자")]
    # 하위 경로(취업준비생)의 요약은 그 경로가 속한 공급표 대상(대학생)에 붙는다.
    assert [(item["target"], item["condition"]) for item in result.conditions] == [("고령자", "65세 이상"), ("대학생", "재학 중")]
    assert [(item["path"], item["page"]) for item in result.condition_evidence] == [
        ("applicationConditions[0]", 12), ("applicationConditions[1]", 13)]
    assert result.warnings == []


def test_a_single_unnamed_route_applies_to_the_whole_announcement_and_a_single_named_route_keeps_its_target():
    requirements = [{"kind": "NO_HOUSE", "scope": "HOUSEHOLD", "text": "무주택세대구성원"}]
    qualifications = [{"id": "q1", "name": "생계급여 수급자", "text": "생계급여 수급자", "page": 1}]

    whole = _normalize(requirements, [{"requires": ["r1"], "anyOfQualifications": ["q1"], "summary": "무주택 수급자"}],
                       qualifications=qualifications)
    single = _normalize(requirements, [{"name": "고령자", "requires": ["r1"], "summary": "무주택 고령자"}])

    assert whole.data["targets"] == [] and whole.data["common"]["summary"] == "무주택 수급자"
    assert [item["exactName"] for item in whole.data["common"]["qualifications"]] == ["생계급여 수급자"]
    assert whole.conditions == [{"target": None, "condition": "무주택 수급자"}]
    # 경로가 하나여도 이름이 있으면 그 대상의 요건이다. 공고 전체로 올리면 공급표의 다른 대상에도 적용된다.
    assert _common(single) == [] and [item["kind"] for item in single.data["targets"][0]["requirements"]] == ["NO_HOUSE"]
    assert [(item["target"], item["condition"]) for item in single.conditions] == [("고령자", "무주택 고령자")]


def test_unlinked_and_unknown_items_are_dropped_with_readable_warnings():
    """경로가 가리키지 않은 요건·자격, 이름 없는 경로·자격은 빼고 알린다. 경로가 가리킨 요건이 응답에 없으면 그 경로가
    남은 요건만으로 충족되지 않게 직접 확인 요건(OTHER)을 남긴다."""
    result = _normalize(
        [{"kind": "NO_HOUSE", "scope": "HOUSEHOLD", "text": "무주택세대구성원"}, {"kind": "OTHER", "text": "청약통장 가입"}],
        routes=[{"name": "청년", "requires": ["r1", "r9"], "anyOfQualifications": ["q2"]}, {"name": "고령자", "requires": ["r1"]},
                {"name": " ", "requires": ["r1"], "summary": "버림"}],
        qualifications=[{"id": "q1", "name": "차상위계층", "text": "차상위계층", "page": 1},
                        {"id": "q2", "name": " ", "text": "빈 자격", "page": 1}])

    assert [target["target"] for target in result.data["targets"]] == ["청년", "고령자"]
    assert result.data["targets"][0]["qualifications"] == [] and len(_common(result)) == 1
    assert result.data["targets"][0]["requirements"] == [
        {"kind": "UNRESOLVED", "asWritten": "모델 응답에서 빠진 요건이 있습니다. 공고문에서 신청자격을 확인해 주세요."}]
    assert result.data["targets"][1]["requirements"] == []
    assert not [item for item in result.evidence if item["path"].startswith("eligibility.targets[0].requirements")]
    assert result.warnings == [
        "신청자격: 이름이 없는 신청 경로 1개를 뺐습니다.",
        "신청자격: 경로가 가리킨 요건(r9)이 응답에 없어 판단 보류로 남겼습니다.",
        "신청자격: 경로가 가리킨 직접 확인 자격(q2)에 이름이 없어 뺐습니다.",
        "신청자격: 어느 신청 경로에도 쓰이지 않은 요건 1개를 뺐습니다('청약통장 가입').",
        "신청자격: 어느 신청 경로에도 쓰이지 않은 직접 확인 자격 1개를 뺐습니다('차상위계층').",
    ]


def test_adult_age_option_numbers_and_amount_suffix_are_checked_against_their_own_text():
    """민법상 성년자는 숫자 없이도 19세다. 선택 요건은 제 문구와 근거로, 금액의 '이하'는 떼고 대조한다."""
    result = _normalize([
        {"kind": "AGE", "scope": "APPLICANT", "minimum": 19, "text": "민법상 성년자인 무주택세대구성원"},
        {"kind": "ANY_OF", "text": "6세 이하 자녀(태아포함)를 둔 자", "options": ["r3", "r4"]},
        {"kind": "MARRIAGE_PERIOD", "maximum": 7, "text": "혼인기간이 7년 이내일 것", "page": 2},
        {"kind": "AGE", "scope": "YOUNGEST_CHILD", "maximum": 6, "text": "6세 이하 자녀(태아포함)를 둔 자"},
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "24,500만원 이하", "text": "총자산가액 24,500만원 이하"},
    ], pages=["민법상 성년자인 무주택세대구성원 6세 이하 자녀(태아포함)를 둔 자 총자산가액 24,500만원 이하", "혼인기간이 7년 이내일 것"])

    adult, any_of, assets = _common(result)
    assert adult["minimum"] == 19
    assert [option.get("maximum") for option in any_of["options"]] == [7, 6]
    assert assets["maximumKrw"] == 245_000_000
    assert result.warnings == []
    assert ("eligibility.common.requirements[1].options[0]", 12, "혼인기간이 7년 이내일 것") in [
        (item["path"], item["page"], item["quote"]) for item in result.evidence]


@pytest.mark.parametrize("amount, text", [
    # 표기가 달라도 같은 금액이면 인정한다. 공고문이 빈칸 양식처럼 적어도 같은 금액이다.
    ("24,500만원", "총자산가액 245,000,000원 이하"), ("24,500만원", "총 자산 가액 합산 기준 ( 24,500 )만원 이하"),
    ("2억 4,500만원", "총자산 24,500만원 이하"),
])
def test_amount_is_compared_by_value_with_the_amounts_written_in_the_text(amount, text):
    [assets] = _common(_normalize([{"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": amount, "text": text}]))

    assert (assets["maximumKrw"], assets["amountAsWritten"]) == (245_000_000, amount)


def test_text_that_is_not_in_the_source_leaves_the_requirement_without_evidence_and_numbers():
    """요건 문구가 원문 표기와 근거 인용을 겸하므로, 문구의 낱말이 원문 쪽 글에 모두 있어야 근거가 붙고 숫자가 남는다.
    모델이 문구와 숫자를 함께 지어내면 문구 안의 숫자 대조만으로는 걸리지 않는다. 근거가 없는 요건은 서버가 판정에 쓰지 않고 목록으로만 보인다."""
    pages = ["만 19세 이상 39세 이하인 사람", "총자산 3억 3,700만원 이하"]

    result = _normalize([
        {"kind": "AGE", "scope": "APPLICANT", "minimum": 19, "maximum": 39, "text": "만 19세 이상 39세 이하인 사람"},
        {"kind": "AGE", "scope": "APPLICANT", "minimum": 19, "maximum": 45, "text": "만 19세 이상 45세 이하인 사람"},
        {"kind": "NO_HOUSE", "scope": "HOUSEHOLD", "text": "무주택세대구성원", "page": 9},
    ], pages=pages)

    on_page, invented, out_of_range = _common(result)
    assert (on_page["minimum"], on_page["maximum"]) == (19, 39)
    assert (invented["minimum"], invented["maximum"], invented["asWritten"]) == (None, None, "만 19세 이상 45세 이하인 사람")
    assert [item["path"] for item in result.evidence] == ["eligibility.common.requirements[0]"]
    assert result.warnings == [
        "신청자격 요건 '만 19세 이상 45세 이하인 사람'(나이): 근거 쪽에서 이 문구를 찾지 못해 판정에 쓰지 않고 목록으로만 남깁니다.",
        "신청자격 요건 '무주택세대구성원'(무주택): 근거 쪽에서 이 문구를 찾지 못해 판정에 쓰지 않고 목록으로만 남깁니다.",
    ]
    assert out_of_range == {"kind": "NO_HOUSE", "asWritten": "무주택세대구성원", "scope": "HOUSEHOLD"}


def test_evidence_page_is_the_page_the_text_is_on_when_the_model_cites_another_page():
    """모델은 첨부 순번 대신 원본 쪽 번호를 적거나 옆 쪽을 가리키기도 한다(공주옥룡 실측: 첨부 7쪽의 순위 한정 문구를 원본 쪽 번호 8로 적음).
    문구가 원문에 있으면 실제로 있는 쪽을 근거 쪽으로 쓰고 숫자를 남긴다. 가리킨 쪽에도 있으면 가리킨 쪽이 먼저다."""
    pages = ["무주택세대구성원", "총자산 3억 3,700만원 이하\n금회 모집은 1순위에 한합니다", "무주택세대구성원 유지"]

    result = _normalize(
        [{"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "3억 3,700만원", "text": "총자산 3억 3,700만원 이하", "page": 1},
         {"kind": "NO_HOUSE", "scope": "HOUSEHOLD", "text": "무주택세대구성원", "page": 3}],
        routes=[{"name": "가. 수급자", "rank": 1, "requires": ["r1", "r2"]}, {"name": "타. 일반", "rank": 2, "requires": ["r1", "r2"]}],
        rankLimit={"ranks": [1], "text": "금회 모집은 1순위에 한합니다", "page": 12}, pages=pages)

    assert [target["target"] for target in result.data["targets"]] == ["가. 수급자"]
    assert result.data["targets"][0]["requirements"][0]["maximumKrw"] == 337_000_000
    assert [(item["path"], item["page"]) for item in result.evidence] == [
        ("eligibility.targets[0].requirements[0]", _FIRST_SOURCE_PAGE + 1), ("eligibility.targets[0].requirements[1]", _FIRST_SOURCE_PAGE + 2)]


def test_text_is_found_on_the_page_across_line_breaks_cell_order_and_middle_dot_variants():
    """PDF 글은 줄바꿈·칸 순서·가운뎃점 글자가 모델이 옮긴 문구와 다를 수 있어 낱말마다, 가운뎃점은 같은 글자로 보고 찾는다."""
    [requirement] = _common(_normalize(
        [{"kind": "OTHER", "text": "생계·의료급여 수급자 선정기준의 소득인정액 이하"}],
        pages=["소득인정액 이하\n수급자 선정기준의 생계ㆍ의료급여\n수급자"]))

    assert requirement["asWritten"] == "생계·의료급여 수급자 선정기준의 소득인정액 이하"


def test_text_found_across_line_breaks_cell_order_and_middle_dot_variants_gets_evidence_without_a_warning():
    result = _normalize([{"kind": "OTHER", "text": "생계·의료급여 수급자 선정기준의 소득인정액 이하"}],
                        pages=["소득인정액 이하\n수급자 선정기준의 생계ㆍ의료급여\n수급자"])

    assert result.evidence == [{"path": "eligibility.common.requirements[0]", "page": _FIRST_SOURCE_PAGE,
                                "quote": "생계·의료급여 수급자 선정기준의 소득인정액 이하"}]
    assert result.warnings == []


@pytest.mark.parametrize("ranks, text, page, kept", [
    # 한정 문구가 원문 쪽에 있고 순위 숫자가 그 문구에 있을 때만 다른 순위 경로를 뺀다.
    ([1], "금회 모집은 1순위에 한합니다", "금회 모집은 1순위에 한합니다", ["가. 수급자", "순위 없는 경로"]),
    ([1], "금회 모집은 1순위에 한합니다", "입주자 선정 순위 안내", ["가. 수급자", "타. 일반", "순위 없는 경로"]),
    ([1], "금회 모집 대상자", "금회 모집 대상자", ["가. 수급자", "타. 일반", "순위 없는 경로"]),
    # 문구가 더 많은 순위를 받는다고 적었으면(모델이 ranks를 덜 씀) 받는 순위의 경로를 빼지 않는다.
    ([1], "금회 모집은 1순위 및 2순위에 한합니다", "금회 모집은 1순위 및 2순위에 한합니다", ["가. 수급자", "타. 일반", "순위 없는 경로"]),
    # 순위 숫자가 있어도 한정하는 문장이 아니면(순위 설명) 빼지 않는다.
    ([1], "1순위 : 해당 주택이 건설되는 지역에 거주하는 자", "1순위 : 해당 주택이 건설되는 지역에 거주하는 자",
     ["가. 수급자", "타. 일반", "순위 없는 경로"]),
    ([1], "1순위 해당자만 신청 가능", "1순위 해당자만 신청 가능", ["가. 수급자", "순위 없는 경로"]),
    # 한정에 맞는 경로가 하나도 없으면(모델이 순위를 잘못 붙임) 모두 남긴다.
    ([3], "금회 모집은 3순위에 한합니다", "금회 모집은 3순위에 한합니다", ["가. 수급자", "타. 일반", "순위 없는 경로"]),
])
def test_routes_of_ranks_not_recruited_are_dropped_only_when_the_limit_is_on_the_page(ranks, text, page, kept):
    """모집하지 않는 순위의 경로가 남으면 신청할 수 없는 사람에게 지원 가능으로 보인다. 모델이 한정을 잘못 읽어 정상 경로를 빼는 것은 더 나쁘므로,
    한정 문구를 원문에서 확인한 때만 뺀다."""
    result = _normalize(
        [{"kind": "NO_HOUSE", "scope": "HOUSEHOLD", "text": "무주택세대구성원"}, {"kind": "OTHER", "text": "일반 입주자"}],
        routes=[{"name": "가. 수급자", "rank": 1, "requires": ["r1"]}, {"name": "타. 일반", "rank": 2, "requires": ["r1", "r2"]},
                {"name": "순위 없는 경로", "requires": ["r1"]}],
        rankLimit={"ranks": ranks, "text": text, "page": 1}, pages=["무주택세대구성원 일반 입주자 " + page])

    assert [target["target"] for target in result.data["targets"]] == kept
    dropped = "타. 일반" not in kept
    assert ("신청자격: 이번 모집은 1순위만 받아 다른 순위 경로를 뺐습니다(타. 일반)." in result.warnings) is dropped
    # 뺀 경로만 쓰던 요건은 '쓰이지 않은 요건' 경고를 내지 않는다.
    assert not [warning for warning in result.warnings if "어느 신청 경로에도" in warning]


def test_reply_without_the_requirement_and_route_lists_is_a_failed_stage():
    result = eligibility.normalize({"data": {}}, "2026-09-30", [1], {1: ""})

    assert result.data is None and result.warnings == ["신청자격을 읽지 못했습니다: AI 모델 응답의 신청자격 형식이 맞지 않습니다."]


def test_reply_without_requirements_yields_empty_groups():
    result = _normalize([])

    assert result.data == {"common": {"requirements": [], "qualifications": [], "summary": None},
                           "targets": [], "exclusions": []}
    assert (result.evidence, result.conditions, result.warnings) == ([], [], [])


def test_route_groups_come_from_the_route_name_then_from_its_supply_target():
    # 울산다운2: 모델은 '주거약자용 신혼부부' 경로의 소속 대상을 '신혼부부·한부모가족'으로 적었다. 경로 이름의 주거약자를 잃으면
    # 주거약자용이 아닌 공급대상에도 이어진다. 이름이 상수 밖이면(1순위) 소속 대상(가군)으로 정한다.
    result = _normalize([{"kind": "NO_HOUSE", "scope": "HOUSEHOLD", "text": "무주택세대구성원"}], routes=[
        {"name": "주거약자용 신혼부부", "supplyTarget": "신혼부부·한부모가족", "requires": ["r1"], "summary": "주거약자"},
        {"name": "1순위", "supplyTarget": "가군", "requires": ["r1"], "summary": "생계급여"}], pages=["무주택세대구성원"])

    assert [target["groups"] for target in result.data["targets"]] == [["NEWLYWED", "HOUSING_VULNERABLE"], ["GA_CLASS"]]


def test_sub_route_summary_reaches_its_supply_target_condition_through_merge():
    """하위 경로(대학생 계층의 취업준비생)의 요약은 그 경로가 속한 공급표 대상(대학생)의 신청 조건에 붙는다."""
    from ai_worker import merge

    extracted = _normalize([{"kind": "JOB_SEEKER", "text": "졸업 또는 중퇴한 지 2년 이내"}], routes=[
        {"name": "취업준비생", "supplyTarget": "대학생", "requires": ["r1"], "summary": "졸업·중퇴 2년 이내 취업준비생"}])
    from ai_worker.supply_sheet import Entry, SupplySheet, Unit

    supply = {"data": {"complexes": [], "unresolvedFields": []}, "notApplicable": [], "evidence": []}
    sheet = SupplySheet([Unit("인천석남", "26A", {}, [Entry("대학생", {"applicationCondition": None})])])
    notice = {"data": {"announcement": {}, "receptionPlaces": [], "complexes": [], "schedules": [], "unresolvedFields": []},
              "notApplicable": [], "evidence": []}

    tree, _ = merge.merge(supply, sheet, notice, extracted)

    emitted = sheet.emit(tree["data"]["eligibility"])
    assert [target["applicationCondition"] for target in emitted["targets"]] == ["졸업·중퇴 2년 이내 취업준비생"]
    assert tree["data"]["eligibility"]["targets"][0]["supplyTargets"] == ["대학생"]
    assert tree["data"]["eligibility"]["targets"][0]["supplyTargetKeys"] == ["t0"]
    assert [(item["path"], item["page"]) for item in emitted["evidence"]] == [("targets[0].applicationCondition", 11)]


def test_closed_lists_in_the_prompt_match_the_code():
    """지시문과 코드의 닫힌 목록이 다르면 한쪽 값이 조용히 OTHER(목록)나 빈 값으로 바뀌므로 같아야 한다."""
    prompt = (files("ai_worker") / "prompts" / "announcement-pdf-eligibility.txt").read_text(encoding="utf-8")

    written = set(re.findall(r"\b[A-Z][A-Z_]{2,}\b", prompt)) - {"JSON"}

    assert written == (eligibility.KINDS | eligibility.SCOPES | eligibility.INCOME_STANDARDS
                       | set(eligibility.FAMILY_TYPES) | eligibility.ADJUSTMENTS)


@pytest.mark.parametrize("months, page, verified", [
    (18, "인천광역시에 1년 6개월 이상 계속 거주", True),
    (18, "1순위 인천광역시 거주자 2년 이상", False),
    # 쪽 글의 맨 숫자('1순위')나 합친 표기의 일부('1년 6개월'의 1년·6개월)로는 맞는 것으로 보지 않는다.
    (12, "1순위 인천광역시 거주자 2년 이상", False),
    (12, "인천광역시에 1년 6개월 이상 계속 거주", False),
    (6, "인천광역시에 1년 6개월 이상 계속 거주", False),
])
def test_residence_months_are_checked_against_units_on_the_page(months, page, verified):
    """거주기간은 단위가 붙은 형태(1년 6개월)만 원문과 맞는 것으로 본다. 맞지 않으면 개월과 지역을 함께 비우고 숫자 확인 필요로 알린다
    (지역만 남기면 서버가 '지역 거주'만 판정해 넓어진다)."""
    result = _normalize([{"kind": "RESIDENCE", "regions": ["인천광역시"], "months": months, "text": "인천광역시"}], pages=[page])

    [residence] = _common(result)
    expected = (["인천광역시"], months) if verified else ([], None)
    assert (residence["regions"], residence["minimumMonths"]) == expected
    assert bool(_unverified(result)) is not verified


def test_residence_months_that_are_not_a_number_clear_the_regions_too():
    """개월만 비우고 지역을 남기면 서버가 '지역 거주'만 판정해 넓어진다."""
    [residence] = _common(_normalize(
        [{"kind": "RESIDENCE", "regions": ["인천광역시"], "months": "24", "text": "인천광역시"}], pages=["인천광역시 2년 이상 거주"]))

    assert (residence["regions"], residence["minimumMonths"]) == ([], None)


_ZONES = """주민등록표등본상 거주하고 있
는 모집권역에 한하여 신청 가능
* 모집권역 구분  : ❶서울·인천·경기 ❷대전·세종·충남 ❸충북 ❹광주·전남·제주 ❺ 전북
❻ 대구·경북 ❼ 부산·울산·경남 ❽ 강원
☞ 거주지 모집권역 이외 지역에 신청하는 경우 무효 처리"""
_EVERY_REGION = "서울 인천 경기 대전 세종 충남 충북 광주 전남 제주 전북 대구 경북 부산 울산 경남 강원".split()


@pytest.mark.parametrize(("title", "regions"), [
    ("경남지역본부 든든전세주택 입주자 모집공고(비분양전환형)", ["부산", "울산", "경남"]),
    ("LH 경기남부지역본부 든든전세주택 입주자 모집공고", ["서울", "인천", "경기"]),
    # 권역을 하나로 정하지 못하면 전국 목록을 남기지 않고 판정하지 않는다.
    ("든든전세주택 입주자 모집공고", []),
    ("충북지역본부·강원지역본부 든든전세주택 입주자 모집공고", []),
])
@pytest.mark.parametrize("text", ["거주하고 있 는 모집권역에 한하여 신청 가능", "주민등록표등본상 거주"])
def test_a_notice_open_to_its_recruit_zone_does_not_accept_residents_of_the_whole_country(title, regions, text):
    # 경남 든든전세: 모델이 권역 목록의 17개 시·도를 모두 옮겨 전국 누구나 거주 요건을 충족했다.
    result = _normalize([{"kind": "RESIDENCE", "regions": _EVERY_REGION, "text": text}], pages=[title + "\n" + _ZONES])

    [residence] = _common(result)
    assert residence["regions"] == regions
    assert [warning for warning in result.warnings if "권역" in warning]


# '경기도 광주시'에는 다른 권역의 지역 이름(광주)도 들어 있다.
@pytest.mark.parametrize("region", ["창원시", "경기도 광주시"])
def test_a_narrower_residence_requirement_beside_the_recruit_zones_is_kept(region):
    page = f"경남지역본부 든든전세주택 입주자 모집공고\n{_ZONES}\n{region}에 거주하는 자"

    [residence] = _common(_normalize([{"kind": "RESIDENCE", "regions": [region], "text": f"{region}에 거주하는 자"}], pages=[page]))

    assert residence["regions"] == [region]


def test_extra_percent_without_a_unit_on_the_page_and_an_amount_inside_eok_are_not_accepted():
    """쪽 글에 단위 없는 숫자(120세대)만 있으면 가구원 수별 비율로 인정하지 않고, '3억 3,700만원' 안의 '3,700만원'도 맞추지 않는다.
    맞지 않은 숫자는 비우고 숫자 확인 필요로 알린다."""
    result = _normalize([
        {"kind": "INCOME", "scope": "HOUSEHOLD", "standard": "URBAN_WORKER_MONTHLY_INCOME", "year": "전년도",
         "percent": 100, "extraBySize": [{"size": 1, "extra": 20}], "text": "월평균소득의 100퍼센트 이하"},
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "3,700만원", "text": "총자산 3억 3,700만원 이하"},
    ], pages=["월평균소득의 100퍼센트 이하 총자산 3억 3,700만원 이하 1순위 120세대 공급"])

    income, assets = _common(result)
    assert (income["percent"], income["householdSizeExtraPercent"]) == (None, [])
    assert assets["maximumKrw"] is None
    reasons = " ".join(_unverified(result))
    assert "원문 쪽에 없는 가구원 수별 소득 비율(1인 120%)" in reasons and "문구에 없는 금액(3,700만원)" in reasons


def test_household_size_extras_written_as_added_points_on_another_eligibility_page_are_accepted():
    """통합공공임대는 요건 문장에 '1~2인 가구는 우대비율을 가산'이라고만 적고 가산값('세대원수 우대비율 : 1인 20%p, 2인 10%p')은
    기준표 쪽에 적는다. 최종 비율(120%)이 요건 쪽에 없어도 '가구원 수 + 가산값' 짝이 신청자격 쪽 어디든 있으면 인정한다.
    출산자녀 가산('2인 이상 20%p, 1인 10%p')은 가구원 수 가산이 아니므로 그 숫자로는 인정하지 않는다."""
    income = {"kind": "INCOME", "scope": "HOUSEHOLD", "standard": "STANDARD_MEDIAN_INCOME", "year": "2026년", "percent": 100,
              "text": "월평균소득이 기준 중위소득의 100퍼센트(1~2인 가구 및 출산가구의 경우에는 우대비율을 가산) 이하인 사람", "page": 2}
    criteria = "① 세대원수 우대비율 : 1인 20%p, 2인 10%p 가산\n② 출산자녀수 우대비율 : 2인 이상 20%p, 1인 10%p 가산"

    result = _normalize([
        {**income, "extraBySize": [{"size": 1, "extra": 20}, {"size": 2, "extra": 10}]},
        {**income, "extraBySize": [{"size": 1, "extra": 10}, {"size": 2, "extra": 20}]},
        # 출산자녀 줄의 '1인 10%p'만 옮겨도 가구원 1인 가산으로 인정하지 않는다.
        {**income, "extraBySize": [{"size": 1, "extra": 10}]},
        {**income, "extraBySize": [{"size": 1, "extra": 20}]},
    ], pages=[criteria, income["text"]])

    by_size, by_children, child_only, per_person = _common(result)
    assert (by_size["percent"], by_size["householdSizeExtraPercent"]) == (
        100, [{"householdSize": 1, "percent": 20}, {"householdSize": 2, "percent": 10}])
    assert per_person["householdSizeExtraPercent"] == [{"householdSize": 1, "percent": 20}]
    # 출산자녀 줄의 숫자로 옮긴 가산은 맞는 것으로 보지 않는다. 숫자를 비우고 숫자 확인 필요로 알린다.
    assert (child_only["percent"], child_only["householdSizeExtraPercent"]) == (None, [])
    assert (by_children["percent"], by_children["householdSizeExtraPercent"]) == (None, [])
    reasons = " ".join(_unverified(result))
    assert "(1인 110%)" in reasons and "(2인 120%)" in reasons and "(2인 110%)" not in reasons


def test_household_size_extra_written_with_the_word_household_is_accepted_without_a_label():
    """'가구원수별 가산비율 : 1인 가구 20%p'처럼 짝 안에 '가구'가 적힌 표기도 가구원 수 가산이다."""
    [income] = _common(_normalize([
        {"kind": "INCOME", "scope": "HOUSEHOLD", "year": "전년도", "percent": 70, "extraBySize": [{"size": 1, "extra": 20}],
         "text": "월평균소득의 70% 이하", "page": 2},
    ], pages=["가산비율 : 1인 가구 20%p, 2인 가구 10%p", "월평균소득의 70% 이하"]))

    assert income["householdSizeExtraPercent"] == [{"householdSize": 1, "percent": 20}]


@pytest.mark.parametrize("written", [
    # SH 178번: '%p' 없이 두 짝을 이어 적고 '가산'을 끝에 한 번만 적는다. 이를 못 읽어 1·2인 가산이 맞는데도 소득 기준이 목록에 남았다.
    "※ 가구당 월평균 소득기준은 1인 가구 20%, 2인 가구 10% 가산하여 적용",
    # LH 장기임대와 SH 175·180번
    "가구원 수 가산항목 및 비율 : 1인 가구 20% 가산, 2인 가구 10% 가산", "· 1인 가구 : 20%p 가산 · 2인 가구 : 10%p 가산",
    # 조사를 붙인 SH 176·263번
    "기준금액에 1인 가구는 20%p 가산, 2인가구는 10%p 가산한 금액임", "가구원수별 기준금액에 1인은 20% 가산, 2인은 10% 가산한 금액임",
    # 자녀 가산 바로 뒤에 이어 적은 가구원 수 가산
    "출산자녀 1인 10% 가산, 1인 가구 20% 가산, 2인 가구 10% 가산",
])
def test_household_size_extras_written_without_the_point_sign_are_accepted(written):
    result = _normalize([
        {"kind": "INCOME", "scope": "HOUSEHOLD", "year": "전년도", "percent": 50,
         "extraBySize": [{"size": 1, "extra": 20}, {"size": 2, "extra": 10}], "text": "월평균소득 50%이하"},
    ], pages=["월평균소득 50%이하\n" + written])

    [income] = _common(result)
    assert (income["percent"], income["householdSizeExtraPercent"]) == (
        50, [{"householdSize": 1, "percent": 20}, {"householdSize": 2, "percent": 10}])
    assert _unverified(result) == []


@pytest.mark.parametrize("written", [
    "1인 가구 20%, 2인 가구 10% 공급",  # 가산이라고 적지 않은 비율
    "출산자녀 2인 이상 20% 가산, 출산자녀 1인 20% 가산",  # 출산자녀 수 가산
    "출산자녀 1인 가구 20% 가산, 2인 이상 가구 30% 가산", "출생자녀 2인 가구 10%, 1인 가구 20% 가산",  # '가구'를 붙인 출산자녀 수 가산
    "출산자녀(태아 포함) 1인 가구 20% 가산", "출산자녀 수에 따라 1인 가구 20% 가산",
])
def test_percents_that_are_not_household_size_extras_are_not_accepted_without_the_point_sign(written):
    result = _normalize([
        {"kind": "INCOME", "scope": "HOUSEHOLD", "year": "전년도", "percent": 50, "extraBySize": [{"size": 1, "extra": 20}],
         "text": "월평균소득 50%이하"},
    ], pages=["월평균소득 50%이하\n" + written])

    assert _common(result)[0]["percent"] is None
    assert "원문 쪽에 없는 가구원 수별 소득 비율(1인 70%)" in _unverified(result)[0]


def test_final_percent_moved_into_the_extra_field_is_not_accepted_even_next_to_the_word_extra():
    """모델이 가산 뒤 최종 비율(90%)을 가산값 칸에 옮기면 1인 가구가 70%+90%로 판정된다. 최종 비율은 기본 비율보다 작을 수 없으므로,
    기본 비율 이상인 값은 가산값으로 보지 않는다."""
    result = _normalize([
        {"kind": "INCOME", "scope": "HOUSEHOLD", "year": "전년도", "percent": 70,
         "extraBySize": [{"size": 1, "extra": 90}, {"size": 2, "extra": 80}], "text": "월평균소득 70% 이하"},
    ], pages=["월평균소득 70% 이하\n1인 가구 90%, 2인 가구 80% 가산 적용"])

    assert _common(result)[0]["percent"] is None
    assert "원문 쪽에 없는 가구원 수별 소득 비율(1인 160%)" in _unverified(result)[0]


def test_amount_written_with_korean_thousands_and_hundreds_is_checked_by_value():
    """'2억4천5백만원'은 값으로 대조한다. 모델이 앞자리를 빠뜨려 '4천5백만원'으로 옮기면 더 큰 금액의 일부라 받지 않는다."""
    page = "총 자산기준 2억4천5백만원 이하\n자동차가액기준 4,542만원 이하"
    result = _normalize([
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "24,500만원", "text": "총 자산기준 2억4천5백만원 이하"},
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "4천5백만원", "text": "총 자산기준 4천5백만원 이하"},
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "5백만원", "text": "총 자산기준 2억4천5백만원 이하"},
    ], pages=[page])

    assert [asset["maximumKrw"] for asset in _common(result)] == [245_000_000, None, None]


def test_base_percent_taken_from_percents_by_size_must_be_in_the_requirement_text():
    """기본 비율은 주 숫자라 요건 문구 안에 있어야 한다. 같은 쪽의 다른 대상 비율(100%)로 맞춰지면 70% 대상이 100%로 판정될 수 있어
    숫자 확인 필요로 알린다."""
    result = _normalize([
        {"kind": "INCOME", "scope": "HOUSEHOLD", "year": "전년도", "text": "가구원수별 가구당 월평균소득 기준 이하",
         "percentBySize": [{"size": 1, "percent": 120}, {"size": 2, "percent": 110}, {"size": 3, "percent": 100}]},
    ], pages=["가구원수별 가구당 월평균소득 기준 이하\n청년: 100% 이하 (1인 120%, 2인 110%)\n고령자: 70% (1인 90%, 2인 80%)"])

    [income] = _common(result)
    assert income["percent"] is None
    assert "문구에 없는 숫자(100)" in " ".join(_unverified(result))


def test_asset_and_car_amounts_written_on_one_line_are_not_swapped():
    """통합공공임대는 '총자산 …원 및 자동차 …원 이하' 한 줄이 두 요건의 문구다. 금액이 둘이면 그 요건의 낱말 바로 뒤 금액만 맞는 것으로 본다.
    뒤바뀐 금액은 비우고 숫자 확인 필요로 알린다."""
    text = "자산기준 : 총자산 34,500만원 및 자동차 4,563만원 이하"

    result = _normalize([
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "34,500만원", "text": text},
        {"kind": "CAR_VALUE", "scope": "HOUSEHOLD", "amount": "4,563만원", "text": text},
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "4,563만원", "text": text},
        {"kind": "CAR_VALUE", "scope": "HOUSEHOLD", "amount": "34,500만원", "text": text},
    ])

    assets, car, swapped_assets, swapped_car = _common(result)
    assert (assets["maximumKrw"], car["maximumKrw"]) == (345_000_000, 45_630_000)
    assert (swapped_assets["maximumKrw"], swapped_car["maximumKrw"]) == (None, None)
    reasons = " ".join(_unverified(result))
    assert reasons.count("이 요건의 금액인지 확인하지 못한 금액") == 2
    assert "금액(4,563만원)" in reasons and "금액(34,500만원)" in reasons


# GH 국민임대 자산표. 워커는 근거 쪽 글을 PDF 원문 순서 글과 읽는 순서 글(표는 줄마다 탭) 두 벌로 이어 붙여 대조한다.
_UNIT_HEADER_TABLE = ("구 분\n총자산가액(만원)\n자동차가액(만원)\n기 본\n34,500 이하\n4,542 이하\n"
                      "1명(110%)\n37,900 이하\n1명(110%)\n4,996 이하")
_UNIT_HEADER_TABLE_LINES = ("구 분\t총자산가액(만원)\t자동차가액(만원)\n기 본\t34,500 이하\t4,542 이하\n"
                            "1명(110%)\t37,900 이하\t1명(110%)\t4,996 이하")
# 값을 열 차례로 늘어놓은 글. 머리글 다음 값들의 차례가 열의 차례가 아니다.
_UNIT_HEADER_TABLE_BY_COLUMN = ("구 분\n기 본\n1명(110%)\n총자산가액(만원)\n자동차가액(만원)\n"
                                "34,500 이하\n37,900 이하\n4,542 이하\n4,996 이하")


@pytest.mark.parametrize("page", [
    _UNIT_HEADER_TABLE,
    _UNIT_HEADER_TABLE + "\n" + _UNIT_HEADER_TABLE_LINES,
    # 표 앞 문장에 같은 머리글 낱말이 있어도 열의 자리가 밀리지 않는다.
    "※ 자동차가액(만원)은 차량기준가액으로 산정합니다.\n" + _UNIT_HEADER_TABLE,
    # 원문 순서 글이 값을 열 차례로 늘어놓아도 읽는 순서 글의 표로 읽고, 열 차례 글의 다른 줄 값은 받지 않는다.
    _UNIT_HEADER_TABLE_BY_COLUMN + "\n" + _UNIT_HEADER_TABLE_LINES,
])
def test_amounts_whose_unit_is_only_in_the_table_header_are_read_by_their_column(page):
    """GH 국민임대 자산표는 단위를 머리글('총자산가액(만원)')에만 적고 칸에는 '34,500 이하'만 적는다. 모델은 칸의 숫자만 답하거나
    머리글 단위를 붙여 답한다. 머리글 줄 바로 아래 값들에서 그 요건 머리글과 같은 자리의 숫자만 머리글 단위로 읽는다.
    열이 뒤바뀐 금액, 가산 줄의 금액, 머리글과 다른 단위를 붙인 금액은 비운다."""
    text = "기 본 34,500 이하 4,542 이하"
    bonus = "1명(110%) 37,900 이하"

    result = _normalize([
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "34,500", "text": text},
        {"kind": "CAR_VALUE", "scope": "HOUSEHOLD", "amount": "4,542 이하", "text": text},
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "34,500만원", "text": text},
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "4,542", "text": text},
        {"kind": "CAR_VALUE", "scope": "HOUSEHOLD", "amount": "34,500", "text": text},
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "37,900", "text": bonus},
        {"kind": "CAR_VALUE", "scope": "HOUSEHOLD", "amount": "37,900", "text": bonus},
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "34,500원", "text": text},
    ], pages=[page])

    assets, car, with_unit, *rejected = _common(result)
    assert (assets["maximumKrw"], car["maximumKrw"], with_unit["maximumKrw"]) == (345_000_000, 45_420_000, 345_000_000)
    assert [requirement["maximumKrw"] for requirement in rejected] == [None] * 5
    assert sum("원 단위로 읽지 못한 금액 표기" in warning for warning in result.warnings) == 4
    assert any("문구에 없는 금액(34,500원)" in warning for warning in _unverified(result))


def test_header_units_are_not_used_when_the_values_cannot_be_placed_under_their_headers():
    """값을 열 차례로 늘어놓은 글만 있으면 머리글 다음 값이 어느 열인지 알 수 없다. 다른 금액 열('금융자산(만원)')은 열로 세되
    그 값은 총자산으로 읽지 않는다."""
    by_column = _normalize([
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "34,500", "text": "34,500 이하"},
        {"kind": "CAR_VALUE", "scope": "HOUSEHOLD", "amount": "37,900", "text": "37,900 이하"},
    ], pages=[_UNIT_HEADER_TABLE_BY_COLUMN])
    text = "기 본 34,500 이하 21,550 이하 4,542 이하"
    other_column = _normalize([
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "21,550", "text": text},
        {"kind": "CAR_VALUE", "scope": "HOUSEHOLD", "amount": "4,542", "text": text},
    ], pages=["구 분\t총자산가액(만원)\t금융자산(만원)\t자동차가액(만원)\n기 본\t34,500 이하\t21,550 이하\t4,542 이하"])

    text = "기 본 34,500 이하 4,542 이하"
    # 머리글 사이에 각주표가 끼거나 한 머리글에만 단위가 있으면 머리글 줄이 온전하지 않아, 첫 값이 뒤 머리글의 값으로 읽히면 안 된다.
    broken_rows = [_normalize([
        {"kind": "CAR_VALUE", "scope": "HOUSEHOLD", "amount": "34,500", "text": text},
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "34,500", "text": text},
    ], pages=[header + "\n기 본\t34,500 이하\t4,542 이하"]) for header in (
        "구 분\t총자산가액(만원)*\t자동차가액(만원)", "구 분\t총자산가액\t자동차가액(만원)")]

    assert [requirement["maximumKrw"] for requirement in _common(by_column)] == [None, None]
    assert [requirement["maximumKrw"] for requirement in _common(other_column)] == [None, 45_420_000]
    assert [[requirement["maximumKrw"] for requirement in _common(result)] for result in broken_rows] == [[None, None]] * 2


def test_a_bare_amount_without_a_unit_header_on_the_page_stays_unread():
    """머리글에 단위가 없는 쪽의 숫자만 적힌 금액은 단위를 짐작하지 않는다."""
    text = "총자산가액 34,500 이하"

    result = _normalize([{"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "34,500", "text": text}], pages=[text])

    assert _common(result)[0]["maximumKrw"] is None
    assert any("원 단위로 읽지 못한 금액 표기(34,500)" in warning for warning in result.warnings)


def test_assets_written_in_millions_on_the_national_rental_form_become_a_checked_limit():
    """국민임대 표준 양식의 '( 345 )백만원'은 값으로 대조해 원문과 맞는 금액이다. 경고 없이 판정 기준이 된다."""
    text = "세대구성원 전원이 보유하고 있는 총자산가액 합산기준 ( 345 )백만원 이하"
    result = _normalize([{"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "345백만원", "text": text}], pages=[text])

    [assets] = _common(result)
    assert assets["maximumKrw"] == 345_000_000
    assert result.warnings == []


def test_amount_cut_out_of_a_larger_amount_on_the_page_needs_a_number_check():
    """모델이 '3억 3,700만원'을 '3,700만원'으로 줄여 옮기면 낱말은 쪽에 있어도 그 금액은 원문에 없다. 비우고 숫자 확인 필요로 알린다."""
    result = _normalize([
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "3,700만원", "text": "총자산 3,700만원 이하"},
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "3억 3,700만원", "text": "총자산 3억 3,700만원 이하"},
        {"kind": "CAR_VALUE", "scope": "HOUSEHOLD", "amount": "4,542만원", "text": "자동차가액 ( 4,542 )만원 이하"},
    ], pages=["총자산 3억\n3,700만원 이하 자동차가액 ( 4,542 )만원 이하"])

    cut, whole, blank_form = _common(result)
    assert (cut["maximumKrw"], whole["maximumKrw"], blank_form["maximumKrw"]) == (None, 337_000_000, 45_420_000)
    assert _unverified(result) == [
        "신청자격 요건 '총자산 3,700만원 이하'(자산): 숫자 확인 필요. 모델이 적은 문구와 원문 p.11 글에 대조했지만 이 숫자가 맞는지 확정하지 못해 판정하지 않고 목록으로 남깁니다"
        "(원문 쪽에서 더 큰 금액의 일부인 금액(3,700만원))."]


def test_an_option_not_found_on_the_page_turns_the_whole_choice_into_a_direct_check():
    """서버는 ANY_OF의 선택 요건마다 근거를 보지 않는다. 원문에 없는 선택 요건을 kind 그대로 두면 그 선택으로 자동 판정된다.
    서버가 조건으로 바꾸지 못하는 OTHER로 두어 ANY_OF 전체가 판정하지 않는 목록이 되게 한다."""
    [choice] = _common(_normalize([
        {"kind": "ANY_OF", "options": ["r2", "r3"], "text": "다음의 어느 하나에 해당하는 사람"},
        {"kind": "MARRIAGE_PERIOD", "maximum": 7, "text": "혼인기간이 7년 이내인 사람"},
        {"kind": "UNIVERSITY_STUDENT", "text": "대학에 재학 중인 사람"},
    ], pages=["다음의 어느 하나에 해당하는 사람\n혼인기간이 7년 이내인 사람"]))

    assert [option["kind"] for option in choice["options"]] == ["MARRIAGE_PERIOD", "OTHER"]


def test_only_requirements_shared_by_every_unnamed_route_are_announcement_wide():
    """이름 없는 경로가 둘 이상이면 경로를 나눌 수 없어 뺀다. 그때 경로마다 다른 요건(19~39세, 65세 이상)을 공고 전체 요건으로
    합치면 아무도 충족하지 못한다. 모든 경로가 가리킨 요건만 남기고, 뺀 요건이 있으면 공통 요건만으로 충족되지 않게
    판단 보류 요건(UNRESOLVED)을 둔다. 서버는 세세한 요건(OTHER)과 달리 이 요건을 판정을 막는 직접 확인으로 둔다."""
    result = _normalize(
        [{"kind": "AGE", "scope": "APPLICANT", "minimum": 19, "maximum": 39, "text": "만 19세 이상 39세 이하"},
         {"kind": "AGE", "scope": "APPLICANT", "minimum": 65, "text": "만 65세 이상"},
         {"kind": "NO_HOUSE", "scope": "HOUSEHOLD", "text": "무주택세대구성원"}],
        routes=[{"requires": ["r1", "r3"]}, {"requires": ["r2", "r3"]}],
        qualifications=[{"id": "q1", "name": "수급자", "text": "생계급여 수급자"}])

    assert [item["kind"] for item in _common(result)] == ["NO_HOUSE", "UNRESOLVED"]
    assert _common(result)[1]["asWritten"] == "신청 대상마다 다른 요건이 있습니다. 공고문에서 신청자격을 확인해 주세요."
    assert result.data["common"]["qualifications"] == [] and result.data["targets"] == []

    same = _normalize([{"kind": "NO_HOUSE", "scope": "HOUSEHOLD", "text": "무주택세대구성원"}],
                      routes=[{"requires": ["r1"]}, {"requires": ["r1"]}])
    # 경로마다 다른 요건이 없으면 직접 확인을 더하지 않는다.
    assert [item["kind"] for item in _common(same)] == ["NO_HOUSE"]
    assert "신청자격: 이름이 없는 신청 경로 2개를 뺐습니다." in result.warnings


def test_words_ending_in_won_are_not_amounts_and_minor_is_not_adult():
    """'세대구성원', '전원'의 '원'은 금액이 아니다. '미성년'은 성년(19세)이 아니라 숫자 없는 나이라 원문과 맞는 것으로 보지 않는다."""
    result = _normalize([
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "34,500만원", "text": "총자산 가액이 세대구성원 전원 합산 34,500만원 이하"},
        {"kind": "AGE", "scope": "APPLICANT", "minimum": 19, "text": "미성년 자녀"},
    ])

    assets, minor = _common(result)
    assert assets["maximumKrw"] == 345_000_000
    assert minor["minimum"] is None
    assert len(result.warnings) == 1 and "미성년 자녀" in _unverified(result)[0]


def test_any_of_with_an_option_missing_from_the_reply_becomes_a_direct_check():
    """선택 요건 하나가 응답에 없으면 남은 선택지만으로 판정하지 않게 OTHER 선택 요건으로 채운다(서버가 ANY_OF 전체를 직접 확인으로 둔다)."""
    result = _normalize([
        {"kind": "ANY_OF", "text": "다음 중 하나", "options": ["r2", "r9"]},
        {"kind": "MARRIAGE_PERIOD", "maximum": 7, "text": "혼인기간이 7년 이내일 것"},
    ])

    assert [option["kind"] for option in _common(result)[0]["options"]] == ["MARRIAGE_PERIOD", "OTHER"]
    assert "신청자격: 선택 요건(r9)이 응답에 없어 목록으로 남겼습니다." in result.warnings


def test_household_size_extra_written_in_an_income_table_header_is_accepted():
    """장기전세 소득 기준표는 가구원 수 가산을 머리글에 '1인가구(20%p↑)'처럼 괄호로 적는다(탑석센트럴자이 실측: 70%+20%p를
    원문에 없는 90%로 보고 숫자 확인 필요를 냈다)."""
    result = _normalize([
        {"kind": "INCOME", "scope": "HOUSEHOLD", "year": "전년도", "percent": 70,
         "extraBySize": [{"size": 1, "extra": 20}, {"size": 2, "extra": 10}], "text": "월평균소득 70% 이하까지 신청가능", "page": 1},
    ], pages=["월평균소득 70% 이하까지 신청가능\n가구원수 월평균소득기준 (70%)\n1인가구(20%p↑) 3,432,027원 이하\n2인가구(10%p↑) 4,693,016원 이하"])

    assert _common(result)[0]["householdSizeExtraPercent"] == [
        {"householdSize": 1, "percent": 20}, {"householdSize": 2, "percent": 10}]
    assert _unverified(result) == []


_SAMCHEOK_INCOME_TEXT = "2025년도 도시근로자 가구원수별 가구당 월평균 소득(원) 가구원수 70% 80% 90%"
_SAMCHEOK_INCOME_PAGE = (
    "소득 가구원수 2025년도 도시근로자 가구원수별 가구당 월평균 소득(원) 70% 80% 90% 참고사항\n"
    "1인 2,669,354 3,050,690 3,432,027\n2인 4,106,389 4,693,016 5,279,643\n3인 5,717,900 6,534,743 7,351,586\n"
    "• 소득기준 가산\n - 가구원 수 가산항목 및 비율 : 1인 가구 20%p 가산, 2인 가구 10%p 가산\n"
    " - 출산자녀 수 가산항목 및 비율 : 출산자녀 2인 이상 20%p 가산, 출산자녀 1인 10%p 가산\n")


def _samcheok_income(percent, page=_SAMCHEOK_INCOME_PAGE, text=_SAMCHEOK_INCOME_TEXT, **rest):
    """삼척·정선 국민임대 상시모집의 소득 요건을 모델이 옮긴 모양. 기준표 머리글이 요건 문구이고 가산은 표 아래에 적혀 있다."""
    return _normalize([{"kind": "INCOME", "scope": "HOUSEHOLD", "standard": "URBAN_WORKER_MONTHLY_INCOME", "year": "2025년도",
                        "percent": percent, "extraBySize": [{"size": 1, "extra": 20}, {"size": 2, "extra": 10}], "text": text,
                        **rest}], pages=[page])


def test_base_percent_taken_from_the_largest_column_of_an_income_table_header_becomes_the_lowest_column():
    """삼척·정선 국민임대 실측: Haiku가 머리글 '70% 80% 90%'에서 기본 비율을 90%로 옮기고 1인 20%p·2인 10%p 가산을 붙였다.
    그대로 두면 1인 가구가 110%까지 충족으로 나온다. 90%는 문구에 있는 숫자라 숫자 대조로는 걸러지지 않으므로, 머리글의 비율이
    '70%와 거기에 가구원 수 가산을 더한 비율'뿐인 것을 근거로 기본을 70%로 바로잡고 그렇게 했다고 알린다."""
    result = _samcheok_income(90)

    [income] = _common(result)
    assert (income["percent"], income["householdSizeExtraPercent"]) == (
        70, [{"householdSize": 1, "percent": 20}, {"householdSize": 2, "percent": 10}])
    assert _unverified(result) == []
    assert any("기본 소득 비율을 90%로 옮겼지만" in warning and "70%로 바로잡았습니다" in warning for warning in result.warnings)


def test_base_percent_already_the_lowest_column_of_an_income_table_header_is_kept_without_a_warning():
    result = _samcheok_income(70)

    assert _common(result)[0]["percent"] == 70
    assert not any("바로잡았습니다" in warning for warning in result.warnings)


@pytest.mark.parametrize("page, text, percent", [
    # 가구원 수 가산이 원문에 없다(출산자녀 가산뿐). 머리글의 세 비율이 가구원 수별 비율이라는 근거가 없다.
    (_SAMCHEOK_INCOME_PAGE.replace(" - 가구원 수 가산항목 및 비율 : 1인 가구 20%p 가산, 2인 가구 10%p 가산\n", ""), _SAMCHEOK_INCOME_TEXT, None),
    # 문구에 가산으로 설명되지 않는 비율(100%)이 더 있다. 머리글이 기본과 가산 뒤 비율만으로 이루어지지 않았다.
    (_SAMCHEOK_INCOME_PAGE.replace("70% 80% 90%", "70% 80% 90% 100%"), _SAMCHEOK_INCOME_TEXT + " 100%", 90),
])
def test_base_percent_is_not_moved_when_the_listed_percents_are_not_explained_by_household_size_extras(page, text, percent):
    """바로잡는 근거가 모자라면 모델이 옮긴 기본 비율(90%)을 70%로 바꾸지 않는다. 가산 뒤 비율(110%·100%)이 원문과 맞는지는
    앞선 숫자 대조가 그대로 가려, 가구원 수 가산이 원문에 없으면 숫자를 비우고 숫자 확인 필요로 알린다."""
    result = _samcheok_income(90, page=page, text=text)

    [income] = _common(result)
    assert income["percent"] == percent
    assert bool(_unverified(result)) == (percent is None)
    assert not any("바로잡았습니다" in warning for warning in result.warnings)


def test_zero_household_size_extra_does_not_stop_the_base_percent_from_becoming_the_lowest_column():
    """모델이 3인 가구 가산 0을 함께 내도(기본 비율과 같아 뜻이 없는 항목) 머리글 보정은 그대로 한다."""
    result = _samcheok_income(90, extraBySize=[{"size": 1, "extra": 20}, {"size": 2, "extra": 10}, {"size": 3, "extra": 0}])

    [income] = _common(result)
    assert (income["percent"], income["householdSizeExtraPercent"]) == (
        70, [{"householdSize": 1, "percent": 20}, {"householdSize": 2, "percent": 10}])


def test_two_income_limits_that_differ_by_the_only_household_size_extra_are_not_read_as_a_base_and_its_extra():
    """국민임대는 '70% 이하, 전용 50㎡ 미만은 50% 이하 우선공급'처럼 서로 다른 두 기준을 한 문장에 적는다. 모델이 1인 가구
    가산(20%p) 하나만 옮기면 두 비율이 가산값만큼 떨어져 있을 뿐인데, 이를 '기본 50% + 가산'으로 읽으면 3인 이상 가구가 50%로
    판정돼 받을 수 있는 사람이 미충족이 된다. 가산값이 하나뿐이면 기본 비율을 바꾸지 않는다."""
    result = _normalize([
        {"kind": "INCOME", "scope": "HOUSEHOLD", "standard": "URBAN_WORKER_MONTHLY_INCOME", "year": "2025년도", "percent": 70,
         "extraBySize": [{"size": 1, "extra": 20}],
         "text": "월평균소득의 70% 이하인 사람(전용면적 50㎡ 미만은 50% 이하인 사람에게 우선공급)"},
    ], pages=["월평균소득의 70% 이하인 사람(전용면적 50㎡ 미만은 50% 이하인 사람에게 우선공급)\n"
              "가구원 수 가산항목 및 비율 : 1인 가구 20%p 가산"])

    [income] = _common(result)
    assert (income["percent"], income["householdSizeExtraPercent"]) == (70, [{"householdSize": 1, "percent": 20}])
    assert not any("바로잡았습니다" in warning for warning in result.warnings)


def test_base_percent_is_not_moved_when_the_model_gave_final_percents_by_household_size():
    """모델이 가구원 수별 최종 비율(percentBySize)을 냈으면 그 값은 기본 비율과 무관하게 원문과 대조한 최종값이다. 기본만 바꾸면
    가산이 다시 계산돼 달라지므로 머리글 보정을 하지 않는다."""
    result = _samcheok_income(90, percentBySize=[{"size": 1, "percent": 90}])

    assert _common(result)[0]["percent"] == 90
    assert not any("바로잡았습니다" in warning for warning in result.warnings)


_WANJU_INCOME_TEXT = ("해당 세대의(주택공급신청자가 세대원인 경우 주택공급신청자 본인 기준) 월평균소득이 전년도 도시근로자"
                      " 가구원수별 가구당 월평균소득의 100% 이하")
_WANJU_CAR_TEXT = "총자산요건 배제 (단, 해당세대가 보유하고 있는 총 자산 중 자동차가액은 4,542만원 이하 일 것)"
_WANJU_YOUTH_PAGE = (
    "② 혼인 중이 아닐 것\n"
    "③ 소득요건 배제\n"
    "[일반요건 : 해당 세대의(주택공급신청자가 세대원인 경우 주택공급신청자 본인 기준) 월평균소득이 전년도 도시근로자\n"
    "가구원수별 가구당 월평균소득의 100% 이하(단, 가구원수가 1인인 경우에는 120%, 2인인 경우에는 110% 이하일 것)]\n"
    "[표 1]\n세대주인 청년 (세대기준)\t1인\t4,576,036원 이하\t120%\t소득요건 배제\n"
    "④ 총자산요건 배제 (단, 해당세대가 보유하고 있는 총 자산 중 자동차가액은 4,542만원 이하 일 것)\n"
    "(일반요건: 해당세대가 보유하고 있는 총 자산가액 합산기준이 25,100만원 이하이고, 총 자산 중 자동차가액이 4,542만원 이하 일 것)\n"
    "⑤ 본인 입주 전까지 주택청약종합저축(청약저축 포함) 가입사실을 증명할 수 있을 것\n")


def _general_income(text=_WANJU_INCOME_TEXT):
    return {"kind": "INCOME", "scope": "HOUSEHOLD", "standard": "URBAN_WORKER_MONTHLY_INCOME", "year": "전년도", "percent": 100,
            "text": text}


def _waived_warnings(result):
    return [warning for warning in result.warnings if "일반요건 문구를 옮긴" in warning]


def test_income_requirement_taken_from_the_general_rule_bracket_of_a_waived_item_is_dropped_from_its_routes():
    """완주 행복주택 실측: '③ 소득요건 배제' 아래 참고로 적힌 '[일반요건 : … 100% 이하 …]'를 모델이 소득 요건으로 옮겨 청년 계층의
    세대원 경로에 붙였다. 그대로 두면 소득요건을 배제한 모집에서 소득 100%를 넘는 신청자가 미충족으로 나온다. 문구와 숫자가 모두
    원문에 있어 숫자 대조로는 걸러지지 않으므로, 배제한 항목의 일반요건 괄호 안 문구인 것을 근거로 요건을 빼고 알린다.
    배제하지 않은 자동차가액은 남고, 요건을 뺀 경로에 판단 보류가 생기지 않는다."""
    result = _normalize([
        {"kind": "FAMILY_TYPE", "familyTypes": ["UNMARRIED"], "text": "혼인 중이 아닐 것"},
        {"kind": "CAR_VALUE", "scope": "HOUSEHOLD", "amount": "4,542만원", "text": _WANJU_CAR_TEXT},
        {**_general_income(), "scope": "APPLICANT", "percentBySize": [{"size": 1, "percent": 120}, {"size": 2, "percent": 110}]},
    ], routes=[{"name": "청년(세대주인 청년)", "supplyTarget": "청년", "requires": ["r1", "r2"]},
               {"name": "청년(세대원)", "supplyTarget": "청년", "requires": ["r1", "r2", "r3"]}], pages=[_WANJU_YOUTH_PAGE])

    family, car = _common(result)
    assert (family["kind"], car["kind"], car["maximumKrw"]) == ("FAMILY_TYPE", "CAR_VALUE", 45_420_000)
    assert [target["requirements"] for target in result.data["targets"]] == [[], []]
    assert result.warnings == ["신청자격: 이번 모집에 적용하지 않는다고 적은 기준의 일반요건 문구를 옮긴 소득 요건을 뺐습니다"
                               "('해당 세대의(주택공급신청자가 세대원인 경우 주택공급신청자 본인 기준) 월…')."]


@pytest.mark.parametrize("page, assets_text, amount", [
    (_WANJU_YOUTH_PAGE, "해당세대가 보유하고 있는 총 자산가액 합산기준이 25,100만원 이하", "25,100만원"),
    # 괄호 안에 다른 괄호가 들어 있고 배제 문장과 일반요건 괄호 사이에 단서가 여러 줄 있다(익산 행복주택 신혼부부 계층).
    ("④ 총자산요건 배제 (단, 해당세대가 보유하고 있는 총 자산 중 자동차가액은 4,542만원 이하 일 것)\n"
     "* 가산 적용 : 출산자녀 2인 이상 20% 가산(5,451만원 이하), 출산자녀 1인 10% 가산(4,996만원 이하)\n"
     "(단, 주택공급 신청자 또는 동 배우자와 같은 세대별 주민등록표에 등재되어 있는 경우에 한함, 이하 동일)\n"
     "(일반요건: 해당세대(예비신혼부부는 혼인으로 구성될 세대)가 보유하고 있는 총 자산가액 합산기준이 34,500만원\n"
     "이하이고, 총 자산 중 자동차가액이 4,542만원 이하 일 것)\n⑤ 본인 또는 배우자 중 1인이 입주 전까지 주택청약종합저축",
     "보유하고 있는 총 자산가액 합산기준이 34,500만원 이하", "34,500만원"),
])
def test_assets_requirement_in_the_general_rule_bracket_is_dropped_but_the_car_value_written_there_is_kept(page, assets_text, amount):
    """'총자산요건 배제 (단, 자동차가액은 4,542만원 이하)'는 총자산만 배제하고 자동차가액은 남긴다. 일반요건 괄호에는 둘이 함께
    적혀 있어, 모델이 자동차가액 문구를 괄호 안에서 옮겨도 자동차가액 요건은 빼지 않는다."""
    result = _normalize([
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": amount, "text": assets_text},
        {"kind": "CAR_VALUE", "scope": "HOUSEHOLD", "amount": "4,542만원", "text": "총 자산 중 자동차가액이 4,542만원 이하 일 것"},
    ], pages=[page])

    [car] = _common(result)
    assert (car["kind"], car["maximumKrw"]) == ("CAR_VALUE", 45_420_000)
    assert len(_waived_warnings(result)) == 1 and "자산 요건" in _waived_warnings(result)[0]


def test_general_rule_bracket_on_the_page_after_its_waived_item_is_still_read_as_waived():
    """익산 행복주택 청년 계층: '③ 소득요건 배제'가 쪽 끝에, '[일반요건 : …]'이 다음 쪽 머리에 있다. 쪽 글에는 같은 내용이 두 번
    (쪽 전체 글과 모델이 본 글) 들어 있어, 다음 쪽의 두 번째 괄호 앞에는 배제 문장이 아니라 그 쪽의 끝이 온다."""
    first = "② 혼인 중이 아닐 것\n③ 소득요건 배제\n- 8 -"
    second = ("[일반요건 : 해당 세대의(주택공급신청자가 세대원인 경우 주택공급신청자 본인 기준) 월평균소득이 전년도 도시근로자\n"
              "가구원수별 가구당 월평균소득의 100% 이하(단, 가구원수가 1인인 경우에는 120%, 2인인 경우에는 110% 이하일 것)]\n"
              "[표 1]\n④ 총자산요건 배제\n- 9 -")
    result = _normalize([_general_income()], pages=[f"{first}\n{first}", f"{second}\n{second}"])

    assert _common(result) == []
    assert len(_waived_warnings(result)) == 1


_GENERAL_INCOME_SENTENCE = "해당 세대의 월평균소득이 전년도 도시근로자 가구원수별 가구당 월평균소득의 100% 이하"


@pytest.mark.parametrize("page, requirement", [
    # 항목 머리가 그 기준을 배제한다고 적지 않았다. 괄호 안 문구가 이번 모집의 요건일 수 있다.
    (f"③ 소득요건\n[일반요건 : {_GENERAL_INCOME_SENTENCE}]\n④ 혼인 중이 아닐 것", _general_income(_GENERAL_INCOME_SENTENCE)),
    # 소득을 배제한 항목의 괄호다. 자산까지 배제했다는 근거가 아니다.
    ("③ 소득요건 배제\n[일반요건 : 월평균소득의 100% 이하이고 총 자산가액 합산기준이 25,100만원 이하]\n④ 혼인 중이 아닐 것",
     {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "25,100만원", "text": "총 자산가액 합산기준이 25,100만원 이하"}),
    # 같은 문구가 괄호 밖에도 요건으로 적혀 있다(소득을 배제하지 않은 다른 계층). 모델이 어느 쪽을 옮겼는지 알 수 없다.
    (f"③ 소득요건 배제\n[일반요건 : {_GENERAL_INCOME_SENTENCE}]\n■ 고령자 계층\n① {_GENERAL_INCOME_SENTENCE}",
     _general_income(_GENERAL_INCOME_SENTENCE)),
    # 일반요건 괄호가 다음 번호 항목 전에 닫히지 않았다. 어디까지가 일반요건인지 알 수 없다.
    ("④ 총자산요건 배제\n(일반요건: 해당세대가 보유하고 있는 총 자산가액 합산기준이 25,100만원 이하이고\n⑤ 혼인 중이 아닐 것",
     {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "25,100만원", "text": "총 자산가액 합산기준이 25,100만원 이하"}),
])
def test_requirement_is_kept_when_its_text_is_not_only_inside_the_general_rule_bracket_of_an_item_waiving_that_kind(page, requirement):
    """빼는 근거가 모자라면 요건을 그대로 판정에 쓴다. 뺀 요건은 판정을 넓히므로 배제가 원문으로 확인될 때만 뺀다."""
    result = _normalize([requirement], pages=[page])

    [kept] = _common(result)
    assert kept["kind"] == requirement["kind"]
    assert (kept.get("percent"), kept.get("maximumKrw")) == ((100, None) if kept["kind"] == "INCOME" else (None, 251_000_000))
    assert _waived_warnings(result) == []


def test_general_rule_requirement_that_is_an_option_of_another_requirement_is_not_dropped():
    """선택 요건(ANY_OF)의 선택지를 빼면 남은 선택지만으로 판정된다. 선택지로 쓰인 요건은 건드리지 않는다."""
    result = _normalize([
        {"kind": "ANY_OF", "text": "아래 중 하나에 해당하는 자", "options": ["r2", "r3"]},
        _general_income(_GENERAL_INCOME_SENTENCE),
        {"kind": "OTHER", "text": "소득이 있는 업무에 종사중인 자"},
    ], routes=[{"name": "청년", "supplyTarget": "청년", "requires": ["r1"]}],
        pages=[f"아래 중 하나에 해당하는 자\n소득이 있는 업무에 종사중인 자\n③ 소득요건 배제\n[일반요건 : {_GENERAL_INCOME_SENTENCE}]"])

    [any_of] = result.data["targets"][0]["requirements"]
    assert [option["kind"] for option in any_of["options"]] == ["INCOME", "OTHER"]
    assert _waived_warnings(result) == []


_TAPSEOK_INCOME_PAGE = (
    "• 자산기준 가산 - 출산자녀 수 가산 항목 및 비율 : 출산자녀 2인 이상 20% 가산, 출산자녀 1인 10% 가산\n"
    "월평균소득 70% 이하까지 신청가능\n"
    "• 2025년 도시근로자 가구원수 별 월평균 소득(‘23년 3월 28일 이후 출생한 자녀가 없는 가구)\n"
    "• 2025년 도시근로자 가구원수별 월평균 소득(‘23년 3월 28일 이후 출생한\n자녀가 있는 가구)\n")


def test_income_childbirth_bonus_missed_by_the_model_is_added_from_the_income_table_title_with_its_basis():
    """모델이 출산자녀 가산을 자산에만 달고 소득에는 빠뜨리면, 출산가구 소득 기준표 제목을 근거로 소득에도 가산을 붙이고
    어떻게 붙였는지(쪽·문구) 경고로 남긴다. 가산을 빠뜨리면 받을 수 있는 사람이 미충족으로 나온다."""
    result = _normalize([
        {"kind": "INCOME", "scope": "HOUSEHOLD", "percent": 70, "text": "월평균소득 70% 이하까지 신청가능", "page": 1},
    ], pages=[_TAPSEOK_INCOME_PAGE])

    [income] = _common(result)
    assert income["adjustments"] == [
        {"kind": "CHILDBIRTH", "asWritten": "월평균 소득(‘23년 3월 28일 이후 출생한 자녀가 있는 가구"}]
    assert any("소득 출산자녀 가산을 모델이 빠뜨려, 원문 p." in warning
               and "출생한 자녀가 있는 가구" in warning for warning in result.warnings)


def test_income_childbirth_bonus_is_not_added_from_an_asset_table_or_when_the_model_already_gave_it():
    """출산가구 표시가 소득 기준표 제목이 아니라 자산 표에만 있으면 소득 가산을 붙이지 않는다. 모델이 준 가산은 그대로 둔다."""
    asset_only = _normalize([
        {"kind": "INCOME", "scope": "HOUSEHOLD", "percent": 70, "text": "월평균소득 70% 이하", "page": 1},
    ], pages=["월평균소득 70% 이하\n총자산 ‘23년 3월 28일 이후 출생한 자녀가 있는 가구 1명 45,900만원 이하"])
    given = _normalize([
        {"kind": "INCOME", "scope": "HOUSEHOLD", "percent": 70, "text": "월평균소득 70% 이하까지 신청가능", "page": 1,
         "adjustments": [{"kind": "CHILDBIRTH", "text": "출산자녀 1인 10% 가산"}]},
    ], pages=[_TAPSEOK_INCOME_PAGE])

    assert _common(asset_only)[0]["adjustments"] == []
    assert _common(given)[0]["adjustments"] == [{"kind": "CHILDBIRTH", "asWritten": "출산자녀 1인 10% 가산"}]
    assert not any("소득 출산자녀 가산" in warning for warning in [*asset_only.warnings, *given.warnings])


def test_bonus_tier_rows_given_as_separate_requirements_become_the_base_requirements_bonus():
    """모델이 자산 가산 기준표의 줄마다 요건을 따로 내면(탑석센트럴자이 실측), 모두 함께 맞아야 하는 조건이 되어 가산 대상도
    기본 기준을 넘으면 미충족이 된다. 가산 줄은 기본 요건의 가산으로 붙이고 따로 판정하지 않으며, 그렇게 묶었다고 알린다."""
    result = _normalize([
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "41,700만원", "text": "그 밖의 경우 - 41,700만원 이하"},
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "45,900만원", "text": "출생한 자녀가 1명 45,900만원 이하",
         "adjustments": [{"kind": "CHILDBIRTH", "text": "출산자녀 1인 10% 가산"}]},
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "50,000만원", "text": "출생한 자녀가 2명 이상 50,000만원 이하",
         "adjustments": [{"kind": "CHILDBIRTH", "text": "출산자녀 2인 이상 20% 가산"}]},
        {"kind": "NO_HOUSE", "scope": "HOUSEHOLD", "text": "무주택세대구성원"},
    ])

    [assets, no_house] = _common(result)
    assert assets["maximumKrw"] == 417_000_000
    assert assets["adjustments"] == [{"kind": "CHILDBIRTH", "asWritten": "출산자녀 1인 10% 가산"},
                                     {"kind": "CHILDBIRTH", "asWritten": "출산자녀 2인 이상 20% 가산"}]
    assert no_house["kind"] == "NO_HOUSE"
    # 근거는 남은 요건의 자리를 가리킨다(뺀 줄이 앞자리를 밀지 않게).
    assert [item["path"] for item in result.evidence if item["path"].startswith("eligibility.common")] == [
        "eligibility.common.requirements[0]", "eligibility.common.requirements[1]"]
    assert any("'그 밖의 경우 - 41,700만원 이하'(자산): 가산 기준 2개" in warning for warning in result.warnings)


def test_same_kind_requirements_are_not_folded_without_a_single_base_or_across_scopes():
    """가산이 없는 요건이 둘이거나 범위(세대·본인)가 다르면 서로 다른 요건이라 묶지 않는다."""
    two_bases = _normalize([
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "41,700만원", "text": "총자산 41,700만원 이하"},
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "45,900만원", "text": "총자산 45,900만원 이하"},
    ])
    scopes = _normalize([
        {"kind": "ASSETS", "scope": "APPLICANT", "amount": "41,700만원", "text": "본인 자산 41,700만원 이하"},
        {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "45,900만원", "text": "세대 자산 45,900만원 이하",
         "adjustments": [{"kind": "CHILDBIRTH", "text": "출산자녀 가산"}]},
    ])

    assert len(_common(two_bases)) == 2
    assert len(_common(scopes)) == 2
    assert not any("가산 기준" in warning for warning in [*two_bases.warnings, *scopes.warnings])


_MEDIAN_INCOME = {"kind": "INCOME", "scope": "HOUSEHOLD", "standard": "STANDARD_MEDIAN_INCOME", "percent": 150,
                  "text": "소득기준 : 기준 중위소득의 150% 이하"}


def test_income_base_year_left_empty_by_the_model_is_taken_from_the_source_with_its_basis():
    """모델이 소득 기준 연도를 비우면(Haiku 실측: a1-att161) 서버가 소득 기준표를 찾지 못해 소득 요건을 판정에서 말없이 뺀다.
    신청자격 쪽 원문에서 기준 낱말 앞뒤의 연도를 찾아 채우고 어디서 정했는지 알린다. 고시 번호, 날짜와 출생 시점의 연도는 기준 연도가 아니다."""
    result = _normalize([_MEDIAN_INCOME], pages=[
        "소득기준 : 기준 중위소득의 150% 이하\n"
        "• 가구원수별 기준 중위소득 (보건복지부 고시 제2025-135호, 2026년 기준 금액) [단위 : 원/월]\n"
        "• 2024년 이후 출생한 자녀 • 2025년 1월 1일 이후 출생한 자녀"])

    [income] = _common(result)
    assert (income["incomeBaseYear"], income["percent"]) == (2026, 150)
    assert result.warnings == ["신청자격 요건 '소득기준 : 기준 중위소득의 150% 이하'(소득): 소득 기준 연도를 모델이 비워, "
                               "원문 p.11의 '2026년' 표기로 2026년을 기준 연도로 정했습니다."]


def test_relative_income_base_year_in_the_source_is_resolved_from_the_posted_date():
    """'전년도 도시근로자 가구원수별 월평균소득'처럼 원문이 상대 연도로 적으면 모집공고일 연도로 바꾼다."""
    [income] = _common(_normalize([
        {"kind": "INCOME", "scope": "HOUSEHOLD", "standard": "URBAN_WORKER_MONTHLY_INCOME", "percent": 70,
         "text": "월평균소득 70% 이하"},
    ], pages=["월평균소득 70% 이하\n전년도 도시근로자 가구원수별 가구당 월평균소득"]))

    assert income["incomeBaseYear"] == 2025


@pytest.mark.parametrize("requirement, page, reason", [
    (_MEDIAN_INCOME, "소득기준 : 기준 중위소득의 150% 이하", "원문에서 찾지 못한 소득 기준 연도"),
    (_MEDIAN_INCOME, "소득기준 : 기준 중위소득의 150% 이하\n2025년 기준 중위소득\n2026년 기준 중위소득",
     "원문에 여럿 적힌 소득 기준 연도(2025년, 2026년)"),
    # 기준 종류를 모르면 어느 낱말 곁의 연도를 볼지 정할 수 없다. 서버도 기준 종류 없이는 기준표를 찾지 못한다.
    ({key: value for key, value in _MEDIAN_INCOME.items() if key != "standard"},
     "소득기준 : 기준 중위소득의 150% 이하\n2026년 기준 중위소득", "정하지 못한 소득 기준 종류"),
])
def test_income_base_year_not_settled_by_the_source_clears_the_numbers_with_a_warning(requirement, page, reason):
    """원문에서도 연도를 하나로 정하지 못하면 짐작하지 않는다(공고에 따라 전년도·당해 연도 기준이 다르다). 숫자를 비워 목록으로 두고
    경고로 알린다. 비율을 남기면 서버가 연도 없는 소득 요건을 말없이 빼 소득 조건 없이 판정한다."""
    result = _normalize([requirement], pages=[page])

    [income] = _common(result)
    assert (income["incomeBaseYear"], income["percent"]) == (None, None)
    assert result.warnings == [f"신청자격 요건 '소득기준 : 기준 중위소득의 150% 이하'(소득): 숫자를 읽지 못해 판정하지 않고 목록으로 남깁니다({reason})."]


_URBAN_INCOME = {"kind": "INCOME", "scope": "HOUSEHOLD", "standard": "URBAN_WORKER_MONTHLY_INCOME", "percent": 70,
                 "text": "월평균소득 70% 이하"}


def test_income_base_year_written_only_outside_the_eligibility_pages_is_taken_from_there():
    """LH 46번은 신청자격 쪽에 '월평균소득 70% 이하'만 적고 '2025년도 도시근로자 …'는 뒤쪽 기준표에 적는다. 모델은 그 쪽을 받지 못해
    연도를 비운다. 신청자격 쪽에 연도가 없을 때만 나머지 쪽에서 찾고, 어느 쪽에서 찾았는지 알린다."""
    result = _normalize([_URBAN_INCOME], outside=["신청방법 안내", "2025년도 도시근로자 가구당 월평균소득", "전년도 도시근로자 월평균소득"])

    [income] = _common(result)
    assert (income["incomeBaseYear"], income["percent"]) == (2025, 70)
    assert result.warnings == ["신청자격 요건 '월평균소득 70% 이하'(소득): 소득 기준 연도를 모델이 비워, 원문 p.13의 '2025년' 표기로 "
                               "2025년을 기준 연도로 정했습니다."]


@pytest.mark.parametrize("page, outside, year", [
    # 신청자격 쪽에 적힌 연도가 먼저다. 다른 쪽의 연도(재계약 기준 등)와 달라도 흔들리지 않는다.
    ("월평균소득 70% 이하\n2025년도 도시근로자 월평균소득", ["2024년도 도시근로자 월평균소득"], 2025),
    # 뒤에 이어진 '모집공고일'은 쪽 머리말이 아니라 앞의 기준 연도를 빼지 않는다.
    ("월평균소득 70% 이하\n도시근로자 가구당 월평균소득(2025년도 적용) ※ 입주자 모집공고일 현재 기준",
     ["2024년도 도시근로자 월평균소득"], 2025),
    # 나머지 쪽에 연도가 여럿이면 짐작하지 않는다.
    ("월평균소득 70% 이하", ["2024년도 도시근로자 월평균소득", "2025년도 도시근로자 월평균소득"], None),
])
def test_income_base_year_outside_the_eligibility_pages_never_overrides_or_guesses(page, outside, year):
    [income] = _common(_normalize([_URBAN_INCOME], pages=[page], outside=outside))

    assert (income["incomeBaseYear"], income["percent"]) == (year, 70 if year else None)


@pytest.mark.parametrize("written", [
    "'25년도 도시근로자 가구원수별 가구당 월평균소득", "2025년도 가구원수별 가구당 월평균소득 금액",
    "소득기준 년도 도시근로자 가구당 월평균소득 [ 2025 ]", "'25년 도시근로자 가구원수별 가구당 월평균소득",
])
def test_income_year_the_worker_cannot_settle_on_the_eligibility_pages_is_not_replaced_by_another_page(written):
    """신청자격 쪽에 연도가 적혀 있는데 워커가 확정하지 못하면, 다른 쪽(재계약 기준 등)의 연도로 바꿔 쓰지 않고 그 표기를 알린다."""
    result = _normalize([_URBAN_INCOME], pages=["월평균소득 70% 이하\n" + written],
                        outside=["재계약 기준 : 2024년도 도시근로자 가구원수별 가구당 월평균소득"])

    [income] = _common(result)
    assert (income["incomeBaseYear"], income["percent"]) == (None, None)
    assert "25" in result.warnings[0] and "2024" not in result.warnings[0]


@pytest.mark.parametrize("outside, year", [
    # SH 173번 35쪽: 쪽 머리말의 공고 연도는 소득 기준 연도가 아니다.
    ("35 2026년 재개발임대주택 입주자 모집공고 제출서류 발급처 - 도시근로자 가구당 월평균소득의 70% 이하인 국가유공자", None),
    ("35 2026년 재개발임대주택 입주자 모집공고 제출서류 발급처 - 전년도 도시근로자 가구당 월평균소득의 70% 이하", 2025),
])
def test_announcement_year_in_a_page_header_is_not_the_income_base_year(outside, year):
    [income] = _common(_normalize([_URBAN_INCOME], outside=[outside]))

    assert (income["incomeBaseYear"], income["percent"]) == (year, 70 if year else None)


def test_pages_outside_the_eligibility_section_only_supply_the_base_year():
    """요건 문구와 가구원 수 가산의 근거는 신청자격 쪽에서만 찾는다. 다른 쪽의 같은 문구는 이번 신청자격의 근거가 아니다."""
    result = _normalize([
        {**_URBAN_INCOME, "year": "2025년", "extraBySize": [{"size": 1, "extra": 20}]},
        {"kind": "AGE", "scope": "APPLICANT", "minimum": 65, "text": "만 65세 이상"},
    ], pages=["월평균소득 70% 이하"], outside=["1인 가구 20%p 가산", "만 65세 이상"])

    income, age = _common(result)
    assert (income["percent"], age["minimum"]) == (None, None)
    assert [item["page"] for item in result.evidence] == [11]


def test_income_requirement_without_a_percent_does_not_need_a_base_year():
    """비율이 없는 소득 요건은 판정에 쓰이지 않아 기준 연도를 찾지도, 경고하지도 않는다."""
    result = _normalize([{"kind": "INCOME", "scope": "HOUSEHOLD", "standard": "STANDARD_MEDIAN_INCOME", "text": "소득 기준 충족"}])

    assert _common(result)[0]["incomeBaseYear"] is None
    assert result.warnings == []


def test_income_whose_numbers_are_cleared_anyway_keeps_its_own_warning_without_a_base_year_lookup():
    """비율이 원문과 맞지 않아 어차피 숫자를 비우는 요건은 기준 연도를 원문에서 찾지 않는다. 연도를 정했다는 경고나 연도 사유가
    원래 이유(숫자 확인 필요)를 가리면 관리자가 엉뚱한 곳을 고친다."""
    result = _normalize([{**_MEDIAN_INCOME, "extraBySize": [{"size": 1, "extra": 50}]}],
                        pages=["소득기준 : 기준 중위소득의 150% 이하\n2026년 기준 중위소득"])

    [income] = _common(result)
    assert (income["incomeBaseYear"], income["percent"]) == (None, None)
    assert len(result.warnings) == 1 and "원문 쪽에 없는 가구원 수별 소득 비율" in _unverified(result)[0]


def test_the_rent_column_of_the_rank_table_decides_the_supply_group_of_each_item():
    """앞쪽 문장('가목~라목')으로 고른 소속 대상보다 순위 표의 임대조건 칸이 먼저다. 소득에 따라 갈리는 목은 두 대상에 모두 속하고,
    어느 쪽이 적용되는지는 판정하지 않는 요건으로 원문 그대로 남긴다."""
    ga, na, split = "가군(생계·의료급여수급자 등)", "나군(일반 등)", "수급자 선정기준액 이하인 자 : 「가」군 그 외 : 「나」군"
    result = _normalize(
        [{"kind": "NO_HOUSE", "scope": "HOUSEHOLD", "text": "무주택세대구성원"}],
        [{"name": "나. 국가유공자 등", "supplyTarget": ga, "requires": ["r1"], "summary": "국가유공자"},
         {"name": "사. 65세 이상 직계존속 부양자", "supplyTarget": na, "requires": ["r1"], "summary": "부양자"},
         {"name": "청년", "supplyTarget": na, "requires": ["r1"], "summary": "청년"}],
        pages=["무주택세대구성원 " + split],
        supply_groups={"나": SupplyGroups([ga, na], split, 11), "사": SupplyGroups([ga], "「가」군", 11)})

    assert [target["supplyTarget"] for target in result.data["targets"]] == [ga, ga, na]
    assert result.split_targets == {0: [ga, na]}
    assert [target["requirements"] for target in result.data["targets"]] == [[{"kind": "OTHER", "asWritten": split}], [], []]
    assert {"path": "eligibility.targets[0].requirements[0]", "page": 11, "quote": split} in result.evidence
    assert [(item["target"], item["name"]) for item in result.conditions] == [
        (ga, "국가유공자 등"), (na, "국가유공자 등"), (ga, "65세 이상 직계존속 부양자"), (na, "청년")]


_YANGSAN_NO_HOUSE = "예비입주자 모집공고일(2026.12.15.) 현재, 무주택세대구성원(예비신혼부부의 경우 혼인으로 구성될 세대의 세대 구성원 모두 무주택자)"
_YANGSAN_SUMMARY_PAGE = (
    "양산시 행복주택 입주자격완화 예비입주자 모집\n(소득·총자산 배제, 무주택요건 완화)\n"
    "소형 · 저가주택 허용 및 해당지역 또는 연접지역에 주택이 없을 경우 허용\n무주택 요건\n"
    "* 양산시 및 연접지역외 주택은 모두 무주택으로 간주\n")


def _relaxed_warnings(result):
    return [warning for warning in result.warnings if "무주택 요건을 완화한 공고" in warning]


def test_no_house_requirement_of_a_relaxed_notice_is_listed_with_the_relaxed_condition_from_its_first_page():
    """양산 행복주택 실측: 신청자격 절은 '무주택세대구성원'이라고만 쓰고, 집이 있어도 받는 조건은 신청자격 단계에 보내지 않는 첫 쪽
    요약표에만 있다. 그대로 두면 다른 지역에 집이 있는 사람이 미충족으로 판정된다. 완화 조건을 첫 쪽 근거와 함께 목록으로 남기고,
    함께 적힌 다른 요건은 그대로 판정에 쓴다."""
    age = {"kind": "AGE", "scope": "APPLICANT", "minimum": 65, "text": "65세 이상인 사람"}
    result = _normalize([{"kind": "NO_HOUSE", "scope": "HOUSEHOLD", "text": _YANGSAN_NO_HOUSE}, age],
                        pages=[f"{_YANGSAN_NO_HOUSE}\n65세 이상인 사람"], outside=[_YANGSAN_SUMMARY_PAGE])

    relaxed = "소형 · 저가주택 허용 및 해당지역 또는 연접지역에 주택이 없을 경우 허용"
    house, senior = _common(result)
    assert house == {"kind": "OTHER", "asWritten": relaxed}
    assert (senior["kind"], senior["minimum"]) == ("AGE", 65)
    assert result.evidence[0] == {"path": "eligibility.common.requirements[0]", "page": _FIRST_SOURCE_PAGE + 1, "quote": relaxed}
    [warning] = _relaxed_warnings(result)
    assert _YANGSAN_NO_HOUSE[:40] in warning and f"p.{_FIRST_SOURCE_PAGE + 1}" in warning


def test_no_house_requirement_that_states_its_own_relaxed_condition_keeps_its_text_and_page():
    """익산인화 행복주택 실측: 계층마다 '【완화조건】 … 연접지역에 주택이 없을 것'을 요건으로 적는다. 모델은 이것도 무주택으로 분류한다."""
    text = "⑤ 【완화조건】 주택건설지역 또는 연접지역에 주택이 없을 것(소형· 저가주택은 무주택 간주)"
    result = _normalize([{"kind": "NO_HOUSE", "scope": "APPLICANT", "text": text}], pages=[text], outside=[
        "해당지역(익산시) 또는 연접지역(전주시, 군산시, 김제시, 논산시, 완주군)에 주택이 없을 경우 허용, 소형·저가주택은 무주택 간주"])

    assert _common(result) == [{"kind": "OTHER", "asWritten": text}]
    assert [(item["page"], item["quote"]) for item in result.evidence] == [(_FIRST_SOURCE_PAGE, text)]


@pytest.mark.parametrize("page, quote", [
    ("·주택건설지역 또는 연접지역에\n주택이 없을 경우 허용, 소형· 저가주택은 무주택 간주\n·(주택건설지역 또는 연접지역에 주택이 없을 경우)",
     "주택건설지역 또는 연접지역에 주택이 없을 경우 허용, 소형· 저가주택은 무주택 간주"),
    ("∘소형·저가주택*은 무주택으로 간주하고(「주택공급에 관한 규칙」 제53조제9호), ∘해당지역(익산시) 또는 연접지역에 주택이 없을 경우 허용",
     "소형·저가주택*은 무주택으로 간주하고(「주택공급에 관한 규칙」 제53조제9호), ∘해당지역(익산시) 또는 연접지역에 주택이 없을 경우 허용"),
    ("해당지역(충북 충주시)과 연접지역(충북 음성군, 제천시)에 주택이 없거나, 전용면적 60㎡이하 주택으로 가격이 1억원 이하의 주택을 소유한 "
     "경우 무주택으로 간주됩니다.",
     "해당지역(충북 충주시)과 연접지역(충북 음성군, 제천시)에 주택이 없거나, 전용면적 60㎡이하 주택으로 가격이 1억원 이하의 주택을 소유한 "
     "경우 무주택으로 간주"),
    # 앞의 지역 이름이 빠지면 그 지역에는 집이 있어도 되는 것처럼 읽힌다.
    ("무주택인 세대 •군산시 또는 연접지역(김제시, 익산시, 서천군)에 주택 또는 분양권 등이 없을 경우 허용",
     "군산시 또는 연접지역(김제시, 익산시, 서천군)에 주택 또는 분양권 등이 없을 경우 허용"),
    # 저가주택 설명이 괄호로 끼고 '무주택으로 간주'에 따옴표가 있다(삼척도계 국민임대).
    ("단, 해당지역과 연접지역에 주택이 없으면 입주허용 및 소형·저가주택(전용 60㎡이하이고, 가격이 1억원(수도권 1억 6천만원) 이하의 "
     "주택을 소유한 자)은 “무주택으로 간주”",
     "해당지역과 연접지역에 주택이 없으면 입주허용 및 소형·저가주택(전용 60㎡이하이고, 가격이 1억원(수도권 1억 6천만원) 이하의 "
     "주택을 소유한 자)은 “무주택으로 간주”"),
    ("세대원 전원 무주택(단, 소형⸱저가주택*은 무주택 간주)", "소형⸱저가주택*은 무주택 간주"),
    # 앞 항목이 재계약 안내여도 새 항목에서 시작한 이번 모집의 완화다.
    ("입주 후 2년 단위로 갱신계약 가능합니다.\n■ 입주자격 완화내용(금회 모집에 한하여 적용)\n소형·저가주택 허용", "소형·저가주택 허용"),
    # 부정하는 말이 있지만 완화를 뒤집지 않는다.
    ("해당지역 또는 연접지역에 주택이 없을 것(주거용 오피스텔은 주택으로 간주하지 않음)", "해당지역 또는 연접지역에 주택이 없을 것"),
    ("해당지역 또는 연접지역에 주택이 없을 경우 허용하며 소득요건은 적용하지 않음", "해당지역 또는 연접지역에 주택이 없을 경우 허용"),
])
def test_relaxed_condition_is_quoted_as_the_notice_writes_it(page, quote):
    result = _normalize([{"kind": "NO_HOUSE", "scope": "HOUSEHOLD", "text": "무주택세대구성원"}],
                        pages=[f"무주택세대구성원\n{page}"])

    assert _common(result) == [{"kind": "OTHER", "asWritten": quote}]


@pytest.mark.parametrize("page", [
    # 소득·기간만 완화하고 무주택은 그대로 둔 공고(양산사송 A-8BL)
    "입주자격요건(소득, 자산, 기간 등)을 완화하여 모집하오니\n구분 완화내용 주택요건 무주택세대구성원 소득요건 배제",
    # 앞선 완화 모집으로 들어온 입주자의 재계약 안내
    "(무주택요건 완화 입주자) 공고일 전 취득한 주택에 한해 1회차까지 재계약이 가능하며",
    "무주택 완화 입주자의 재계약 요건\n구분 모집 시 1회차 재계약 2회차 재계약\n소형·저가주택 허용 및 해당지역 또는 연접지역에 주택이 없을 경우 허용",
    "해당지역 또는 연접지역에 주택이 없을 경우 재계약 허용",
    "소형저가주택(60㎡이하의 주택으로 공시가격 1억원 이하)을 소유하고 있는 경우에 갱신계약이 불가하고",
    # 집이 있는 사람을 받지 않는다는 문장
    "소형·저가주택은 무주택으로 간주하지 않습니다",
    "소형·저가주택은 무주택 간주 대상이 아닙니다",
    "소형·저가주택은 무주택 간주 제외",
    "소형·저가주택은 무주택 간주 규정 미적용",
    "분양주택 청약 시 소형·저가주택은 무주택으로 간주되나, 임대주택은 적용되지 않습니다",
    "해당지역 또는 연접지역에 주택이 없거나 소형·저가주택인 경우에도 무주택으로 간주하지 않습니다",
    # 연접지역은 순위를 가르는 거주지 기준에도 쓰인다.
    "1순위 해당 주택건설지역(양산시) 또는 연접지역(밀양시, 김해시)이 거주지나 소득근거지인 자",
])
def test_no_house_requirement_is_still_judged_when_the_notice_does_not_accept_house_owners(page):
    result = _normalize([{"kind": "NO_HOUSE", "scope": "HOUSEHOLD", "text": "무주택세대구성원"}],
                        pages=["무주택세대구성원"], outside=[page])

    assert _common(result) == [{"kind": "NO_HOUSE", "asWritten": "무주택세대구성원", "scope": "HOUSEHOLD"}]
    assert _relaxed_warnings(result) == []


def test_relaxed_condition_that_names_both_kinds_of_houses_is_chosen_over_one_that_names_only_one():
    """삼척도계 국민임대 실측: 첫 쪽 요약표에는 다른 지역 주택만, 신청자격 쪽에는 소형·저가주택까지 적혀 있다. 하나만 보이면
    소형·저가주택이 있는 사람이 신청할 수 없다고 읽는다."""
    both = "해당지역과 연접지역에 주택이 없으면 입주허용 및 소형·저가주택은 무주택으로 간주"
    result = _normalize([{"kind": "NO_HOUSE", "scope": "HOUSEHOLD", "text": "무주택세대구성원"}],
                        pages=["무주택세대구성원"], outside=[
        "해당지역(강원특별자치도 삼척시) 및 연접지역(강원특별자치도 동해시, 태백시, 정선군, 경상북도 울진군, 봉화군)에 주택이 없으면 입주허용", both])

    assert _common(result) == [{"kind": "OTHER", "asWritten": both}]


def test_no_house_requirement_that_states_the_relaxed_condition_is_listed_even_when_the_page_text_mixes_table_cells():
    """PDF 글은 표의 옆 칸을 섞어 뽑기도 해서 쪽 글에서는 완화 문구가 이어지지 않는다. 요건의 근거는 낱말마다 찾으므로 붙는다."""
    text = "주택건설지역 또는 연접지역에 주택이 없을 것"
    result = _normalize([{"kind": "NO_HOUSE", "scope": "HOUSEHOLD", "text": text}],
                        pages=["주택건설지역 또는 자격\n연접지역에 기준\n주택이 없을 것"])

    assert _common(result) == [{"kind": "OTHER", "asWritten": text}]
    assert [(item["page"], item["quote"]) for item in result.evidence] == [(_FIRST_SOURCE_PAGE, text)]


def test_relaxed_no_house_option_is_not_judged_either():
    """선택지 하나가 판정하지 않는 요건이면 서버는 그 선택 요건 전체를 목록으로 둔다."""
    result = _normalize([
        {"kind": "ANY_OF", "text": "무주택자 또는 65세 이상인 자", "options": ["r2", "r3"]},
        {"kind": "NO_HOUSE", "scope": "APPLICANT", "text": "무주택자"},
        {"kind": "AGE", "scope": "APPLICANT", "minimum": 65, "text": "65세 이상인 자"},
    ], routes=[{"name": "고령자", "supplyTarget": "고령자", "requires": ["r1"]}],
        pages=["무주택자 또는 65세 이상인 자"], outside=["소형·저가주택 허용"])

    [any_of] = result.data["targets"][0]["requirements"]
    assert [option["kind"] for option in any_of["options"]] == ["OTHER", "AGE"]
    [warning] = _relaxed_warnings(result)
    assert "소형·저가주택 허용" in warning


def test_relaxed_condition_is_quoted_from_the_eligibility_page_when_both_pages_state_it_in_full():
    """충주 매입임대 실측: 신청자격 쪽에는 온전한 문장이, 다른 쪽 표에는 옆 칸 글자가 섞인 같은 내용이 있다."""
    condition = "해당지역 또는 연접지역에 주택이 없을 경우 허용, 소형·저가주택은 무주택 간주"
    result = _normalize([{"kind": "NO_HOUSE", "scope": "HOUSEHOLD", "text": "무주택세대구성원"}],
                        pages=[f"무주택세대구성원\n{condition}"], outside=["소형·저가주택 허용, 연접지역에 주택이 없을 경우 허용"])

    assert _common(result) == [{"kind": "OTHER", "asWritten": condition}]
    assert result.evidence[0]["page"] == _FIRST_SOURCE_PAGE


_ADULTS_ONLY = "「민법」상 미성년자(19세 미만)는 공급 신청할 수 없습니다."


@pytest.mark.parametrize("rule, page, exception", [
    # LH 매입임대: 모델이 예외 문장을 빼고 옮겨, 자녀가 있는 미성년 세대주도 신청할 수 없는 것으로 읽혔다.
    (_ADULTS_ONLY, f"※ {_ADULTS_ONLY} 단, 다음 중 하나에 해당하는 경우에는\n미성년자도 공급 신청 가능합니다.\n- 자녀가 있는 미성년 세대주",
     "단, 다음 중 하나에 해당하는 경우에는 미성년자도 공급 신청 가능합니다."),
    ("신청자는 민법상 성년자(만19세)이어야 합니다.", "신청자는 민법상 성년자(만19세)이어야 합니다. 단, 아래의 경우 세대주인 미성년자도 신청 가능합니다.\n○ 미성년자가",
     "단, 아래의 경우 세대주인 미성년자도 신청 가능합니다."),
    # 두 단으로 짠 쪽에서는 옆 단의 문장이 '다만,'과 '미성년자도' 사이에 끼기도 한다.
    ("「민법」상 미성년자(19세 미만)는 신청하실 수 없습니다.",
     "• 다만, 사업주체가 확인한 입주자격은 또는 대리를 통해 미성년자도 공급신청이 가능합니다.\n• 「민법」상 미성년자(19세 미만)는 신청하실 수 없습니다."
     " 다만, 아래의 어느 하나에 해당하는 경우에는 법정대리인의 동의\n또는 대리를 통해 미성년자도 공급신청이 가능합니다.",
     "다만, 아래의 어느 하나에 해당하는 경우에는 법정대리인의 동의 또는 대리를 통해 미성년자도 공급신청이 가능합니다."),
    # 두 단으로 짠 쪽의 전체 글에는 옆 단의 표가 끼고, 그 뒤에 모델이 본 글이 다시 온다.
    ("주택공급신청자는 성년자", "주택공급신청자는 성년자(형제자매를 32,708,000 21A 부양하여야 하는 세대주인 미성년자를 포함)인"
     "\n주택공급신청자는 성년자(형제자매를 부양하여야 하는 세대주인 미성년자를 포함)인", "성년자(형제자매를 부양하여야 하는 세대주인 미성년자를 포함)"),
    # 행복주택: 성년자의 뜻에 세대주인 미성년자를 넣고, 대학생·청년은 미성년자도 받는다.
    ("주택공급신청자는 성년자", "주택공급신청자는 성년자(형제자매를\n부양하여야 하는 세대주인 미성년자, 미성년자녀가(내국인)이 세대주인 경우 포함)인 무주택세대구성원을 말하며"
     " 단, 대학생, 청년은 성년자가 아닌 경우에도 신청가능합니다.",
     "성년자(형제자매를 부양하여야 하는 세대주인 미성년자, 미성년자녀가(내국인)이 세대주인 경우 포함)인 무주택세대구성원을 말하며"
     " 단, 대학생, 청년은 성년자가 아닌 경우에도 신청가능합니다."),
])
def test_the_adult_requirement_carries_the_minors_the_notice_accepts(rule, page, exception):
    [age] = _common(_normalize([{"kind": "AGE", "scope": "APPLICANT", "minimum": 19, "text": rule}], pages=[page]))

    assert (age["minimum"], age["asWritten"]) == (19, rule)
    assert age["adjustments"] == [{"kind": "OTHER", "asWritten": exception}]


@pytest.mark.parametrize("item, page", [
    ({"minimum": 19, "text": _ADULTS_ONLY}, f"{_ADULTS_ONLY} 미성년자는 계약 시에 법정대리인 동의서를 지참해야 합니다."),
    # 청년의 나이 범위는 성년 요건이 아니다. 세대주인 미성년자도 청년 공급대상은 아니다.
    ({"minimum": 19, "maximum": 39, "text": "만 19세 이상 39세 이하"}, "만 19세 이상 39세 이하 단, 아래의 경우 세대주인 미성년자도 신청 가능합니다."),
    ({"minimum": 65, "text": "65세 이상"}, "65세 이상 단, 아래의 경우 세대주인 미성년자도 신청 가능합니다."),
])
def test_an_age_requirement_without_an_exception_for_minors_carries_none(item, page):
    [age] = _common(_normalize([{"kind": "AGE", "scope": "APPLICANT", **item}], pages=[page]))

    assert "adjustments" not in age


_NO_REVIEW = "수급자, 지원대상 한부모가족, 차상위계층은 소득·자산 검증 불필요(예비신혼부부 제외)"
_INCOME = {"kind": "INCOME", "scope": "HOUSEHOLD", "standard": "URBAN_WORKER_MONTHLY_INCOME", "year": "전년도", "percent": 130,
           "text": "전년도 도시근로자 월평균소득의 130% 이하"}


def test_the_routes_with_an_income_limit_list_who_is_not_reviewed_for_it():
    # LH 신혼·신생아 매입임대: 모델이 이 문장을 빠뜨리면 수급자도 소득·자산 기준을 갖춰야 하는 것으로 읽힌다.
    page = f"혼인 7년 이내 전년도 도시근로자 월평균소득의 130% 이하 무주택세대구성원\n* {_NO_REVIEW}\n※ 자산기준"
    result = _normalize([_INCOME, {"kind": "NO_HOUSE", "scope": "HOUSEHOLD", "text": "무주택세대구성원"}],
                        [{"name": "신혼부부", "requires": ["r1", "r2"]}, {"name": "지원대상 한부모가족", "requires": ["r2"]}], pages=[page])

    listed = {target["target"]: [item["asWritten"] for item in target["requirements"] if item["kind"] == "OTHER"] for target in result.data["targets"]}
    assert listed == {"신혼부부": [_NO_REVIEW], "지원대상 한부모가족": []}
    assert {"page": _FIRST_SOURCE_PAGE, "quote": _NO_REVIEW} in [{key: item[key] for key in ("page", "quote")} for item in result.evidence]


def test_who_is_not_reviewed_is_listed_for_the_whole_notice_when_no_route_divides_it():
    page = f"전년도 도시근로자 월평균소득의 130% 이하\n• 수급자, 차상위계층은 자산검증을 하지 않습니다."
    assets = {"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "1억원", "text": "총자산 1억원 이하"}

    income_only = _common(_normalize([_INCOME], [{"requires": ["r1"]}], pages=[page]))
    both = _common(_normalize([_INCOME, assets], [{"requires": ["r1", "r2"]}], pages=[page + "\n총자산 1억원 이하"]))

    assert [item["kind"] for item in income_only] == ["INCOME"]
    assert [item["asWritten"] for item in both][2:] == ["수급자, 차상위계층은 자산검증을 하지 않습니다"]


@pytest.mark.parametrize("notice", [
    "지원대상 한부모가족(한부모가족 증명서), 기초생활수급자, 차상위계층은 소득·자산 검증 불필요",
    # 자산만 면제한다는 문장이 함께 있어도 소득까지 면제하는 문장을 싣는다.
    "수급자는 자산 검증 불필요\n* 수급자, 지원대상 한부모가족, 차상위계층은 소득·자산 검증 불필요",
])
def test_everyone_the_notice_does_not_review_is_quoted(notice):
    [_, listed] = _common(_normalize([_INCOME], [{"requires": ["r1"]}], pages=[f"전년도 도시근로자 월평균소득의 130% 이하\n* {notice}"]))

    assert listed["asWritten"] == notice.split("\n* ")[-1]


def test_a_route_with_the_limits_only_as_choices_lists_who_is_not_reviewed():
    page = f"총자산 1억원 이하\n자동차가액 1천만원 이하\n둘 중 하나\n* {_NO_REVIEW}"
    result = _normalize([{"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "1억원", "text": "총자산 1억원 이하"},
                         {"kind": "CAR_VALUE", "scope": "HOUSEHOLD", "amount": "1천만원", "text": "자동차가액 1천만원 이하"},
                         {"kind": "ANY_OF", "text": "둘 중 하나", "options": ["r1", "r2"]}], [{"name": "일반", "requires": ["r3"]}], pages=[page])

    assert [item["asWritten"] for item in [*_common(result), *(q for t in result.data["targets"] for q in t["requirements"])]
            if item["kind"] == "OTHER"] == [_NO_REVIEW]
    assert not [warning for warning in result.warnings if "쓰이지 않은" in warning]


def test_an_adult_among_choices_carries_no_exception():
    page = "만 19세 이상 단, 아래의 경우 세대주인 미성년자도 신청 가능합니다.\n대학생\n둘 중 하나"
    [choice] = _common(_normalize([{"kind": "AGE", "scope": "APPLICANT", "minimum": 19, "text": "만 19세 이상"},
                                   {"kind": "UNIVERSITY_STUDENT", "text": "대학생"},
                                   {"kind": "ANY_OF", "text": "둘 중 하나", "options": ["r1", "r2"]}], [{"requires": ["r3"]}], pages=[page]))

    assert choice["kind"] == "ANY_OF" and all("adjustments" not in option for option in choice["options"])


@pytest.mark.parametrize("choice, minors, exception", [
    # LH 매입임대: 예외 문장을 선택 요건의 문구로, 예외마다 선택지로 옮겼다. 서버는 가리키는 말뿐인 이 문구를 목록에 두지 않아 나이 요건이 통째로 사라졌다.
    ("단, 아래의 어느 하나에 해당하는 경우에는 미성년자도 공급 신청 가능합니다.", ["자녀가 있는 미성년 세대주", "형제·자매를 부양하여야 하는 미성년 세대주"],
     "단, 아래의 어느 하나에 해당하는 경우에는 미성년자도 공급 신청 가능합니다."),
    # 부산송정 행복주택: 예외 문장이 따로 없으면 선택 요건의 문구가 예외를 적은 원문이다.
    ("성년자(만19세 이상)인 무주택 세대구성원 또는 세대주인 미성년자(자녀양육)의 경우 청약이 가능", ["세대주인 미성년자(자녀양육)"],
     "성년자(만19세 이상)인 무주택 세대구성원 또는 세대주인 미성년자(자녀양육)의 경우 청약이 가능"),
])
def test_an_adult_or_an_excepted_minor_is_the_adult_requirement_with_its_exception(choice, minors, exception):
    page = "\n".join([_ADULTS_ONLY, choice, *minors])
    result = _normalize([{"kind": "AGE", "scope": "APPLICANT", "minimum": 19, "text": _ADULTS_ONLY},
                         *({"kind": "OTHER", "text": text} for text in minors),
                         {"kind": "ANY_OF", "text": choice, "options": [f"r{index + 1}" for index in range(len(minors) + 1)]}],
                        [{"requires": [f"r{len(minors) + 2}"]}], pages=[page])

    [age] = _common(result)
    assert (age["kind"], age["minimum"], age["asWritten"]) == ("AGE", 19, _ADULTS_ONLY)
    assert age["adjustments"] == [{"kind": "OTHER", "asWritten": exception}]
    assert [item["quote"] for item in result.evidence if ".requirements[" in item["path"]] == [_ADULTS_ONLY]
    assert result.warnings == []


_PARENTS_INCOME = {"kind": "INCOME", "scope": "APPLICANT_AND_PARENTS", "standard": "URBAN_WORKER_MONTHLY_INCOME", "year": "전년도", "percent": 100,
                   "text": "본인과 부모의 월평균소득이 전년도 도시근로자 월평균소득의 100% 이하"}
_OWN_INCOME = {**_PARENTS_INCOME, "scope": "APPLICANT", "text": "본인의 월평균소득이 전년도 도시근로자 월평균소득의 100% 이하"}
_RENTAL_LIMITS = "국민임대주택 자산기준 충족 - 총자산 34,500만원 이하, 자동차 4,542만원 이하"
_LIMITS = [{"kind": "ASSETS", "scope": "HOUSEHOLD", "amount": "34,500만원", "text": _RENTAL_LIMITS},
           {"kind": "CAR_VALUE", "scope": "HOUSEHOLD", "amount": "4,542만원", "text": _RENTAL_LIMITS}]


_PARENTS_PAGE = "\n".join(["본인과 부모의 자산이 국민임대주택 자산기준을 충족하는 자", _PARENTS_INCOME["text"], _OWN_INCOME["text"], _RENTAL_LIMITS])


def _amount_scopes(result):
    """묶음마다 자산·자동차가액 요건의 (scope, 금액)"""
    return {target["target"]: [(item["scope"], item["maximumKrw"]) for item in target["requirements"] if item["kind"] in ("ASSETS", "CAR_VALUE")]
            for target in [{"target": "공통", **result.data["common"]}, *result.data["targets"]]}


@pytest.mark.parametrize("written", ["HOUSEHOLD", "APPLICANT"])
def test_the_assets_of_the_parents_are_not_read_as_the_assets_of_someone_else(written):
    # LH 청년 매입임대 2순위: 순위표는 '본인과 부모의 자산'을 보는데 모델은 금액만 적힌 기준표 줄을 세대 자산으로 옮겼다.
    # 부모와 따로 사는 청년이 부모 자산을 모른 채 충족으로 나온다. 지시문의 자산 scope는 세대·본인뿐이라 본인으로 옮길 수도 있다.
    limits = [{**limit, "scope": written} for limit in _LIMITS]
    result = _normalize([_PARENTS_INCOME, _OWN_INCOME, *limits],
                        [{"name": "1순위", "requires": []}, {"name": "2순위", "requires": ["r1", "r3", "r4"]},
                         {"name": "3순위", "requires": ["r2", "r3", "r4"]}], pages=[_PARENTS_PAGE])

    # 부모 소득을 보지 않는 3순위가 같은 요건을 함께 가리켜도 그 경로의 기준은 모델이 옮긴 대로다.
    assert _amount_scopes(result) == {"공통": [], "1순위": [], "2순위": [("APPLICANT_AND_PARENTS", 345_000_000), ("APPLICANT_AND_PARENTS", 45_420_000)],
                                      "3순위": [(written, 345_000_000), (written, 45_420_000)]}
    assert [warning.split("(")[-1].split(")")[0] for warning in result.warnings] == ["자산", "자동차가액"]


@pytest.mark.parametrize("second, common, own", [
    # 모든 경로가 부모까지 보면 공고 전체의 부모 자산이고, 한 경로만 보면 경로마다 따로 둔다.
    ({**_PARENTS_INCOME, "percent": 120, "text": "본인과 부모의 월평균소득이 전년도 도시근로자 월평균소득의 120% 이하"}, "APPLICANT_AND_PARENTS", None),
    (_OWN_INCOME, None, "HOUSEHOLD"),
])
def test_assets_every_route_shares_count_the_parents_only_where_the_income_does(second, common, own):
    result = _normalize([_PARENTS_INCOME, second, *_LIMITS],
                        [{"name": "2순위", "requires": ["r1", "r3", "r4"]}, {"name": "3순위", "requires": ["r2", "r3", "r4"]}],
                        pages=[f"{_PARENTS_PAGE}\n{second['text']}"])

    scopes = {target: [scope for scope, _ in amounts] for target, amounts in _amount_scopes(result).items()}
    parents = "APPLICANT_AND_PARENTS"
    assert scopes == {"공통": [common] * 2 if common else [], "2순위": [] if common else [parents] * 2, "3순위": [own] * 2 if own else []}


def test_another_routes_choice_keeps_the_assets_it_was_written_with():
    # 2순위가 직접 쓰는 요건을 3순위는 선택지로 쓴다. 부모 소득을 보지 않는 3순위의 선택지는 그대로여야 판정된다.
    student = {"kind": "UNIVERSITY_STUDENT", "text": "대학생"}
    result = _normalize([_PARENTS_INCOME, _OWN_INCOME, _LIMITS[0], student, {"kind": "ANY_OF", "text": "둘 중 하나", "options": ["r3", "r4"]}],
                        [{"name": "2순위", "requires": ["r1", "r3"]}, {"name": "3순위", "requires": ["r2", "r5"]}],
                        pages=[f"{_PARENTS_PAGE}\n대학생\n둘 중 하나"])

    assert _amount_scopes(result)["2순위"] == [("APPLICANT_AND_PARENTS", 345_000_000)]
    [choice] = [item for item in result.data["targets"][1]["requirements"] if item["kind"] == "ANY_OF"]
    assert [option.get("scope") for option in choice["options"]] == ["HOUSEHOLD", None]


def test_assets_written_as_the_applicants_own_do_not_count_the_parents():
    # 소득은 부모까지, 자산은 본인만 보는 대상이 부모 자산을 보는 순위와 한 공고에 있어도 문구가 말하는 대로 둔다.
    own = {"kind": "ASSETS", "scope": "APPLICANT", "amount": "10,800만원", "text": "본인의 총자산 10,800만원 이하"}
    result = _normalize([_PARENTS_INCOME, *_LIMITS, own],
                        [{"name": "대학생", "requires": ["r1", "r4"]}, {"name": "2순위", "requires": ["r1", "r2", "r3"]}],
                        pages=[f"{_PARENTS_PAGE}\n{own['text']}"])

    assert _amount_scopes(result)["대학생"] == [("APPLICANT", 108_000_000)]


def test_the_assets_stay_with_the_household_when_only_the_income_counts_the_parents():
    # 행복주택 대학생: 소득은 부모까지 합치고 자산은 합치지 않는다.
    page = "\n".join([_PARENTS_INCOME["text"], _RENTAL_LIMITS])
    items = _common(_normalize([_PARENTS_INCOME, *_LIMITS], [{"requires": ["r1", "r2", "r3"]}], pages=[page]))

    assert [item["scope"] for item in items[1:]] == ["HOUSEHOLD", "HOUSEHOLD"]


@pytest.mark.parametrize("choice, other", [
    ("만 19세 이상 또는 보호종료아동", "보호종료아동"),
    ("성년자, 세대주인 미성년자 또는 외국국적동포로서 거소신고를 한 사람", "외국국적동포로서 거소신고를 한 사람"),
])
def test_a_choice_that_is_not_about_minors_stays_a_choice(choice, other):
    # 예외가 붙은 성년 요건으로 바꾸면 나이 말고 신청할 수 있는 길이 안내에서 사라진다.
    page = f"성년자(만 19세 이상)\n{choice}\n단, 아래의 경우 세대주인 미성년자도 신청 가능합니다."
    [kept] = _common(_normalize([{"kind": "AGE", "scope": "APPLICANT", "minimum": 19, "text": "성년자(만 19세 이상)"}, {"kind": "OTHER", "text": other},
                                 {"kind": "ANY_OF", "text": choice, "options": ["r1", "r2"]}], [{"requires": ["r3"]}], pages=[page]))

    assert kept["kind"] == "ANY_OF" and [option["asWritten"] for option in kept["options"]] == ["성년자(만 19세 이상)", other]


def test_the_model_already_listing_who_is_not_reviewed_is_not_repeated():
    page = f"전년도 도시근로자 월평균소득의 130% 이하\n* {_NO_REVIEW}"
    written = {"kind": "OTHER", "text": "수급자, 지원대상 한부모가족, 차상위계층은 소득·자산 검증 불필요"}

    assert len(_common(_normalize([_INCOME, written], [{"requires": ["r1", "r2"]}], pages=[page]))) == 2


@pytest.mark.parametrize("notice", [
    # 영구임대 제출서류 안내: 증빙을 내면 검증을 생략한다는 말이지 요건을 면제한다는 말이 아니다.
    "가목(생계급여수급자), 나목(국군귀환포로)의 경우 관련 신분증빙자료 제출하면 소득자산검증이 생략됩니다.",
    "증빙서류를 제출한 수급자는 소득·자산 검증 생략", "수급자 증명서를 제출하는 경우는 소득·자산 검증을 생략합니다.", "수급자증명서 제출 시에는 소득·자산 검증 생략",
    "수급자가 아닌 1순위 신청자는 소득·자산 검증을 하지 않습니다.",
])
def test_a_document_that_replaces_the_review_is_not_an_exemption(notice):
    page = f"전년도 도시근로자 월평균소득의 130% 이하\n{notice}"

    assert [item["kind"] for item in _common(_normalize([_INCOME], [{"requires": ["r1"]}], pages=[page]))] == ["INCOME"]
