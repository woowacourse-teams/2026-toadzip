import pytest

from ai_worker import checks, merge
from ai_worker.eligibility import Extracted
from ai_worker.supply_sheet import Cite, Entry, SupplySheet, Unit


def complex_sheet(*names):
    """단지명만 있는 공급표 모델."""
    return SupplySheet([Unit(name, None, {}) for name in names])


def test_complex_paths_are_remapped_before_stage_evidence_is_combined():
    supply = {
        "data": {
            "announcement": {}, "receptionPlaces": [], "schedules": [], "unresolvedFields": [
                {"path": "complexes[0].parkingCount", "reason": "공급 단계 확인 필요"}],
            "complexes": [{"sourceComplexName": "Alpha", "totalHouseholdCount": 100, "parkingCount": None}],
        },
        "notApplicable": [{"path": "complexes[0].address", "reason": "공급 단계 주소 없음"}],
        "evidence": [{"path": "complexes[0]", "page": 1, "quote": "Alpha"}],
    }
    notice = {
        "data": {
            "announcement": {"name": "Sample"}, "receptionPlaces": [], "schedules": [], "unresolvedFields": [
                {"path": "complexes[0].parkingCount", "reason": "본문 확인 필요"}],
            "complexes": [
                {"sourceComplexName": "Beta", "address": "Beta Road", "totalHouseholdCount": 50, "parkingCount": 10},
                {"sourceComplexName": "Alpha", "address": "Alpha Road", "totalHouseholdCount": 100, "parkingCount": 20},
            ],
        },
        "notApplicable": [],
        "evidence": [
            {"path": "complexes[0]", "page": 1, "quote": "Beta"},
            {"path": "complexes[1]", "page": 1, "quote": "Alpha"},
        ],
    }

    tree, _ = merge.merge(supply, complex_sheet("Alpha"), notice)

    assert tree["data"]["complexes"][0]["sourceComplexName"] == "Alpha"
    assert tree["data"]["complexes"][1]["sourceComplexName"] == "Beta"
    assert {(item["path"], item["quote"]) for item in tree["evidence"]} == {
        ("complexes[0]", "Alpha"), ("complexes[1]", "Beta"),
    }
    assert {item["path"] for item in tree["notApplicable"]} == {"complexes[0].address"}


def test_missing_complex_values_are_reported_as_unresolved():
    supply = {
        "data": {
            "complexes": [{"sourceComplexName": "Alpha", "totalHouseholdCount": None, "parkingCount": None}],
            "unresolvedFields": [],
        },
        "notApplicable": [], "evidence": [],
    }
    notice = {
        "data": {"announcement": {}, "receptionPlaces": [], "complexes": [], "schedules": [], "unresolvedFields": []},
        "notApplicable": [], "evidence": [],
    }

    tree, _ = merge.merge(supply, complex_sheet("Alpha"), notice)

    assert {item["path"] for item in tree["data"]["unresolvedFields"]} >= {
        "complexes[0].address", "complexes[0].totalHouseholdCount", "complexes[0].parkingCount",
    }


def test_three_conflicting_complex_values_remain_unresolved():
    complexes = [
        {"sourceComplexName": "Alpha", "address": "Road", "totalHouseholdCount": None, "parkingCount": None},
        {"sourceComplexName": "Alpha", "address": "Other Road", "totalHouseholdCount": None, "parkingCount": None},
        {"sourceComplexName": "Alpha", "address": "Third Road", "totalHouseholdCount": None, "parkingCount": None},
    ]

    supply = {"data": {"complexes": [], "unresolvedFields": []}, "notApplicable": [], "evidence": []}
    notice = {"data": {"announcement": {}, "receptionPlaces": [], "complexes": complexes, "schedules": [],
                       "unresolvedFields": []}, "notApplicable": [], "evidence": []}

    tree, warnings = merge.merge(supply, SupplySheet(), notice)

    assert len(tree["data"]["complexes"]) == 1 and tree["data"]["complexes"][0]["address"] is None
    reason = "표·본문 단계의 값이 달라 미확인으로 남김"
    assert [item["path"] for item in tree["data"]["unresolvedFields"] if item["reason"] == reason] == [
        "complexes[0].address"]
    assert warnings == [f"complexes[0].address: {reason}"]
    # 공고문이 스스로 어긋나면 기관 준비 단지 연결만 믿고 공개하지 않도록 보류한다.
    assert checks.holds_publication(warnings[0])


def test_notice_address_with_lot_suffixes_is_the_same_as_the_supply_table_address():
    supply = {"data": {"complexes": [{"sourceComplexName": "Alpha", "address": "서울특별시 중구 세종대로 110"}],
                       "unresolvedFields": []},
              "notApplicable": [], "evidence": []}
    notice = {"data": {"announcement": {}, "receptionPlaces": [], "schedules": [], "unresolvedFields": [],
                       "complexes": [{"sourceComplexName": "Alpha", "address": "서울시 중구 세종대로 110 일원"}]},
              "notApplicable": [], "evidence": []}

    tree, warnings = merge.merge(supply, complex_sheet("Alpha"), notice)

    assert tree["data"]["complexes"][0]["address"] == "서울특별시 중구 세종대로 110"
    assert warnings == []


def _condition_stages(conditions, targets, evidence):
    """신청자격 단계 요약(conditions)과 그 근거를 merge가 받는 형태(Extracted)로 만든다. targets는 (표기, 표의 신청 조건)이다."""
    supply = {"data": {"complexes": [], "unresolvedFields": []}, "notApplicable": [], "evidence": []}
    sheet = SupplySheet([Unit("평택송화", "26A", {}, [Entry(label, {"applicationCondition": condition})
                                                    for label, condition in targets])])
    notice = {"data": {"announcement": {}, "receptionPlaces": [], "complexes": [], "schedules": [], "unresolvedFields": []},
              "notApplicable": [], "evidence": []}
    data = {"common": {"requirements": [], "qualifications": [], "summary": None}, "targets": [], "exclusions": []}
    items = conditions if isinstance(conditions, list) else []
    return supply, sheet, notice, Extracted(data, [], items, evidence)


def emitted_targets(sheet):
    return [(target["label"], target["applicationCondition"]) for target in sheet.emit(None)["targets"]]


def test_announcement_wide_and_target_conditions_fill_each_target_condition_with_evidence():
    """공고 전체 신청자격(무주택세대구성원·소득자산)과 대상별 조건(65세 이상)을 대상 신청 조건에 합친다. 대상 이름은 바꾸지 않는다."""
    supply, sheet, notice, extracted = _condition_stages(
        [{"target": None, "condition": "무주택세대구성원, 소득·자산 기준 충족"}, {"target": "고령자", "condition": "65세 이상"}],
        [("전체", None), ("고령자(주거약자)", "주거약자용")],
        [{"path": "applicationConditions[0]", "page": 4, "quote": "무주택세대구성원으로서"},
         {"path": "applicationConditions[1]", "page": 5, "quote": "65세 이상"}])

    tree, _ = merge.merge(supply, sheet, notice, extracted)

    assert emitted_targets(sheet) == [
        ("전체", "무주택세대구성원, 소득·자산 기준 충족"),
        ("고령자(주거약자)", "무주택세대구성원, 소득·자산 기준 충족 · 65세 이상 · 주거약자용")]
    assert "applicationConditions" not in tree["data"]
    assert [(item["path"], item["page"]) for item in sheet.emit(None)["evidence"]] == [
        ("targets[0].applicationCondition", 4), ("targets[1].applicationCondition", 4)]


def test_table_row_evidence_does_not_vouch_for_an_uncited_notice_condition():
    # 표에 적힌 '일반 등'은 표의 행이 근거다. 근거 없는 본문 조건을 앞에 합치면 그 행은 합친 값의 근거가 아니다.
    supply, sheet, notice, extracted = _condition_stages([{"target": "나군", "condition": "전주시 거주자"}], [("나군", "일반 등"), ("가군", "수급자 등")], [])
    sheet.evidence += [Cite(entry, "applicationCondition", 2, "표의 행") for entry in sheet.units[0].entries]

    merge.merge(supply, sheet, notice, extracted)

    assert emitted_targets(sheet) == [("나군", "전주시 거주자 · 일반 등"), ("가군", "수급자 등")]
    assert [item["path"] for item in sheet.emit(None)["evidence"]] == ["targets[1].applicationCondition"]


def test_long_conditions_are_cut_at_a_separator_within_255_characters():
    supply, sheet, notice, extracted = _condition_stages(
        [{"target": None, "condition": "가" * 200}, {"target": None, "condition": "나" * 100}],
        [("청년", None)], [])

    _tree, _ = merge.merge(supply, sheet, notice, extracted)

    assert emitted_targets(sheet) == [("청년", "가" * 200)]


def test_missing_or_broken_conditions_leave_targets_as_they_are():
    supply, sheet, notice, extracted = _condition_stages("잘못된 값", [("청년", "대학생 제외")], [])

    _tree, _ = merge.merge(supply, sheet, notice, extracted)

    assert emitted_targets(sheet) == [("청년", "대학생 제외")]


def test_table_condition_is_kept_when_conditions_exceed_255_characters():
    supply, sheet, notice, extracted = _condition_stages(
        [{"target": None, "condition": "가" * 150}, {"target": None, "condition": "나" * 120}],
        [("고령자(주거약자)", "주거약자용")], [])

    _tree, _ = merge.merge(supply, sheet, notice, extracted)

    [(_, condition)] = emitted_targets(sheet)
    assert condition.endswith("주거약자용") and len(condition) <= 255 and condition.startswith("가" * 150)


def test_target_conditions_attach_only_to_the_same_target_core_name():
    """'신혼부부' 조건은 예비신혼부부에, '청년 창업인' 조건은 청년에 붙지 않는다. 괄호 꼬리(주거약자)와 · 로 묶은 대상은 같은 대상이다."""
    supply, sheet, notice, extracted = _condition_stages(
        [{"target": "신혼부부", "condition": "혼인 7년 이내"}, {"target": "청년 창업인", "condition": "창업 7년 이내"},
         {"target": "고령자", "condition": "65세 이상"}],
        [("예비신혼부부", None), ("청년", None),
         ("신혼부부·한부모가족", None), ("고령자(주거약자)", None)],
        [])

    _tree, _ = merge.merge(supply, sheet, notice, extracted)

    assert [condition for _, condition in emitted_targets(sheet)] == [None, None, "혼인 7년 이내", "65세 이상"]


def test_eligibility_targets_carry_the_supply_target_names_matched_by_the_same_rule():
    """신청자격 대상에는 대상 신청 조건과 같은 규칙으로 맞춘 공급표 대상 이름을 원문 그대로 싣는다. 맞는 대상이 없으면 빈 목록이다."""
    supply, sheet, notice, _ = _condition_stages([], [
        ("예비신혼부부", None), ("신혼부부·한부모가족", None),
        ("고령자(주거약자)", None), ("대학생", None)], [])
    group = {"requirements": [], "qualifications": [], "summary": None}
    data = {"common": dict(group), "exclusions": [], "targets": [
        {"target": "신혼부부", "supplyTarget": "신혼부부", **group}, {"target": "고령자", "supplyTarget": "고령자", **group},
        {"target": "청년 창업인", "supplyTarget": "청년 창업인", **group},
        {"target": "취업준비생", "supplyTarget": "대학생", **group}]}

    tree, _ = merge.merge(supply, sheet, notice, Extracted(data))

    # 공급 표 대상 안에서 나뉜 경로(취업준비생)는 그 경로가 속한 공급 표 대상(대학생)으로 잇는다.
    assert [target["supplyTargets"] for target in tree["data"]["eligibility"]["targets"]] == [
        ["신혼부부·한부모가족"], ["고령자(주거약자)"], [], ["대학생"]]


def test_qualified_eligibility_paths_link_only_the_supply_target_named_by_their_qualifier():
    """세종 4-2생활권 M3: 공급 표 대상이 신혼부부·한부모가족과 신혼부부·한부모가족(주거약자용)으로 나뉘고, 모델은 주거약자용 경로의
    소속 대상도 괄호 없이 적는다. 경로 이름에 괄호 표기(주거약자용)가 든 경로는 그 대상에만, 나머지 경로는 그 대상을 빼고 잇는다.
    괄호 표기를 가진 경로가 없으면(주거약자용 ↔ 주거약자용(주거복지동)) 지금처럼 모두 잇는다."""
    supply, sheet, notice, _ = _condition_stages([], [
        ("신혼부부·한부모가족", None), ("신혼부부·한부모가족(주거약자용)", None),
        ("주거약자용", None), ("주거약자용(주거복지동)", None)], [])
    group = {"requirements": [], "qualifications": [], "summary": None}
    data = {"common": dict(group), "exclusions": [], "targets": [
        {"target": "신혼부부", "supplyTarget": "신혼부부·한부모가족", **group},
        {"target": "주거약자용 한부모가족", "supplyTarget": "신혼부부·한부모가족", **group},
        {"target": "주거약자용", "supplyTarget": "주거약자용", **group}]}

    tree, _ = merge.merge(supply, sheet, notice, Extracted(data))

    assert [target["supplyTargets"] for target in tree["data"]["eligibility"]["targets"]] == [
        ["신혼부부·한부모가족"], ["신혼부부·한부모가족(주거약자용)"], ["주거약자용", "주거약자용(주거복지동)"]]


def test_eligibility_paths_whose_supply_target_name_matches_nothing_link_by_groups():
    """울산다운2: 공급표 대상은 공백으로 나열한 '신혼부부 예비신혼부부 한부모가족'과 그 주거약자용이고, 모델은 경로 소속 대상을
    '신혼부부·한부모가족'으로 적는다. 이름으로 맞는 대상이 없으면 분류로 잇되 주거약자 구분이 같은 대상에만 잇는다.
    분류를 정하지 못한 경로(청년 창업인)는 잇지 않는다."""
    supply, sheet, notice, _ = _condition_stages([], [
        ("신혼부부 예비신혼부부 한부모가족", None), ("신혼부부 예비신혼부부 한부모가족(주거약자용)", None)], [])
    group = {"requirements": [], "qualifications": [], "summary": None}
    data = {"common": dict(group), "exclusions": [], "targets": [
        {"target": "신혼부부", "supplyTarget": "신혼부부·한부모가족", "groups": ["NEWLYWED"], **group},
        {"target": "예비신혼부부", "supplyTarget": "신혼부부·한부모가족", "groups": ["PRE_NEWLYWED"], **group},
        {"target": "주거약자용 신혼부부", "supplyTarget": "신혼부부·한부모가족", "groups": ["NEWLYWED", "HOUSING_VULNERABLE"],
         **group},
        {"target": "청년 창업인", "supplyTarget": "청년 창업인", "groups": [], **group}]}

    tree, _ = merge.merge(supply, sheet, notice, Extracted(data))

    assert [target["supplyTargets"] for target in tree["data"]["eligibility"]["targets"]] == [
        ["신혼부부 예비신혼부부 한부모가족"], ["신혼부부 예비신혼부부 한부모가족"],
        ["신혼부부 예비신혼부부 한부모가족(주거약자용)"], []]


def test_applicants_answered_as_one_supply_target_link_every_target_that_bundles_any_of_them():
    """광주우산 행복주택: 공급표는 같은 신청자를 44형 '신혼부부 및 한부모가족', 36형 '신혼부부 계층'으로 적고, 모델은 세 경로의 소속 대상을
    모두 '신혼부부·한부모가족'으로 답한다. 이름에 자기 분류가 없는 대상에도 소속 대상으로 잇는다. 빠뜨리면 신청할 수 있는 사람이 자기 자격을 못 본다."""
    supply, sheet, notice, _ = _condition_stages([], [
        ("신혼부부 계층", None), ("신혼부부 및 한부모가족", None), ("고령자", None)], [])
    group = {"requirements": [], "qualifications": [], "summary": None}
    data = {"common": dict(group), "exclusions": [], "targets": [
        {"target": name, "supplyTarget": "신혼부부·한부모가족", "groups": [kind], **group}
        for name, kind in (("신혼부부", "NEWLYWED"), ("예비신혼부부", "PRE_NEWLYWED"), ("한부모가족", "SINGLE_PARENT"))]}

    tree, _ = merge.merge(supply, sheet, notice, Extracted(data))

    assert [target["supplyTargets"] for target in tree["data"]["eligibility"]["targets"]] == [
        ["신혼부부 계층", "신혼부부 및 한부모가족"]] * 3


@pytest.mark.parametrize("couples", ["신혼부부 계층", "신혼부부·예비신혼부부"])
def test_an_applicant_with_its_own_supply_target_is_not_linked_to_the_others_it_was_answered_with(couples):
    """공급표가 신혼부부와 한부모가족을 따로 모집하면, 모델이 소속 대상을 '신혼부부·한부모가족'으로 묶어 답해도 한부모가족은 신혼부부 모집에,
    예비신혼부부는 한부모가족 모집에 신청할 수 없다. 주거약자용 대상에도 소속 대상 이름만으로 잇지 않는다."""
    supply, sheet, notice, _ = _condition_stages([], [
        (couples, None), ("한부모가족 계층", None), ("신혼부부 계층(주거약자용)", None)], [])
    group = {"requirements": [], "qualifications": [], "summary": None}
    data = {"common": dict(group), "exclusions": [], "targets": [
        {"target": name, "supplyTarget": "신혼부부·한부모가족", "groups": [kind], **group}
        for name, kind in (("신혼부부", "NEWLYWED"), ("예비신혼부부", "PRE_NEWLYWED"), ("한부모가족", "SINGLE_PARENT"))]}

    tree, _ = merge.merge(supply, sheet, notice, Extracted(data))

    assert [target["supplyTargets"] for target in tree["data"]["eligibility"]["targets"]] == [
        [couples], [couples], ["한부모가족 계층"]]


def test_a_supply_target_answered_as_housing_vulnerable_does_not_turn_the_path_into_a_housing_vulnerable_one():
    supply, sheet, notice, _ = _condition_stages([], [("고령자·주거급여수급자", None), ("고령자(주거약자용)", None)], [])
    group = {"requirements": [], "qualifications": [], "summary": None}
    data = {"common": dict(group), "exclusions": [], "targets": [
        {"target": "고령자", "supplyTarget": "주거약자용", "groups": ["ELDERLY"], **group}]}

    tree, _ = merge.merge(supply, sheet, notice, Extracted(data))

    assert tree["data"]["eligibility"]["targets"][0]["supplyTargets"] == ["고령자·주거급여수급자"]


def test_eligibility_path_without_supply_target_links_every_target_even_if_its_name_holds_a_qualifier():
    """소속 대상(supplyTarget)을 적지 않은 경로는 모든 대상에 잇는다. 경로 이름에 괄호 표기(주거약자용)가 들어 있어도 그 대상 하나로
    좁히지 않고, 다른 경로에서 그 대상을 빼지도 않는다."""
    supply, sheet, notice, _ = _condition_stages([], [
        ("신혼부부·한부모가족", None), ("신혼부부·한부모가족(주거약자용)", None)], [])
    group = {"requirements": [], "qualifications": [], "summary": None}
    data = {"common": dict(group), "exclusions": [], "targets": [
        {"target": "주거약자용", "supplyTarget": None, **group},
        {"target": "신혼부부", "supplyTarget": "신혼부부·한부모가족", **group}]}

    tree, _ = merge.merge(supply, sheet, notice, Extracted(data))

    assert [target["supplyTargets"] for target in tree["data"]["eligibility"]["targets"]] == [
        ["신혼부부·한부모가족", "신혼부부·한부모가족(주거약자용)"], ["신혼부부·한부모가족", "신혼부부·한부모가족(주거약자용)"]]


def test_eligibility_path_links_both_income_split_targets_of_its_supply_target():
    """소득 유무로 나뉜 공급대상(청년(소득 없음)·청년(소득 있음))은 둘 다 신청자격 경로 '청년'의 공급대상이다."""
    supply, sheet, notice, _ = _condition_stages([], [
        ("청년(소득 없음)", None), ("청년(소득 있음)", None), ("고령자", None)], [])
    group = {"requirements": [], "qualifications": [], "summary": None}
    data = {"common": dict(group), "exclusions": [], "targets": [
        {"target": "청년", "supplyTarget": "청년", **group}]}

    tree, _ = merge.merge(supply, sheet, notice, Extracted(data))

    assert [target["supplyTargets"] for target in tree["data"]["eligibility"]["targets"]] == [
        ["청년(소득 없음)", "청년(소득 있음)"]]


def test_summaries_that_do_not_fit_are_replaced_by_the_names_so_no_applicant_disappears():
    """영구임대 나군처럼 신청할 수 있는 사람이 많으면 요약을 다 싣지 못한다. 뒤쪽 대상(일반입주자)을 버리지 않고 이름만 싣는다."""
    routes = [("국가유공자 등", "국" * 70), ("장애인", "장" * 70), ("북한이탈주민", "북" * 70), ("일반입주자", "일" * 70)]
    supply, sheet, notice, extracted = _condition_stages(
        [{"target": None, "condition": "무주택세대구성원"},
         *({"target": "나군", "condition": condition, "name": name} for name, condition in routes)],
        [("나군", "일반 등"), ("가군", None)], [])

    merge.merge(supply, sheet, notice, extracted)

    assert emitted_targets(sheet) == [
        ("나군", "무주택세대구성원 · 국가유공자 등 · 장애인 · 북한이탈주민 · 일반입주자 · 일반 등"), ("가군", "무주택세대구성원")]


def test_linking_a_path_by_a_looser_name_does_not_change_the_condition_that_identifies_the_target():
    """신청 조건은 저장된 공급대상을 알아보는 키다. 경로만 느슨한 이름으로 잇고 조건은 표에 적힌 그대로 둔다."""
    supply, sheet, notice, _ = _condition_stages([], [("신혼 부부 등", "1구간"), ("북한이탈 주민 등", None)], [])
    group = {"requirements": [], "qualifications": [], "summary": None}
    routes = [("신혼부부ㆍ한부모가족", ["NEWLYWED"]), ("장기복무 제대군인, 북한이탈주민 등", [])]
    data = {"common": dict(group), "exclusions": [], "targets": [
        {"target": name, "supplyTarget": name, "groups": groups, **group} for name, groups in routes]}

    tree, _ = merge.merge(supply, sheet, notice, Extracted(
        data, conditions=[{"target": name, "condition": f"{name}에 해당하는 사람"} for name, _ in routes]))

    assert [target["supplyTargets"] for target in tree["data"]["eligibility"]["targets"]] == [["신혼 부부 등"], ["북한이탈 주민 등"]]
    assert emitted_targets(sheet) == [("신혼 부부 등", "1구간"), ("북한이탈 주민 등", None)]


def test_summaries_without_names_are_still_cut_by_condition():
    supply, sheet, notice, extracted = _condition_stages(
        [{"target": "일반", "condition": letter * 100} for letter in "가나다"], [("일반", None)], [])

    merge.merge(supply, sheet, notice, extracted)

    assert emitted_targets(sheet) == [("일반", f"{'가' * 100} · {'나' * 100}")]


def test_a_path_whose_rent_terms_depend_on_income_links_every_group_it_belongs_to():
    supply, sheet, notice, _ = _condition_stages([], [("가군", None), ("나군", None)], [])
    data = {"common": {"requirements": [], "qualifications": [], "summary": None}, "exclusions": [], "targets": [
        {"target": name, "supplyTarget": "가군(생계·의료급여수급자 등)", "groups": ["GA_CLASS"]}
        for name in ("가. 생계급여 수급자", "나. 국가유공자 등")]}

    tree, _ = merge.merge(supply, sheet, notice, Extracted(
        data, split_targets={1: ["가군(생계·의료급여수급자 등)", "나군(일반 등)"]}))

    assert [target["supplyTargets"] for target in tree["data"]["eligibility"]["targets"]] == [["가군"], ["가군", "나군"]]


@pytest.mark.parametrize("route, supply_target, groups, linked", [
    # 좁은 칸에서 줄이 바뀐 이름은 띄어 읽힌다.
    ("우선공급 신혼부부", "신혼부부ㆍ한부모가족", ["NEWLYWED", "SINGLE_PARENT"], ["신혼 부부 등"]),
    ("주거약자용", "주거약자용", ["HOUSING_VULNERABLE"], ["주거 약자"]),
    # 공급 구분 낱말이 붙은 이름과 여러 대상을 묶어 적은 이름
    ("우선공급 기초생활보장제도 급여수급자 등", "기초생활보장제도 급여수급자 등", [], ["급여 수급자 등"]),
    ("다자녀가구 특별공급", "다자녀가구 특별공급", [], ["다자녀 가구 등"]),
    ("장기복무 제대군인, 북한이탈주민 등", "장기복무 제대군인, 북한이탈주민 등", [], ["장기 복무 제대 군인", "북한이탈 주민 등"]),
    # 표의 '청년'은 우선공급 청년이다. 일반공급 청년은 '일반 공급' 대상에 신청한다.
    ("우선공급 청년", "청년", ["YOUTH"], ["청년"]),
    ("일반공급 청년", "청년", ["GENERAL", "YOUTH"], ["일반 공급"]),
    ("일반공급 신혼부부ㆍ한부모가족", "신혼부부ㆍ한부모가족", ["GENERAL", "NEWLYWED", "SINGLE_PARENT"], ["일반 공급"]),
    # 이름의 일부만 같은 대상에는 잇지 않는다.
    ("청년 창업인", "청년 창업인", [], []),
])
def test_integrated_rental_paths_link_the_target_written_in_the_supply_table(route, supply_target, groups, linked):
    labels = ["장기 복무 제대 군인", "북한이탈 주민 등", "다자녀 가구 등", "급여 수급자 등", "청년", "신혼 부부 등", "일반 공급", "주거 약자"]
    supply, sheet, notice, _ = _condition_stages([], [(label, None) for label in labels], [])
    data = {"common": {"requirements": [], "qualifications": [], "summary": None}, "exclusions": [],
            "targets": [{"target": route, "supplyTarget": supply_target, "groups": groups}]}

    tree, _ = merge.merge(supply, sheet, notice, Extracted(data))

    assert tree["data"]["eligibility"]["targets"][0]["supplyTargets"] == linked
