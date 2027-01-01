package com.toadzip.backend.eligibility;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.toadzip.backend.eligibility.domain.EligibilityContent;
import com.toadzip.backend.eligibility.domain.EligibilityContent.Guidance;
import com.toadzip.backend.eligibility.domain.EligibilityContent.GuidanceKind;
import com.toadzip.backend.eligibility.domain.EligibilityContent.GuidanceTarget;
import com.toadzip.backend.eligibility.domain.EligibilityContent.ProfileCheck;
import com.toadzip.backend.eligibility.domain.EligibilityContent.SupplyTarget;
import com.toadzip.backend.eligibility.domain.EligibilityContent.TargetScope;
import com.toadzip.backend.eligibility.domain.EligibilityGuide;
import com.toadzip.backend.eligibility.domain.EligibilityGuide.Applicant;
import com.toadzip.backend.eligibility.domain.EligibilityGuide.Limit;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.Document;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.Source;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.Target;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.Unit;
import com.toadzip.backend.eligibility.domain.IncomeStandard;
import com.toadzip.backend.eligibility.domain.ProfileField;
import com.toadzip.backend.eligibility.domain.ProfileRule;
import com.toadzip.backend.eligibility.domain.ProfileRule.Equals;
import com.toadzip.backend.eligibility.domain.ProfileRule.MoneyCeiling;
import com.toadzip.backend.eligibility.domain.ProfileRule.RegionIn;
import com.toadzip.backend.eligibility.repository.ExtractedEligibilityReader;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

/** 추출 결과로 만든 신청자격 내용을, 신청할 사람이 읽을 문장으로 옮긴 결과를 고정한다. */
class EligibilityGuideTest {
    private static final Map<Long, IncomeStandard> STANDARDS = Map.of(1L, new IncomeStandard(
            1, "URBAN_WORKER_MONTHLY_INCOME", 2025, "", null, 5,
            Map.of(1L, 3_813_363L, 2L, 5_866_270L, 3L, 8_168_429L, 4L, 8_802_202L, 5L, 9_326_985L)));
    private static final String NO_HOUSE =
            "{\"kind\": \"NO_HOUSE\", \"scope\": \"HOUSEHOLD\", \"asWritten\": \"무주택세대구성원\"}";
    private static final String ADULT =
            "{\"kind\": \"AGE\", \"scope\": \"APPLICANT\", \"minimum\": 19, \"asWritten\": \"성년자\"}";

    @Test
    void 소득은_비율이_아니라_가구원_수별_금액으로_쓰고_비율은_설명에_둔다() {
        Applicant youth = only(guide(List.of(NO_HOUSE), List.of(route("청년", "청년", List.of(
                "{\"kind\": \"FAMILY_TYPE\", \"familyTypes\": [\"UNMARRIED\"], \"asWritten\": \"혼인 중이 아닐 것\"}",
                "{\"kind\": \"AGE\", \"scope\": \"APPLICANT\", \"minimum\": 19, \"maximum\": 39,"
                        + " \"asWritten\": \"만 19세 이상 39세 이하\"}",
                income(100, extra(1, 20) + "," + extra(2, 10)),
                "{\"kind\": \"ASSETS\", \"scope\": \"APPLICANT\", \"maximumKrw\": 251000000,"
                        + " \"asWritten\": \"총자산 25,100만원 이하\"}",
                "{\"kind\": \"CAR_VALUE\", \"scope\": \"APPLICANT\", \"maximumKrw\": 45420000,"
                        + " \"asWritten\": \"자동차 4,542만원 이하\"}",
                "{\"kind\": \"OTHER\", \"asWritten\": \"주택청약종합저축에 가입한 사람\"}"), List.of())), "청년"));

        assertThat(youth.names()).containsExactly("청년");
        assertThat(youth.who()).containsExactly("만 19~39세", "미혼(이혼·사별 포함)", "세대원 모두 무주택");
        assertThat(youth.limits()).containsExactly(
                // 원 단위 상한을 만원 단위로 올려 쓴다. 상한 언저리의 사람이 넘은 것으로 읽지 않게 한다.
                new Limit("월소득", "가구원 수별 1인 458만원, 2인 646만원, 3인 817만원, 4인 881만원 이하", List.of(
                        "2025년 도시근로자 월평균 소득의 100% (1인 가구 120%, 2인 가구 110%)", "5인 933만원 이하",
                        "함께 사는 세대원을 모두 합친 금액")),
                new Limit("총자산", "2억 5,100만원 이하", List.of("신청하는 본인 기준")),
                new Limit("자동차", "4,542만원 이하", List.of("신청하는 본인 기준")));
        assertThat(youth.others()).containsExactly("주택청약종합저축에 가입한 사람");
        assertThat(youth.page()).isEqualTo(5);
    }

    @Test
    void 법정_자격만_다른_사람들은_이름을_모아_한_번만_보인다() {
        EligibilityGuide guide = guide(List.of(NO_HOUSE, ADULT), List.of(
                route("나. 국가유공자 등", "가군", List.of(income(70, "")), List.of("국가유공자", "참전유공자")),
                route("자. 65세 이상 수급권자", "가군", List.of(
                        "{\"kind\": \"AGE\", \"scope\": \"APPLICANT\", \"minimum\": 65,"
                                + " \"asWritten\": \"65세 이상\"}"), List.of())), "가군");

        assertThat(guide.targets()).singleElement().satisfies(target -> {
            assertThat(target.applicants()).extracting(Applicant::names)
                    .containsExactly(List.of("국가유공자", "참전유공자"), List.of("65세 이상 수급권자"));
            // 만 65세 이상이면 공통 조건인 만 19세 이상은 되풀이하지 않는다.
            assertThat(target.applicants()).extracting(Applicant::who)
                    .containsExactly(List.of("만 19세 이상", "세대원 모두 무주택"), List.of("만 65세 이상", "세대원 모두 무주택"));
        });
    }

    @Test
    void 소득에_따라_갈리는_군은_두_대상에_모두_보이고_쉬운_말로_풀어_쓴다() {
        String rentGroup = "{\"kind\": \"OTHER\", \"asWritten\": "
                + "\"· 생계·의료급여수급자 선정 기준액 이하인 자 : 「가」군 · 그 외 : 「나」군\"}";
        EligibilityGuide guide = guide(List.of(NO_HOUSE), List.of(
                route("사. 65세 이상 직계존속 부양자", "가군", List.of(), List.of()),
                route("차. 일반입주자", "가군\", \"나군", List.of(income(50, ""), rentGroup), List.of())), "가군", "나군");

        assertThat(guide.targets()).extracting(
                        target -> target.supplyTargets().stream().map(SupplyTarget::label).toList(),
                        target -> target.applicants().stream()
                                .flatMap(applicant -> applicant.names().stream()).toList())
                .containsExactly(tuple(List.of("가군"), List.of("65세 이상 직계존속 부양자", "일반입주자")),
                        tuple(List.of("나군"), List.of("일반입주자")));
        assertThat(guide.targets().getLast().applicants().getFirst().others())
                .containsExactly("소득이 생계·의료급여 수급자 기준 이하이면 가군, 넘으면 나군 임대료가 적용돼요");
        // 이름이 곧 자격인 사람들에게 '…에 해당하는지'를 다시 묻지 않는다.
        assertThat(guide.targets().getFirst().applicants().getFirst().others()).isEmpty();
    }

    @Test
    void 공고_전체_확인_항목은_대상마다_되풀이하지_않고_한_번만_둔다() {
        EligibilityGuide guide = guide(
                List.of(NO_HOUSE, "{\"kind\": \"OTHER\", \"asWritten\": \"외국인은 신청할 수 없습니다.\"}"), List.of(), "전체");

        assertThat(guide.others()).containsExactly("외국인은 신청할 수 없습니다.");
        Applicant everyone = only(guide);
        assertThat(everyone.names()).isEmpty();
        assertThat(everyone.others()).isEmpty();
    }

    @Test
    void 기준표에_금액이_없으면_비율로_쓰고_출산자녀_가산은_설명에_알린다() {
        String raised = "{\"kind\": \"ASSETS\", \"scope\": \"HOUSEHOLD\", \"maximumKrw\": 345000000,"
                + " \"asWritten\": \"총자산 34,500만원 이하\","
                + " \"adjustments\": [{\"kind\": \"CHILDBIRTH\", \"asWritten\": \"출산자녀 1인 10% 가산\"}]}";
        EligibilityContent content = content(List.of(income(100, extra(1, 20)), raised), List.of(), "전체");

        assertThat(only(EligibilityGuide.of(content, Map.of(), Map.of())).limits()).containsExactly(
                new Limit("월소득", "100% (1인 가구 120%) 이하", List.of("함께 사는 세대원을 모두 합친 금액")),
                new Limit("총자산", "3억 4,500만원 이하", List.of("함께 사는 세대원을 모두 합친 금액",
                        "2023년 3월 28일 이후 태어난 자녀가 있거나 임신 중인 가구는 기준이 더 높아요")));
    }

    @Test
    void 공급표에서_찾지_못한_사람들은_이름별로_모아_따로_둔다() {
        EligibilityGuide guide = guide(List.of(NO_HOUSE), List.of(
                route("청년", "청년", List.of(), List.of()),
                route("장기종사자", "없는 대상", List.of(
                        "{\"kind\": \"ASSETS\", \"scope\": \"HOUSEHOLD\", \"asWritten\": \"총자산가액 345,000,000원 이하\"}",
                        "{\"kind\": \"OTHER\", \"asWritten\": \"① 미성년 자녀가 있는 사람\"}"), List.of()),
                // 문구를 통째로 바꾸는 항목뿐이어도 누구의 자격인지 잃지 않는다.
                route("예술인", "없는 대상", List.of(
                        "{\"kind\": \"OTHER\", \"asWritten\": \"1인 170% 160% 150%\"}"), List.of())), "청년");

        assertThat(guide.unlinked()).containsExactly(new Applicant(List.of("장기종사자"), List.of(), List.of(),
                List.of("자산: 총자산가액 3억 4,500만원 이하", "미성년 자녀가 있는 사람"), null, false),
                new Applicant(List.of("예술인"), List.of(), List.of(),
                        List.of("자세한 기준은 공고문의 표에서 확인해 주세요"), null, false));
        assertThat(guide.others()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            소득기준 : 기준 중위소득의 100% 이하 + @% (우대비율, 우대항목 중복 시 합산 적용) | 소득: 기준 중위소득의 100% 이하 (우대 항목에 해당하면 기준이 더 높아요)
            1인 (+20%p) 170% 160% 150% - 170% 160% - - 170% 2인 (+10%p)            | 소득 기준은 공고문의 표에서 확인해 주세요
            부동산 (건물+토지) 215,500천원 이하                                      | 소득: 부동산 (건물+토지) 2억 1,550만원 이하
            월 1,234,567원 이하                                                    | 소득: 월 1,234,567원 이하
            그 밖의 경우 - 41,700만원 이하 4,542만원 이하                              | 소득 기준은 공고문의 표에서 확인해 주세요
            총 5년(【완화조건】 7년(2~3순위)) 이내인 자                                 | 소득: 총 5년(완화조건 7년(2~3순위)) 이내인 자
            ③ 신청자 부모와 본인의 월평균소득 합계가 100% 이하                          | 소득: 신청자 부모와 본인의 월평균소득 합계가 100% 이하
            """)
    void 판정하지_않는_항목은_뜻을_바꾸지_않고_읽기_쉽게만_고친다(String written, String shown) {
        String requirement = "{\"kind\": \"INCOME\", \"scope\": \"HOUSEHOLD\", \"asWritten\": \"" + written + "\"}";

        assertThat(guide(List.of(requirement), List.of(), "전체").others()).containsExactly(shown);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            아래 1), 2), 3) 중 하나에 해당하는 자로서, 업무 기간이 총 5년 이내인 자 | 공고문에 적힌 경우 중 하나에 해당하는 자로서, 업무 기간이 총 5년 이내인 자
            신분기준 (※ ❶～❹ 중 어느 하나에 해당하는 사람) | 신분기준 (공고문에 적힌 경우 중 하나에 해당하는 사람)
            아래의 어느 하나에 해당하는 사람 | 공고문에 적힌 경우 중 하나에 해당하는 사람
            “<표3> 월평균소득 기준”을 충족하여야 합니다. | 공고문 표3의 “월평균소득 기준”을 충족하여야 합니다.
            자녀가 셋이거나 그중 하나에 장애가 있는 사람 | 자녀가 셋이거나 그중 하나에 장애가 있는 사람
            본인 입주전까지 주택청약종합저축(청약저축 포함) 가입사실을 증명할 수 있을 것 | 본인이 입주 전까지 청약통장(주택청약종합저축·청약저축)에 가입해야 해요
            본인 또는 배우자(예비신혼부부의 경우는 혼인 예정인 배우자) 중 1인이 입주 전까지 주택청약종합저축 (청약 저축 포함) 가입사실을 증명할 수 있을 것 | 본인이나 배우자(예비부부는 결혼할 사람) 중 한 명이 입주 전까지 청약통장(주택청약종합저축·청약저축)에 가입해야 해요
            주택청약종합저축 가입사실을 증명할 수 있을 것 (단, 한부모가족은 본인만 해당) | 청약통장(주택청약종합저축)에 가입해야 해요 (단, 한부모가족은 본인만 해당)
            """)
    void 화면에_없는_목록과_청약통장_조건을_읽을_수_있게_고친다(String written, String shown) {
        String requirement = "{\"kind\": \"OTHER\", \"asWritten\": \"" + written + "\"}";

        assertThat(guide(List.of(NO_HOUSE, requirement), List.of(), "전체").others()).containsExactly(shown);
    }

    @Test
    void 이름만_알고_누가_해당하는지_모르는_대상은_정리하지_못했다고_알린다() {
        EligibilityGuide guide = guide(List.of(NO_HOUSE), List.of(
                route("청년", "청년", List.of("{\"kind\": \"OTHER\", \"asWritten\": \"사회초년생\"}"), List.of()),
                route("국가유공자", "가군", List.of(), List.of())), "청년", "가군", "일자리 연계형");

        // 가군의 국가유공자는 이름이 곧 자격이다. 일자리 연계형은 신청자격에서 찾지 못한 대상이라 공통 조건만 남는다.
        assertThat(guide.targets()).extracting(target -> target.supplyTargets().getFirst().label(),
                target -> target.applicants().getFirst().unresolved()).containsExactlyInAnyOrder(
                tuple("청년", false), tuple("가군", false), tuple("일자리 연계형", true));
    }

    @Test
    void 거주지는_지역_이름으로_쓴다() {
        EligibilityContent content = content(List.of("{\"kind\": \"RESIDENCE\", \"regions\": [\"속초시\"],"
                + " \"asWritten\": \"현재 속초시에 거주하는 성년자인 무주택세대구성원\"}"), List.of(), "전체");

        assertThat(only(EligibilityGuide.of(content, STANDARDS, Map.of("51210", "강원특별자치도 속초시"))).who())
                .containsExactly("강원특별자치도 속초시 거주");
        assertThat(only(EligibilityGuide.of(content, STANDARDS, Map.of())).who())
                .containsExactly("현재 속초시에 거주하는 성년자인 무주택세대구성원");
    }

    @Test
    void 구가_나뉜_시는_시_이름만_적고_여러_지역은_모두_적는다() {
        EligibilityContent content = with(content(List.of(NO_HOUSE), List.of(), "전체"), List.of(), List.of(
                check(new RegionIn(ProfileField.RESIDENCE_REGION, List.of("52110", "52111", "52113", "47")), null)));

        assertThat(only(EligibilityGuide.of(content, STANDARDS, Map.of("52110", "전북특별자치도 전주시",
                "52111", "전북특별자치도 전주시 완산구", "52113", "전북특별자치도 전주시 덕진구", "47", "경상북도"))).who())
                .containsExactly("전북특별자치도 전주시 또는 경상북도 거주", "세대원 모두 무주택");
    }

    @Test
    void 자녀를_혼자_키우는_사람을_받지_않는_예전_미혼_조건은_넓게_적지_않는다() {
        EligibilityContent content = with(content(List.of(NO_HOUSE), List.of(), "전체"), List.of(), List.of(
                check(new Equals(ProfileField.FAMILY_TYPE, "UNMARRIED"), null)));

        assertThat(only(EligibilityGuide.of(content, STANDARDS, Map.of())).who())
                .contains("미혼").doesNotContain("미혼(이혼·사별 포함)");
    }

    @Test
    void 미성년자를_받는_예외가_있는_성년_요건은_예외가_있다고_함께_적는다() {
        String adult = ADULT.replace("\"asWritten\"", "\"adjustments\": [{\"kind\": \"OTHER\", \"asWritten\": "
                + "\"단, 아래의 경우 세대주인 미성년자도 신청 가능합니다.\"}], \"asWritten\"");

        Applicant applicant = only(guide(List.of(NO_HOUSE, adult), List.of(), "일반"));

        assertThat(applicant.who()).containsExactly("만 19세 이상(일부 예외 있음)", "세대원 모두 무주택");
        assertThat(applicant.others()).isEmpty();
    }

    @Test
    void 일부에게만_걸리는_상한을_누구나_갖출_조건으로_적지_않는다() {
        EligibilityContent content = with(content(List.of(NO_HOUSE), List.of(), "전체"), List.of(), List.of(
                check(new MoneyCeiling(ProfileField.FAMILY_TOTAL_ASSETS, 345_000_000),
                        new Equals(ProfileField.HAS_CHILDREN_OR_PREGNANCY, "false"))));

        Applicant everyone = only(EligibilityGuide.of(content, STANDARDS, Map.of()));

        assertThat(everyone.limits()).isEmpty();
        assertThat(everyone.others()).containsExactly(
                "관리자가 쓴 조건 (일부 사람에게만 걸리는 조건이에요. 공고문에서 확인해 주세요)");
    }

    @Test
    void 본문으로만_적은_필수_자격과_어느_주택에만_걸린_항목도_빠뜨리지_않는다() {
        EligibilityContent base = content(List.of(NO_HOUSE), List.of(), "전체");
        String unit = base.supplyUnits().getFirst().id();
        EligibilityContent content = with(base, List.of(
                new Guidance("recommended", GuidanceKind.REQUIRED_QUALIFICATION, "추천", "지자체 추천을 받은 사람만 신청",
                        List.of(), List.of(new GuidanceTarget(TargetScope.ANNOUNCEMENT, null, null)), List.of()),
                new Guidance("unit", GuidanceKind.REQUIRED_CHECK, "주택별 확인", "본문", List.of("휠체어를 쓰는 사람 우선"),
                        List.of(new GuidanceTarget(TargetScope.UNIT, null, unit)), List.of()),
                new Guidance("empty", GuidanceKind.REQUIRED_CHECK, "확인", "항목이 없는 안내", List.of(),
                        List.of(new GuidanceTarget(TargetScope.ANNOUNCEMENT, null, null)), List.of())), List.of());

        assertThat(EligibilityGuide.of(content, STANDARDS, Map.of()).others()).containsExactly(
                "지자체 추천을 받은 사람만 신청", base.supplyUnits().getFirst().label() + ": 휠체어를 쓰는 사람 우선");
    }

    @Test
    void 혼인_기간을_따지지_않는_부부를_신혼부부라고_적지_않는다() {
        EligibilityContent content = content(List.of("{\"kind\": \"FAMILY_TYPE\","
                + " \"familyTypes\": [\"COUPLE_OR_ENGAGED\"],"
                + " \"asWritten\": \"혼인 중이거나 혼인을 계획 중인 사람\"}"), List.of(), "전체");

        assertThat(only(EligibilityGuide.of(content, STANDARDS, Map.of())).who()).containsExactly("부부 또는 예비부부");
    }

    @Test
    void 예비부부의_무주택은_결혼해서_꾸릴_세대를_본다고_적는다() {
        String couple = "{\"kind\": \"FAMILY_TYPE\", \"familyTypes\": [\"COUPLE_OR_ENGAGED\"],"
                + " \"asWritten\": \"혼인을 계획 중인 사람\"}";
        String singleParent = "{\"kind\": \"FAMILY_TYPE\", \"familyTypes\": [\"SINGLE_PARENT\"], \"asWritten\": \"한부모가족\"}";

        EligibilityGuide guide = guide(List.of(NO_HOUSE), List.of(route("예비신혼부부", "신혼부부", List.of(couple), List.of()),
                route("한부모가족", "신혼부부", List.of(singleParent), List.of())), "신혼부부");

        // 부모와 함께 사는 예비부부가 지금 세대에 집이 있다고 신청을 포기하지 않아야 한다.
        assertThat(guide.targets().getFirst().applicants()).extracting(Applicant::who).containsExactly(
                List.of("부부 또는 예비부부", "세대원 모두 무주택(예비부부는 결혼해서 꾸릴 세대)"),
                List.of("한부모가족", "세대원 모두 무주택"));
    }

    @Test
    void 주택_면적마다_다른_상한은_어느_주택의_금액인지_밝힌다() {
        EligibilityContent content = content(List.of(
                income(100, "").replace("월평균소득 기준", "(전용면적 60㎡ 이하) 월평균소득의 100% 이하"),
                income(150, "").replace("월평균소득 기준", "(전용면적 60㎡ 초과) 월평균소득의 150% 이하")), List.of(),
                Stream.of("59.97", "84.92").map(area -> new Unit(area, "마곡엠밸리", area, new BigDecimal(area), null, null,
                        "장기전세", List.of(), List.of(new Target("전체", null, 10)))).toList());

        List<Applicant> applicants = EligibilityGuide.of(content, STANDARDS, Map.of()).targets().stream()
                .flatMap(target -> target.applicants().stream()).toList();
        assertThat(applicants).extracting(Applicant::who)
                .containsExactly(List.of("전용면적 60㎡ 이하 주택"), List.of("전용면적 60㎡ 초과 주택"));
        assertThat(applicants).flatExtracting(Applicant::limits).extracting(Limit::text).containsExactly(
                "전용면적 60㎡ 이하 주택은 가구원 수별 1인 382만원, 2인 587만원, 3인 817만원, 4인 881만원 이하",
                "전용면적 60㎡ 초과 주택은 가구원 수별 1인 573만원, 2인 880만원, 3인 1,226만원, 4인 1,321만원 이하");
    }

    @Test
    void 전용면적을_모르는_주택은_면적별_상한을_단정하지_않고_공고문에서_확인하게_한다() {
        EligibilityContent content = content(List.of(
                income(100, "").replace("월평균소득 기준", "(전용면적 60㎡ 이하) 월평균소득의 100% 이하")), List.of(),
                List.of(new Unit("59.97", "마곡엠밸리", "59.97", new BigDecimal("59.97"), null, null,
                                "장기전세", List.of(), List.of(new Target("전체", null, 10))),
                        new Unit("미정", "마곡엠밸리", "미정", null, null, null,
                                "장기전세", List.of(), List.of(new Target("전체", null, 10)))));

        List<Applicant> applicants = EligibilityGuide.of(content, STANDARDS, Map.of()).targets().stream()
                .flatMap(target -> target.applicants().stream()).toList();
        assertThat(applicants).extracting(Applicant::who)
                .containsExactly(List.of("전용면적 60㎡ 이하 주택"), List.of("전용면적을 공고문에서 확인해야 하는 주택"));
        assertThat(applicants.getLast().limits()).isEmpty();
    }

    private static ProfileCheck check(ProfileRule rule, ProfileRule appliesWhen) {
        return new ProfileCheck("written", "관리자가 쓴 조건", rule, appliesWhen, null, List.of());
    }

    /** 자동 초안으로 만들 수 없는, 관리자가 직접 쓴 안내와 공통 조건을 더한다. */
    private static EligibilityContent with(
            EligibilityContent base, List<Guidance> guidances, List<ProfileCheck> checks) {
        return new EligibilityContent(base.metadata(), base.documents(), base.evidences(), base.supplyUnits(),
                base.paths(), base.options(),
                Stream.concat(base.guidances().stream(), guidances.stream()).toList(),
                base.quantities(), base.rentOffers(), base.schedules(),
                Stream.concat(base.commonChecks().stream(), checks.stream()).toList(),
                base.qualifications());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            소형 · 저가주택 허용 및 해당지역 또는 연접지역에 주택이 없을 경우 허용 | 이 주택이 있는 지역과 그 옆 지역(연접지역)에 집이 없거나, 작고 값이 낮은 집(소형·저가주택)만 있으면
            해당지역과 연접지역*에 주택이 없거나 소형⸱저가주택*은 무주택 간주 | 이 주택이 있는 지역과 그 옆 지역(연접지역)에 집이 없거나, 작고 값이 낮은 집(소형·저가주택)만 있으면
            주택건설지역 또는 연접지역에 주택이 없을 것(소형· 저가주택은 무주택 간주) | 이 주택이 있는 지역과 그 옆 지역(연접지역)에 집이 없거나, 작고 값이 낮은 집(소형·저가주택)만 있으면
            소형·저가주택*은 무주택으로 간주하고(「주택공급에 관한 규칙」제53조 제9호), ∘해당지역(익산시) 또는 연접지역에 주택이 없을 경우 허용 | 이 주택이 있는 지역과 그 옆 지역(연접지역)에 집이 없거나, 작고 값이 낮은 집(소형·저가주택)만 있으면
            해당지역(전북 군산시) 또는 연접지역(김제시, 익산시, 서천군)에 주택이 없을 경우 허용, 소형·저가주택은 무주택 간주 | 이 주택이 있는 지역과 그 옆 지역(연접지역)에 집이 없거나, 작고 값이 낮은 집(소형·저가주택)만 있으면
            무주택세대구성원(단, 연접지역 내 주택이 없을 경우 허용) | 이 주택이 있는 지역과 그 옆 지역(연접지역)에 집이 없으면
            해당지역 및 연접지역에 주택이 없으면 입주허용 및 소형·저가주택 허용 | 이 주택이 있는 지역과 그 옆 지역(연접지역)에 집이 없거나, 작고 값이 낮은 집(소형·저가주택)만 있으면
            소형·저가주택 허용, 해당 또는 연접지역에 주택이 없을 경우 허용 | 이 주택이 있는 지역과 그 옆 지역(연접지역)에 집이 없거나, 작고 값이 낮은 집(소형·저가주택)만 있으면
            소형·저가 주택인 경우 무주택자로 간주 | 작고 값이 낮은 집(소형·저가주택)만 있으면
            소형ㆍ저가주택은 무주택으로 간주 | 작고 값이 낮은 집(소형·저가주택)만 있으면
            해당지역 또는 연접지역에 주택이 없을 경우 허용 | 이 주택이 있는 지역과 그 옆 지역(연접지역)에 집이 없으면
            """)
    void 집이_있어도_신청할_수_있는_모집은_어떤_집인지_쉬운_말로_알린다(String written, String relieved) {
        EligibilityGuide guide = guide(List.of(other(written)), List.of(route("청년", "청년", List.of(ADULT), List.of())), "청년");

        assertThat(guide.others()).containsExactly(
                "집이 없어야 해요. 다만 " + relieved + " 집이 있어도 신청할 수 있어요. 자세한 기준은 공고문에서 확인해 주세요");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "소형·저가주택 소유자는 무주택으로 간주하지 않습니다",
        "연접지역에 주택이 없을 경우 허용하며 총자산 요건은 배제",
        "소형·저가주택을 소유한 사람은 증빙서류를 제출",
        "소형·저가주택 미허용",
        "소형·저가주택은 허용 안 함",
        "해당지역(충북 충주시)과 연접지역(충북 음성군, 제천시)에 주택이 없거나 소형·저가주택 또는 분양권의 경우 무주택으로 간주",
        "해당지역 및 연접지역에 주택이 없을 경우 허용(소형·저가주택은 주택으로 봄)",
        "65세 이상인 무주택세대구성원(소형·저가주택은 무주택 간주)",
        "공고일부터 입주할 때까지 무주택세대구성원 자격을 유지해야 함(소형·저가주택은 무주택 간주)",
    })
    void 집이_있는_사람을_받는다는_말이_아니거나_다른_조건이_섞였으면_공고문_문구를_그대로_둔다(String written) {
        EligibilityGuide guide = guide(List.of(other(written)), List.of(route("청년", "청년", List.of(ADULT), List.of())), "청년");

        assertThat(guide.others()).containsExactly(written);
    }

    @Test
    void 공고_전체에_걸린_확인_항목은_대상에_되풀이하지_않는다() {
        String relieved = other("소형·저가주택은 무주택 간주");

        EligibilityGuide guide = guide(List.of(relieved), List.of(route("청년", "청년", List.of(relieved, ADULT), List.of())), "청년");

        assertThat(guide.others()).hasSize(1);
        assertThat(only(guide).others()).isEmpty();
    }

    @Test
    void 주거약자용_신청자가_하나뿐이어도_주거약자에_드는_자격만으로_신청할_수_있다고_적지_않는다() {
        assertThat(only(guide(List.of(vulnerable("주거약자용 신혼부부", ADULT)), "55AS (주거약자)")).names())
                .containsExactly("주거약자용 신혼부부 · 고령자", "주거약자용 신혼부부 · 장애인");
    }

    @Test
    void 주거약자용_주택형을_신청할_수_있는_사람과_없는_사람을_나누어_알린다() {
        List<String> routes = List.of(
                route("신혼부부", "신혼부부", List.of(ADULT), List.of()).replace("{\"target\"", "{\"groups\": [\"NEWLYWED\"], \"target\""),
                vulnerable("주거약자용 신혼부부", ADULT), vulnerable("주거약자용 한부모가족", NO_HOUSE));

        EligibilityGuide mixed = guide(routes, "55A", "55AS (주거약자)");
        EligibilityGuide only = guide(routes, "55A-1 (주거약자)");

        List<String> couples = List.of("주거약자용 신혼부부 · 고령자", "주거약자용 신혼부부 · 장애인");
        List<String> singleParents = List.of("주거약자용 한부모가족 · 고령자", "주거약자용 한부모가족 · 장애인");
        assertThat(mixed.targets()).singleElement().satisfies(target -> assertThat(target.applicants())
                .extracting(Applicant::names, Applicant::who).containsExactly(
                        tuple(List.of("신혼부부"), List.of("만 19세 이상", "주거약자용 주택형은 신청 불가")),
                        tuple(couples, List.of("만 19세 이상", "주거약자용 주택형만 신청 가능")),
                        tuple(singleParents, List.of("세대원 모두 무주택", "주거약자용 주택형만 신청 가능"))));
        // 주거약자용 주택형만 모집하면 어느 주택형인지 말할 필요가 없다.
        assertThat(only.targets()).singleElement().satisfies(target -> assertThat(target.applicants())
                .extracting(Applicant::names, Applicant::who).containsExactly(
                        tuple(couples, List.of("만 19세 이상")), tuple(singleParents, List.of("세대원 모두 무주택"))));
    }

    private static Applicant only(EligibilityGuide guide) {
        return guide.targets().getFirst().applicants().getFirst();
    }

    private static String income(int percent, String sizeExtra) {
        return "{\"kind\": \"INCOME\", \"scope\": \"HOUSEHOLD\", \"incomeStandard\": \"URBAN_WORKER_MONTHLY_INCOME\","
                + " \"incomeBaseYear\": 2025,"
                + " \"percent\": " + percent + ", \"householdSizeExtraPercent\": [" + sizeExtra + "],"
                + " \"asWritten\": \"월평균소득 기준\"}";
    }

    private static String extra(int householdSize, int percent) {
        return "{\"householdSize\": " + householdSize + ", \"percent\": " + percent + "}";
    }

    private static String route(
            String name, String supplyTarget, List<String> requirements, List<String> qualifications) {
        return "{\"target\": \"" + name + "\", \"supplyTargets\": [\"" + supplyTarget + "\"], \"requirements\": ["
                + String.join(",", requirements) + "], \"qualifications\": [" + String.join(",", qualifications.stream()
                        .map(qualification -> "{\"exactName\": \"" + qualification + "\"}").toList()) + "]}";
    }

    private static String other(String asWritten) {
        return "{\"kind\": \"OTHER\", \"asWritten\": \"" + asWritten + "\"}";
    }

    private static String vulnerable(String name, String requirement) {
        return route(name, "신혼부부", List.of(requirement), List.of("고령자", "장애인"))
                .replace("{\"target\"", "{\"groups\": [\"NEWLYWED\", \"HOUSING_VULNERABLE\"], \"target\"");
    }

    /** 주택형마다 '신혼부부' 대상을 모집하는 공고의 안내. 단지 이름의 '·'은 주택형을 이은 표시가 아니다. */
    private static EligibilityGuide guide(List<String> routes, String... typeLabels) {
        return EligibilityGuide.of(content(List.of(), routes, IntStream.range(0, typeLabels.length).mapToObj(index ->
                new Unit(String.valueOf(index + 1), "광주·전남혁신", typeLabels[index], new BigDecimal("55.9"), null, null, "행복주택",
                        List.of(), List.of(new Target("신혼부부", null, 10)))).toList()), STANDARDS, Map.of());
    }

    private static EligibilityGuide guide(List<String> common, List<String> routes, String... targets) {
        return EligibilityGuide.of(content(common, routes, targets), STANDARDS, Map.of());
    }

    private static EligibilityContent content(List<String> common, List<String> routes, String... targets) {
        return content(common, routes, List.of(new Unit("1", "인천부평", "16A", new BigDecimal("16.37"), null, null, "영구임대",
                List.of(), Stream.of(targets).map(label -> new Target(label, null, 78)).toList())));
    }

    private static EligibilityContent content(List<String> common, List<String> routes, List<Unit> units) {
        Stream<String> evidence = Stream.concat(paths("eligibility.common.requirements", common.size(), 4),
                IntStream.range(0, routes.size()).boxed().flatMap(index ->
                        paths("eligibility.targets[" + index + "].requirements", 10, 5)));
        String extraction = "{\"data\": {\"eligibility\": {\"common\": {\"requirements\": [" + String.join(",", common)
                + "]}, \"targets\": [" + String.join(",", routes) + "]}}, \"evidence\": ["
                + String.join(",", evidence.toList()) + "]}";
        return ExtractedEligibilityDraft.build(new Source(LocalDate.of(2026, 9, 30),
                new Document("notice.pdf", "https://apply.lh.or.kr/notice.pdf", 35, "a".repeat(64)),
                units,
                new ExtractedEligibilityReader(JsonMapper.builder().build()).read(extraction),
                Map.of("URBAN_WORKER_MONTHLY_INCOME:2025", 1L), name -> List.of("51210"))).content();
    }

    private static Stream<String> paths(String prefix, int count, int page) {
        return IntStream.range(0, count).mapToObj(index ->
                "{\"path\": \"" + prefix + "[" + index + "]\", \"page\": " + page
                + ", \"quote\": \"원문\"}");
    }
}
