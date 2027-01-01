package com.toadzip.backend.eligibility;

import static com.toadzip.backend.eligibility.BasicComparisonFixtures.STANDARDS;
import static com.toadzip.backend.eligibility.BasicComparisonFixtures.b;
import static com.toadzip.backend.eligibility.BasicComparisonFixtures.with;
import static com.toadzip.backend.eligibility.domain.ProfileField.APPLICANT_MONTHLY_INCOME;
import static com.toadzip.backend.eligibility.domain.ProfileField.BIRTH_DATE;
import static com.toadzip.backend.eligibility.domain.ProfileField.CHILDREN_COUNT_INCLUDING_FETUS;
import static com.toadzip.backend.eligibility.domain.ProfileField.FAMILY_CAR_VALUE;
import static com.toadzip.backend.eligibility.domain.ProfileField.FAMILY_OWNS_CAR;
import static com.toadzip.backend.eligibility.domain.ProfileField.YOUNGEST_CHILD;
import static com.toadzip.backend.eligibility.domain.ProfileField.FAMILY_TYPE;
import static com.toadzip.backend.eligibility.domain.ProfileField.HAS_CHILDREN_OR_PREGNANCY;
import static com.toadzip.backend.eligibility.domain.ProfileField.HOUSEHOLD_MONTHLY_INCOME;
import static com.toadzip.backend.eligibility.domain.ProfileField.IS_DUAL_INCOME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.toadzip.backend.announcement.supply.domain.SupplyTargetGroup;
import com.toadzip.backend.eligibility.domain.DateEvent;
import com.toadzip.backend.eligibility.domain.EligibilityContent;
import com.toadzip.backend.eligibility.domain.EligibilityContent.ApplicationOption;
import com.toadzip.backend.eligibility.domain.EligibilityContent.Guidance;
import com.toadzip.backend.eligibility.domain.EligibilityContent.GuidanceKind;
import com.toadzip.backend.eligibility.domain.EligibilityContent.RecruitmentStatus;
import com.toadzip.backend.eligibility.domain.EligibilityContent.SupplyTarget;
import com.toadzip.backend.eligibility.domain.EligibilityContentValidator;
import com.toadzip.backend.eligibility.domain.EligibilityDecision;
import com.toadzip.backend.eligibility.domain.EligibilityDecision.Status;
import com.toadzip.backend.eligibility.domain.EligibilityEvaluator;
import com.toadzip.backend.eligibility.domain.EligibilityProfile;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Adjustment;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.AdjustmentKind;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Group;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Qualification;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Quote;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Requirement;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.RequirementKind;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Route;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.Document;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.Source;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.Target;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.Unit;
import com.toadzip.backend.eligibility.domain.InputValue;
import com.toadzip.backend.eligibility.domain.ProfileField;
import com.toadzip.backend.eligibility.domain.ProfileRule;
import com.toadzip.backend.eligibility.domain.RegionMembership;
import com.toadzip.backend.eligibility.exception.EligibilityDraftUnavailableException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** AI 추출 신청자격으로 만든 초안을 실제 판정기에 넣어, 변환이 판정 결과를 넓히거나 좁히지 않는지 본다. */
class ExtractedEligibilityDraftTest {
    private static final LocalDate POSTED = LocalDate.of(2026, 9, 30);
    private static final String COMMON = "eligibility.common";
    private static final String YOUTH = "eligibility.targets[0]";
    private static final String COUPLE = "eligibility.targets[1]";
    private static final String WELFARE = "eligibility.targets[2]";
    private static final String MISSING = "eligibility.targets[3]";

    private final RegionMembership regions = new RegionMembership() {
        public Match match(Set<String> members, String supplied) {
            return members.stream().anyMatch(supplied::startsWith) ? Match.MATCH : Match.NO_MATCH;
        }

        public boolean isKnown(String code) {
            return code != null;
        }
    };

    @Test
    void 청년_나이_경계와_세대_소득_상한을_공고_기준일과_기준표로_판정한다() {
        EligibilityContent content = draft(evidence());

        // 공고 기준일 2026-09-30에 만 39세(1986-10-01생)는 충족, 만 40세(1986-09-30생)는 미충족.
        assertThat(youth(content, with(b(), BIRTH_DATE, LocalDate.of(1986, 10, 1)))).isEqualTo(Status.ELIGIBLE);
        assertThat(youth(content, with(b(), BIRTH_DATE, LocalDate.of(1986, 9, 30)))).isEqualTo(Status.INELIGIBLE);
        // 2025 도시근로자 2인 5,866,270원 × (100% + 2인 가산 10%) = 6,452,897원 이하만 충족.
        assertThat(youth(content, with(b(), HOUSEHOLD_MONTHLY_INCOME, 6_452_897L))).isEqualTo(Status.ELIGIBLE);
        assertThat(youth(content, with(b(), HOUSEHOLD_MONTHLY_INCOME, 6_452_898L))).isEqualTo(Status.INELIGIBLE);
    }

    @Test
    void 면적마다_다른_공통_소득_기준은_그_면적의_공급행에만_건다() {
        // 제9차 장기전세주택2: 60㎡ 이하는 120%, 60㎡ 초과는 150%다. 둘 다 만족해야 한다고 보면 84형에 지원할 수 있는 부부를 떨어뜨린다.
        EligibilityContent content = byArea(List.of(areaUnit("1", "60.00"), areaUnit("2", "84.66")));
        EligibilityProfile between = with(b(), HOUSEHOLD_MONTHLY_INCOME, 8_000_000L);
        validate(content);

        // 2025 도시근로자 2인 5,866,270원 × 120% = 7,039,524원, × 150% = 8,799,405원.
        assertThat(status(content, between, "신청자격 (전용면적 60㎡ 이하)")).isEqualTo(Status.INELIGIBLE);
        assertThat(status(content, between, "신청자격 (전용면적 60㎡ 초과)")).isEqualTo(Status.ELIGIBLE);
        assertThat(units(content, "신청자격 (전용면적 60㎡ 이하)")).containsExactly("unit-1");
        assertThat(units(content, "신청자격 (전용면적 60㎡ 초과)")).containsExactly("unit-2");
        assertThat(status(content, with(b(), HOUSEHOLD_MONTHLY_INCOME, 7_039_524L), "신청자격 (전용면적 60㎡ 이하)"))
                .isEqualTo(Status.ELIGIBLE);
        assertThat(status(content, with(b(), HOUSEHOLD_MONTHLY_INCOME, 8_799_406L), "신청자격 (전용면적 60㎡ 초과)"))
                .isEqualTo(Status.INELIGIBLE);
    }

    @Test
    void 모집하는_집이_한_면적_기준에만_들면_경로를_나누지_않고_그_기준만_건다() {
        EligibilityContent content = byArea(List.of(areaUnit("1", "84.66"), areaUnit("2", "73.96")));

        assertThat(content.paths()).extracting(EligibilityContent.EligibilityPath::label).containsExactly("신청자격");
        assertThat(status(content, with(b(), HOUSEHOLD_MONTHLY_INCOME, 8_000_000L), "신청자격")).isEqualTo(Status.ELIGIBLE);
    }

    @Test
    void 전용면적을_모르는_공급행은_면적별_기준을_직접_확인하게_한다() {
        EligibilityContent content = byArea(List.of(areaUnit("1", "84.66"), areaUnit("2", null)));

        assertThat(status(content, b(), "신청자격 (전용면적 확인 필요)")).isEqualTo(Status.UNDETERMINED);
        assertThat(guidance(content, "direct-path-2-area").items()).containsExactly(
                "(전용면적 60㎡ 이하) 월평균소득의 120% 이하일 것", "(전용면적 60㎡ 초과) 월평균소득의 150% 이하일 것");
    }

    @Test
    void 어느_면적_기준에도_들지_않는_공급행은_기준이_없다고_단정하지_않고_직접_확인하게_한다() {
        Group common = new Group(COMMON, List.of(areaIncome("이하", 120, COMMON + ".requirements[0]")), List.of());
        EligibilityContent content = ExtractedEligibilityDraft.build(source(
                new ExtractedEligibility(common, List.of(), List.of(), evidence(), List.of()),
                List.of(areaUnit("1", "59.55"), areaUnit("2", "84.66")))).content();

        assertThat(status(content, b(), "신청자격 (그 밖의 면적)")).isEqualTo(Status.UNDETERMINED);
        assertThat(units(content, "신청자격 (그 밖의 면적)")).containsExactly("unit-2");
        assertThat(guidance(content, "direct-path-2-area").items())
                .containsExactly("이 면적의 주택에 적용되는 기준(공고문에서 확인)");
    }

    @Test
    void 판정하지_않는_안내만_면적으로_나뉘면_걸리지_않는_공급행의_지원_가능을_막지_않는다() {
        Requirement savings = Requirement.of(RequirementKind.OTHER, null, null, null, null, null, null, null, Map.of(),
                List.of(), null, List.of(), List.of(), List.of(), "(전용면적 60㎡ 초과) 청약통장 가입자일 것",
                COMMON + ".requirements[0]");
        Requirement income = Requirement.of(RequirementKind.INCOME, "HOUSEHOLD", null, null, null,
                "URBAN_WORKER_MONTHLY_INCOME", 2025, 120, Map.of(), List.of(), null, List.of(), List.of(), List.of(),
                "월평균소득의 120% 이하일 것", COMMON + ".requirements[1]");
        EligibilityContent content = ExtractedEligibilityDraft.build(source(
                new ExtractedEligibility(new Group(COMMON, List.of(savings, income), List.of()), List.of(), List.of(), evidence(),
                        List.of()), List.of(areaUnit("1", "59.55"), areaUnit("2", "84.66")))).content();

        assertThat(status(content, with(b(), HOUSEHOLD_MONTHLY_INCOME, 5_000_000L), "신청자격 (그 밖의 면적)"))
                .isEqualTo(Status.ELIGIBLE);
    }

    @Test
    void 대상마다_적은_면적별_소득_기준도_그_면적의_공급행에만_건다() {
        Group route = new Group(YOUTH, List.of(areaIncome("이하", 120, YOUTH + ".requirements[0]"),
                areaIncome("초과", 150, YOUTH + ".requirements[1]")), List.of());
        ExtractedEligibility eligibility = new ExtractedEligibility(new Group(COMMON, List.of(), List.of()),
                List.of(new Route("신혼부부", List.of("일반"), route)), List.of(), evidence(), List.of());
        EligibilityContent content = ExtractedEligibilityDraft.build(
                source(eligibility, List.of(areaUnit("1", "59.55"), areaUnit("2", "84.66")))).content();
        EligibilityProfile between = with(b(), HOUSEHOLD_MONTHLY_INCOME, 8_000_000L);

        assertThat(status(content, between, "신혼부부 (전용면적 60㎡ 이하)")).isEqualTo(Status.INELIGIBLE);
        assertThat(status(content, between, "신혼부부 (전용면적 60㎡ 초과)")).isEqualTo(Status.ELIGIBLE);
    }

    @Test
    void 공급행이_없는_미리보기는_면적별_기준을_모두_보인다() {
        EligibilityContent content = ExtractedEligibilityDraft.preview(source(areaEligibility(), List.of()));

        assertThat(content.paths()).extracting(path -> path.checks().stream().map(check -> check.label()).toList())
                .containsExactly(List.of("(전용면적 60㎡ 이하) 월평균소득의 120% 이하일 것"),
                        List.of("(전용면적 60㎡ 초과) 월평균소득의 150% 이하일 것"));
    }

    @Test
    void 출산자녀_가산을_받을_수_있는_사람은_기본_소득_상한을_넘어도_지원_가능으로_본다() {
        EligibilityContent content = draft(evidence());
        EligibilityProfile overLimit = with(b(), HOUSEHOLD_MONTHLY_INCOME, 6_452_898L);

        // 가산 기준 금액이 추출 결과에 없어, 가산을 받을 수 있는 사람은 지원해 볼 만한 사람으로 본다.
        assertThat(youth(content, with(overLimit, HAS_CHILDREN_OR_PREGNANCY, true))).isEqualTo(Status.ELIGIBLE);
        assertThat(youth(content, with(overLimit, HAS_CHILDREN_OR_PREGNANCY, false))).isEqualTo(Status.INELIGIBLE);
        assertThat(youth(content, with(with(overLimit, FAMILY_TYPE, "SINGLE_PARENT"), HAS_CHILDREN_OR_PREGNANCY, true)))
                .isEqualTo(Status.ELIGIBLE);
        // 미혼은 출산자녀 가산 대상이 아니라 기본 상한으로 판정한다.
        assertThat(youth(content, with(overLimit, FAMILY_TYPE, "UNMARRIED"))).isEqualTo(Status.INELIGIBLE);
        // 가산 대상인지 알 입력이 없으면 미충족으로 돌려보내지 않고 그 입력을 요청한다.
        EligibilityDecision.OptionDecision noFamilyType = option(content, without(overLimit, FAMILY_TYPE), "청년");
        assertThat(noFamilyType.status()).isEqualTo(Status.UNDETERMINED);
        assertThat(noFamilyType.missingInputs()).contains(FAMILY_TYPE);
        EligibilityDecision.OptionDecision noChildren = option(content, without(overLimit, HAS_CHILDREN_OR_PREGNANCY), "청년");
        assertThat(noChildren.status()).isEqualTo(Status.UNDETERMINED);
        assertThat(noChildren.missingInputs()).contains(HAS_CHILDREN_OR_PREGNANCY);
        // 가산 기준이 다르다는 것은 판정을 막지 않는 목록으로 알린다.
        assertThat(guidance(content, "list-common").items()).contains(
                "출산자녀 가구는 소득 기준이 더 높아요. 얼마나 높은지는 공고문에서 확인해 주세요.");
    }

    @Test
    void 워커가_판정에_쓸_요건을_잃었다고_표시한_요건은_지원_가능으로_확정하지_않는다() {
        // 경로를 나누지 못한 공고의 경로별 요건(19~39세, 65세 이상)이나 모델이 빠뜨린 요건 자리다. 목록으로 돌리면
        // 남은 공통 조건만으로 50세도 지원 가능이 된다.
        EligibilityContent content = draft(evidence(), List.of(requirement(RequirementKind.UNRESOLVED, null, null,
                "신청 대상마다 다른 요건이 있습니다. 공고문에서 신청자격을 확인해 주세요.")));

        assertThat(youth(content, b())).isEqualTo(Status.UNDETERMINED);
        Guidance direct = guidance(content, "direct-path-1");
        assertThat(direct.kind()).isEqualTo(GuidanceKind.REQUIRED_QUALIFICATION);
        assertThat(direct.items()).containsExactly("신청 대상마다 다른 요건이 있습니다. 공고문에서 신청자격을 확인해 주세요.");
    }

    @Test
    void 이전_워커가_빠진_요건_자리에_둔_OTHER_문구도_지원_가능으로_확정하지_않는다() {
        // UNRESOLVED 전의 워커는 같은 자리에 이 문구를 OTHER로 두었다. 다시 추출하지 않은 결과로 초안을 만들어도 목록으로 새면 안 된다.
        String earlier = "모델 응답에서 빠진 요건이 있습니다. 공고문에서 신청자격을 확인해 주세요.";
        EligibilityContent content = draft(evidence(), List.of(requirement(RequirementKind.OTHER, null, null, earlier)));

        assertThat(youth(content, b())).isEqualTo(Status.UNDETERMINED);
        assertThat(guidance(content, "direct-path-1").items()).containsExactly(earlier);
    }

    @Test
    void 조건으로_바꾸지_못한_요건은_판정을_막지_않고_목록에_둔다() {
        EligibilityContent content = draft(evidence());

        // 워커가 비운 자산 상한도, 입력으로 판정할 수 없는 청약통장(기타)도 판정을 막지 않는 목록으로만 둔다.
        assertThat(status(content, b(), "신혼부부")).isEqualTo(Status.ELIGIBLE);
        assertThat(content.guidances()).extracting(Guidance::id).doesNotContain("direct-path-2");
        Guidance listed = guidance(content, "list-path-2");
        assertThat(listed.kind()).isEqualTo(GuidanceKind.REQUIRED_CHECK);
        assertThat(listed.items()).containsExactlyInAnyOrder("자산: 총자산 34,500만원 이하", "입주 전까지 주택청약종합저축 가입");
    }

    @Test
    void 입력으로_판정할_수_없는_세세한_요건은_목록으로만_보이고_판정을_막지_않는다() {
        EligibilityContent content = draft(evidence(), List.of(requirement(RequirementKind.OTHER, null, YOUTH + ".requirements[1]",
                "같은 세대별 주민등록표상에 세대원으로 등재되어 있을 것")));

        EligibilityDecision.OptionDecision youth = option(content, b(), "청년");
        assertThat(youth.status()).isEqualTo(Status.ELIGIBLE);
        assertThat(youth.reminderGuidanceIds()).contains("list-path-1");
        assertThat(youth.directCheckGuidanceIds()).isEmpty();
        assertThat(guidance(content, "list-path-1").evidenceIds()).containsExactly(
                content.evidences().stream().filter(item -> item.location().equals(YOUTH + ".requirements[1]"))
                        .findFirst().orElseThrow().id());
    }

    @Test
    void 계약에_없는_종류의_요건은_판정을_막지_않고_목록으로만_보인다() {
        // 워커가 서버가 모르는 종류를 보내도 받을 사람을 떨어뜨리지 않는다. 기타(OTHER) 요건과 같은 자리에 원문만 보인다.
        EligibilityContent content = draft(evidence(), List.of(requirement(RequirementKind.UNKNOWN, null,
                YOUTH + ".requirements[1]", "반려동물을 기르는 자")));

        EligibilityDecision.OptionDecision youth = option(content, b(), "청년");
        assertThat(youth.status()).isEqualTo(Status.ELIGIBLE);
        assertThat(youth.directCheckGuidanceIds()).isEmpty();
        assertThat(guidance(content, "list-path-1").items()).containsExactly("반려동물을 기르는 자");
    }

    @Test
    void 계약에_없는_종류의_요건에_원문이_없으면_기타_요건처럼_적는다() {
        // 원문 없는 기타 요건은 종류 이름(OTHER)이 문구다. 서버만 아는 이름(UNKNOWN)이 화면에 보이지 않게 같은 이름을 쓴다.
        EligibilityContent content = draft(evidence(), List.of(requirement(RequirementKind.UNKNOWN, null,
                YOUTH + ".requirements[1]", null)));

        assertThat(guidance(content, "list-path-1").items()).containsExactly("OTHER");
    }

    @Test
    void 계약에_없는_종류의_가산은_기본_기준으로_판정하고_그_밖의_가산으로_알린다() {
        Requirement assets = Requirement.of(RequirementKind.ASSETS, "HOUSEHOLD", null, null, null, null, null, null,
                Map.of(), List.of(new Adjustment(AdjustmentKind.UNKNOWN, "국가유공자 10% 가산")), 345_000_000L, List.of(),
                List.of(), List.of(), "총자산 34,500만원 이하", YOUTH + ".requirements[1]");
        EligibilityContent content = draft(evidence(), List.of(assets));

        assertThat(content.paths().getFirst().checks()).extracting(EligibilityContent.ProfileCheck::rule)
                .contains(new ProfileRule.MoneyCeiling(ProfileField.FAMILY_TOTAL_ASSETS, 345_000_000L));
        assertThat(guidance(content, "list-path-1").items())
                .containsExactly("그 밖의 가구는 자산 기준이 더 높아요. 얼마나 높은지는 공고문에서 확인해 주세요.");
    }

    static Stream<Arguments> listedRequirementTexts() {
        return Stream.of(
                Arguments.of(RequirementKind.ASSETS, "APPLICANT", 250_000_000L, "본인 총자산 25,000만원 이하",
                        "본인 자산을 모두 합쳐 2억 5,000만원 이하"),
                Arguments.of(RequirementKind.ASSETS, "HOUSEHOLD", 300_000_000L, "총자산 30,000만원 이하",
                        "세대원 자산을 모두 합쳐 3억원 이하"),
                Arguments.of(RequirementKind.CAR_VALUE, "APPLICANT", 37_080_000L, "자동차가액 3,708만원 이하",
                        "본인이 가진 자동차 가액이 3,708만원 이하"),
                Arguments.of(RequirementKind.CAR_VALUE, "HOUSEHOLD", 37_080_000L, "자동차가액 3,708만원 이하",
                        "세대원이 가진 자동차 가액이 3,708만원 이하"),
                // 부모 자산은 입력받지 않아 판정하지 않는다. 금액 줄에는 누구 자산인지 없으므로 문구에 부모를 밝힌다.
                Arguments.of(RequirementKind.ASSETS, "APPLICANT_AND_PARENTS", 345_000_000L,
                        "총자산 34,500만원 이하, 자동차 4,542만원 이하", "본인과 부모 자산을 모두 합쳐 3억 4,500만원 이하"),
                Arguments.of(RequirementKind.CAR_VALUE, "APPLICANT_AND_PARENTS", 45_420_000L,
                        "총자산 34,500만원 이하, 자동차 4,542만원 이하", "본인과 부모가 가진 자동차 가액이 4,542만원 이하"),
                Arguments.of(RequirementKind.NO_HOUSE, "APPLICANT", null, "본인이 무주택자일 것", "본인 무주택"),
                Arguments.of(RequirementKind.NO_CAR, "HOUSEHOLD", null, "세대구성원 전원이 자동차를 소유하지 않을 것",
                        "세대원 모두 자동차 없음"),
                Arguments.of(RequirementKind.NO_CAR, "APPLICANT", null, "본인이 자동차를 소유하지 않을 것", "본인 자동차 없음"));
    }

    @ParameterizedTest
    @MethodSource("listedRequirementTexts")
    void 목록으로_둔_무주택_자동차_자산_요건은_판정_조건을_짧은_문구로_쓴다(RequirementKind kind, String scope, Long maximumKrw,
            String asWritten, String expected) {
        // 근거 쪽에서 문구를 찾지 못한 요건이라 판정하지 않고 목록으로만 둔다(evidence()에 requirements[2] 인용이 없다).
        Requirement unquoted = Requirement.of(kind, scope, null, null, null, null, null, null, Map.of(), List.of(),
                maximumKrw, List.of(), List.of(), List.of(), asWritten, YOUTH + ".requirements[2]");
        EligibilityContent content = draft(evidence(), List.of(unquoted));

        assertThat(guidance(content, "list-path-1").items()).containsExactly(expected);
    }

    @Test
    void 원문에서_찾지_못한_요건은_입력으로_판정할_조건이어도_목록으로만_둔다() {
        // 근거 쪽에서 문구를 찾지 못해 근거가 없는 자산 요건이다(evidence()에 requirements[2] 인용이 없다).
        Requirement unquoted = Requirement.of(RequirementKind.ASSETS, "HOUSEHOLD", null, null, null, null, null, null, Map.of(),
                List.of(), 345_000_000L, List.of(), List.of(), List.of(), "총자산 34,500만원 이하", YOUTH + ".requirements[2]");
        EligibilityContent content = draft(evidence(), List.of(unquoted));

        assertThat(youth(content, b())).isEqualTo(Status.ELIGIBLE);
        // 상한 금액을 아는 자산 요건은 원문 조각 대신 값으로 쓴다.
        assertThat(guidance(content, "list-path-1").items()).containsExactly("세대원 자산을 모두 합쳐 3억 4,500만원 이하");
        assertThat(content.paths().getFirst().checks()).extracting(EligibilityContent.ProfileCheck::label)
                .containsExactly("만 19세 이상 39세 이하");
    }

    @Test
    void 판정_조건이_같은_요건은_한_줄로_두고_근거를_함께_남긴다() {
        // 공고문이 '공고일 현재 무주택'과 '입주 시까지 무주택 유지'를 따로 적어 추출도 둘로 나눈 경우다. 두 줄로 보이면 같은 줄이 반복된다.
        Map<String, Quote> quotes = evidence();
        quotes.put(YOUTH + ".requirements[2]", new Quote(3, "원문 " + YOUTH + ".requirements[2]"));
        // 공통 조건(세대 무주택)과 겹치지 않게 본인 무주택으로 둔다.
        EligibilityContent content = draft(quotes, List.of(
                requirement(RequirementKind.NO_HOUSE, "APPLICANT", YOUTH + ".requirements[1]", "공고일 현재 무주택자"),
                requirement(RequirementKind.NO_HOUSE, "APPLICANT", YOUTH + ".requirements[2]", "입주 시까지 무주택자 유지")));

        List<EligibilityContent.ProfileCheck> checks = content.paths().getFirst().checks();
        assertThat(checks).extracting(EligibilityContent.ProfileCheck::label)
                .containsExactly("만 19세 이상 39세 이하", "공고일 현재 무주택자");
        assertThat(checks.get(1).evidenceIds()).hasSize(2).doesNotHaveDuplicates();
        assertThat(youth(content, with(b(), ProfileField.APPLICANT_OWNS_HOUSE, true))).isEqualTo(Status.INELIGIBLE);
    }

    @Test
    void 공통_조건과_판정이_같은_경로_요건은_경로에_다시_두지_않는다() {
        EligibilityContent content = draft(evidence(), List.of(
                requirement(RequirementKind.NO_HOUSE, "HOUSEHOLD", YOUTH + ".requirements[1]", "무주택세대구성원 유지")));

        assertThat(content.commonChecks()).extracting(EligibilityContent.ProfileCheck::label).contains("무주택세대구성원");
        assertThat(content.paths().getFirst().checks()).extracting(EligibilityContent.ProfileCheck::label)
                .containsExactly("만 19세 이상 39세 이하");
        assertThat(youth(content, with(b(), ProfileField.FAMILY_OWNS_HOUSE, true))).isEqualTo(Status.INELIGIBLE);
    }

    @Test
    void 목록은_값으로_뜻이_분명한_요건을_짧게_쓰고_이미_판정하는_요건과_가리키는_내용이_빠진_조각은_두지_않는다() {
        // 314 공고처럼 원문 대조로 뜻을 확인하지 못한 요건이 공고문 조각 그대로 목록에 붙어 읽히지 않던 경우다.
        Map<String, Quote> quotes = evidence();
        for (int index = 1; index <= 4; index++) {
            quotes.put(YOUTH + ".requirements[" + index + "]", new Quote(3, "원문 " + YOUTH + ".requirements[" + index + "]"));
        }
        Requirement keepNoHouse = requirement(RequirementKind.NO_HOUSE, "HOUSEHOLD", YOUTH + ".requirements[1]",
                "입주자모집공고일로부터 입주 시까지 무주택세대구성원을 유지해야 하며");
        // 314처럼 출산자녀 가산이 붙은 자동차가액이다. 가산을 넣은 조건은 선택 조건이 되지만 문구는 기본 기준으로 쓴다.
        Requirement car = Requirement.of(RequirementKind.CAR_VALUE, "HOUSEHOLD", null, null, null, null, null, null, Map.of(),
                List.of(new Adjustment(AdjustmentKind.CHILDBIRTH, "출산자녀 2인 이상 20%p 가산, 출산자녀 1인 10%p 가산")),
                45_420_000L, List.of(), List.of(), List.of(),
                "자동차가액 세대구성원 전원이 보유하고 있는 개별 자동차가액 ( 4,542 )만원 이하", YOUTH + ".requirements[2]");
        Requirement foreigner = requirement(RequirementKind.OTHER, null, YOUTH + ".requirements[3]", "외국인은 신청 불가합니다.");
        Requirement minor = requirement(RequirementKind.OTHER, null, YOUTH + ".requirements[4]",
                "아래의 어느 하나에 해당하는 경우에는 미성년자도 공급 신청 가능합니다.");
        Source base = source(quotes, null, List.of(keepNoHouse, car, foreigner, minor));
        Set<String> unconfirmed = Set.of(YOUTH + ".requirements[1]", YOUTH + ".requirements[2]");
        Source automatic = new Source(base.referenceDate(), base.document(), base.units(), base.eligibility(),
                base.incomeTables(), base.regionCodes(), path -> !unconfirmed.contains(path));
        EligibilityContent content = ExtractedEligibilityDraft.build(automatic).content();
        validate(content);

        // 세대 무주택은 공통 조건으로 이미 판정하므로 다시 두지 않는다.
        assertThat(guidance(content, "list-path-1").items())
                .containsExactly("세대원이 가진 자동차는 한 대씩 따져 모두 가액이 4,542만원 이하 (출산자녀 가구는 기준이 더 높아요)",
                        "외국인은 신청 불가합니다.");
        assertThat(youth(content, with(b(), ProfileField.FAMILY_OWNS_HOUSE, true))).isEqualTo(Status.INELIGIBLE);
    }

    @Test
    void 목록은_신청을_막는_조각과_원문에_없는_금액은_원문대로_두고_같은_범위에서_판정하는_요건은_다시_두지_않는다() {
        Map<String, Quote> quotes = evidence();
        for (int index = 1; index <= 4; index++) {
            quotes.put(YOUTH + ".requirements[" + index + "]", new Quote(3, "원문 " + YOUTH + ".requirements[" + index + "]"));
        }
        Requirement judgedHouse = requirement(RequirementKind.NO_HOUSE, "APPLICANT", YOUTH + ".requirements[1]", "공고일 현재 무주택자");
        Requirement keepHouse = requirement(RequirementKind.NO_HOUSE, "APPLICANT", YOUTH + ".requirements[2]", "입주 시까지 무주택 유지");
        // 추출 금액(5,000만원)이 원문(4,542만원)과 다르다. 확인하지 못한 값을 깔끔한 문장으로 바꿔 보이지 않는다.
        Requirement wrongCar = Requirement.of(RequirementKind.CAR_VALUE, "HOUSEHOLD", null, null, null, null, null, null, Map.of(), List.of(),
                50_000_000L, List.of(), List.of(), List.of(), "자동차가액 4,542만원 이하", YOUTH + ".requirements[3]");
        Requirement restricting = requirement(RequirementKind.OTHER, null, YOUTH + ".requirements[4]",
                "다음 각 호의 어느 하나에 해당하는 자는 신청할 수 없습니다.");
        // 가산이 붙은 금액은 기본 기준이라 더 높은 기준을 받는 가구를 함께 적는다. 2,450만원의 450은 450만원과 맞추지 않는다.
        quotes.put(YOUTH + ".requirements[5]", new Quote(3, "원문 " + YOUTH + ".requirements[5]"));
        quotes.put(YOUTH + ".requirements[6]", new Quote(3, "원문 " + YOUTH + ".requirements[6]"));
        Requirement raisedAssets = Requirement.of(RequirementKind.ASSETS, "HOUSEHOLD", null, null, null, null, null, null, Map.of(),
                List.of(new Adjustment(AdjustmentKind.DISABILITY, "장애인 가구 10% 가산")), 345_000_000L, List.of(), List.of(), List.of(),
                "총자산 34,500만원 이하", YOUTH + ".requirements[5]");
        Requirement partialAmount = Requirement.of(RequirementKind.CAR_VALUE, "APPLICANT", null, null, null, null, null, null, Map.of(),
                List.of(), 4_500_000L, List.of(), List.of(), List.of(), "자동차가액 2,450만원 이하", YOUTH + ".requirements[6]");
        Source base = source(quotes, null, List.of(judgedHouse, keepHouse, wrongCar, restricting, raisedAssets, partialAmount));
        Set<String> unconfirmed = Set.of(YOUTH + ".requirements[2]", YOUTH + ".requirements[3]",
                YOUTH + ".requirements[5]", YOUTH + ".requirements[6]");
        Source automatic = new Source(base.referenceDate(), base.document(), base.units(), base.eligibility(),
                base.incomeTables(), base.regionCodes(), path -> !unconfirmed.contains(path));
        EligibilityContent content = ExtractedEligibilityDraft.build(automatic).content();
        validate(content);

        assertThat(content.paths().getFirst().checks()).extracting(EligibilityContent.ProfileCheck::label)
                .containsExactly("만 19세 이상 39세 이하", "공고일 현재 무주택자");
        assertThat(guidance(content, "list-path-1").items()).containsExactly(
                "자동차가액: 자동차가액 4,542만원 이하", "다음 각 호의 어느 하나에 해당하는 자는 신청할 수 없습니다.",
                "세대원 자산을 모두 합쳐 3억 4,500만원 이하 (장애인 등 가구는 기준이 더 높아요)",
                "자동차가액: 자동차가액 2,450만원 이하");
    }

    @Test
    void 어느_경로도_잇지_못한_일반_대상은_공통_요건으로_판정하고_잇지_못한_경로의_요건은_목록으로_보인다() {
        Route elderly = new Route("고령자", List.of("고령자"), new Group(YOUTH, List.of(age(YOUTH + ".requirements[0]")), List.of()));
        EligibilityContent content = draft(evidence(), List.of(elderly), List.of(new Target("일반", 10)));

        assertThat(content.paths()).extracting(EligibilityContent.EligibilityPath::label).containsExactly("일반");
        // '일반'은 대상 해당을 따로 묻지 않는다. 공통 요건(무주택·소득)만으로 판정한다.
        assertThat(status(content, b(), "일반")).isEqualTo(Status.ELIGIBLE);
        assertThat(status(content, with(b(), ProfileField.FAMILY_OWNS_HOUSE, true), "일반")).isEqualTo(Status.INELIGIBLE);
        assertThat(guidance(content, "list-common").items()).contains("'고령자' 대상 · 나이: 만 19세 이상 39세 이하");
    }

    @Test
    void 자동_공개에서_원문으로_뜻을_확인하지_못한_요건은_판정하지_않고_근거와_함께_목록으로만_둔다() {
        String income = COMMON + ".requirements[1]";
        Source base = source(evidence(), null, List.of());
        Source automatic = new Source(base.referenceDate(), base.document(), base.units(), base.eligibility(),
                base.incomeTables(), base.regionCodes(), path -> !path.equals(income));
        EligibilityContent content = ExtractedEligibilityDraft.build(automatic).content();
        validate(content);

        // 소득은 판정하지 않아 상한을 넘어도 지원 가능이다. 확인한 무주택 요건은 그대로 판정한다.
        assertThat(youth(content, with(b(), HOUSEHOLD_MONTHLY_INCOME, 6_452_898L))).isEqualTo(Status.ELIGIBLE);
        assertThat(youth(content, with(b(), ProfileField.FAMILY_OWNS_HOUSE, true))).isEqualTo(Status.INELIGIBLE);
        Guidance listed = guidance(content, "list-common");
        assertThat(listed.items()).containsExactly("소득: 전년도 도시근로자 가구원수별 월평균소득 100% 이하");
        assertThat(listed.evidenceIds()).containsExactly(content.evidences().stream()
                .filter(item -> item.location().equals(income)).findFirst().orElseThrow().id());
        // 관리자 보정(경로를 가리지 않는 Source)은 같은 소득 요건을 판정한다.
        EligibilityProfile overLimit = with(b(), HOUSEHOLD_MONTHLY_INCOME, 6_452_898L);
        assertThat(youth(draft(evidence()), overLimit)).isEqualTo(Status.INELIGIBLE);
    }

    @Test
    void 자동_공개에서_확인하지_못한_선택_요건은_선택지_전체를_판정하지_않고_목록으로_둔다() {
        // 워커는 선택지를 하나씩 묻고, 하나라도 확인하지 못하면 선택 요건(부모) 경로를 낸다.
        String anyOf = YOUTH + ".requirements[1]";
        Requirement marriedOrChild = Requirement.of(RequirementKind.ANY_OF, null, null, null, null, null, null, null, Map.of(),
                List.of(), null, List.of(), List.of(), List.of(
                        Requirement.of(RequirementKind.MARRIAGE_PERIOD, null, null, 7, null, null, null, null, Map.of(), List.of(), null,
                                List.of(), List.of(), List.of(), "혼인기간 7년 이내", anyOf + ".options[0]"),
                        Requirement.of(RequirementKind.AGE, "YOUNGEST_CHILD", null, 6, null, null, null, null, Map.of(), List.of(), null,
                                List.of(), List.of(), List.of(), "6세 이하 자녀를 둔 자", anyOf + ".options[1]")),
                "혼인기간 7년 이내 또는 6세 이하 자녀를 둔 자", anyOf);
        Source base = source(evidence(), null, List.of(marriedOrChild));
        Source automatic = new Source(base.referenceDate(), base.document(), base.units(), base.eligibility(),
                base.incomeTables(), base.regionCodes(), path -> !path.equals(anyOf));
        EligibilityContent content = ExtractedEligibilityDraft.build(automatic).content();
        validate(content);

        assertThat(content.paths().getFirst().checks()).extracting(EligibilityContent.ProfileCheck::label)
                .containsExactly("만 19세 이상 39세 이하");
        assertThat(guidance(content, "list-path-1").items()).containsExactly("혼인기간 7년 이내 또는 6세 이하 자녀를 둔 자");
        // 관리자 보정은 같은 선택 요건을 판정한다.
        assertThat(draft(evidence(), List.of(marriedOrChild)).paths().getFirst().checks()).hasSize(2);
    }

    @Test
    void 알아볼_입력이_없는_가산은_기본_기준으로_판정하고_가산을_목록에_알린다() {
        EligibilityContent content = draft(evidence(), List.of(Requirement.of(RequirementKind.INCOME, "HOUSEHOLD", null, null, null,
                "URBAN_WORKER_MONTHLY_INCOME", 2025, 100, Map.of(), List.of(new Adjustment(AdjustmentKind.DISABILITY, null)), null, List.of(), List.of(),
                List.of(), "월평균소득 100% 이하(장애인 120%)", YOUTH + ".requirements[1]")));

        // 2인 기본 상한 5,866,270원 기준으로 판정한다. 장애인 가산 대상은 목록의 안내로 확인한다.
        assertThat(youth(content, with(b(), HOUSEHOLD_MONTHLY_INCOME, 5_800_000L))).isEqualTo(Status.ELIGIBLE);
        assertThat(youth(content, with(b(), HOUSEHOLD_MONTHLY_INCOME, 5_900_000L))).isEqualTo(Status.INELIGIBLE);
        assertThat(guidance(content, "list-path-1").items())
                .containsExactly("장애인 등 가구는 소득 기준이 더 높아요. 얼마나 높은지는 공고문에서 확인해 주세요.");
    }

    @Test
    void 미성년자를_받는_예외가_있는_성년_요건은_성인을_그대로_판정하고_미성년자는_미충족_대신_확인하게_한다() {
        Requirement adult = Requirement.of(RequirementKind.AGE, "APPLICANT", 19, null, null, null, null, null, Map.of(),
                List.of(new Adjustment(AdjustmentKind.OTHER, "단, 아래의 경우 세대주인 미성년자도 신청 가능합니다.")), null,
                List.of(), List.of(), List.of(), "미성년자(19세 미만)는 공급 신청할 수 없습니다.", MISSING + ".requirements[0]");
        Map<String, Quote> quotes = evidence();
        quotes.put(MISSING + ".requirements[0]", new Quote(3, "미성년자(19세 미만)는 공급 신청할 수 없습니다."));
        EligibilityContent content = draft(quotes, List.of(new Route("일반", List.of("청년"),
                new Group(MISSING, List.of(adult), List.of()))), List.of(new Target("청년", 10)));
        // 입력은 오늘 만 19세 이상만 받지만 공고 기준일에는 만 18세였을 수 있다.
        EligibilityProfile minor = with(b(), BIRTH_DATE, LocalDate.of(2007, 10, 1));

        EligibilityDecision.OptionDecision adults = option(content, with(b(), BIRTH_DATE, LocalDate.of(2007, 9, 30)), "일반");
        assertThat(adults.status()).isEqualTo(Status.ELIGIBLE);
        assertThat(adults.directCheckGuidanceIds()).doesNotContain("check-path-1");
        // 예외에 드는 미성년자는 일부라 지원 가능으로 확정하지 않는다.
        assertThat(option(content, minor, "일반").status()).isEqualTo(Status.UNDETERMINED);
        assertThat(option(content, minor, "일반").directCheckGuidanceIds()).contains("check-path-1");
        EligibilityDecision.OptionDecision unknown = option(content, without(b(), BIRTH_DATE), "일반");
        assertThat(unknown.status()).isEqualTo(Status.UNDETERMINED);
        assertThat(unknown.missingInputs()).containsExactly(BIRTH_DATE);
        // 기준이 높아지는 가산이 아니라서 '기준이 더 높아요' 안내를 만들지 않는다.
        assertThat(content.guidances()).flatExtracting(Guidance::items).noneMatch(item -> item.contains("기준이 더 높아요")
                && item.contains("나이"));
    }

    @Test
    void 출산자녀_가산_비율을_읽어_출산자녀_수별로_높아진_자동차가액_기준으로_판정한다() {
        // 인천논현2단지 국민임대 공고문: 자동차가액 4,542만원 이하, 자산기준 출산자녀 2인 이상 20%·1인 10% 가산.
        EligibilityContent content = draft(evidence(), List.of(carValue("출산자녀 2인 이상 20% 가산, 출산자녀 1인 10% 가산")));
        EligibilityProfile owner = with(b(), FAMILY_OWNS_CAR, true);
        EligibilityProfile oneBirth = withChildren(owner, 1L, LocalDate.of(2024, 5, 1));
        EligibilityProfile twoBirths = withChildren(owner, 2L, LocalDate.of(2024, 5, 1));

        assertThat(youth(content, with(owner, FAMILY_CAR_VALUE, 45_420_000L))).isEqualTo(Status.ELIGIBLE);
        assertThat(youth(content, with(owner, FAMILY_CAR_VALUE, 45_430_000L))).isEqualTo(Status.INELIGIBLE);
        // 1명: 4,542만원 × 110% = 4,996.2만원 → 만원 단위 올림 4,997만원.
        assertThat(youth(content, with(oneBirth, FAMILY_CAR_VALUE, 49_970_000L))).isEqualTo(Status.ELIGIBLE);
        assertThat(youth(content, with(oneBirth, FAMILY_CAR_VALUE, 49_980_000L))).isEqualTo(Status.INELIGIBLE);
        // 2명 이상: 4,542만원 × 120% = 5,450.4만원 → 5,451만원.
        assertThat(youth(content, with(twoBirths, FAMILY_CAR_VALUE, 54_510_000L))).isEqualTo(Status.ELIGIBLE);
        assertThat(youth(content, with(twoBirths, FAMILY_CAR_VALUE, 54_520_000L))).isEqualTo(Status.INELIGIBLE);
        // 막내가 출산자녀 기준일(2023.3.28.)보다 한참 전에 태어났으면 출산자녀 가산을 받지 않는다.
        EligibilityProfile older = withChildren(owner, 2L, LocalDate.of(2019, 1, 1));
        assertThat(youth(content, with(older, FAMILY_CAR_VALUE, 49_000_000L))).isEqualTo(Status.INELIGIBLE);
        // 계산한 가산은 '공고문에서 확인'으로 따로 알리지 않는다.
        assertThat(content.guidances()).noneMatch(guidance -> guidance.id().equals("list-path-1"));
    }

    @Test
    void 출산자녀_가산_비율은_소득_기준에_퍼센트포인트로_더한다() {
        EligibilityContent content = draft(evidence(), List.of(Requirement.of(RequirementKind.INCOME, "HOUSEHOLD", null, null, null,
                "URBAN_WORKER_MONTHLY_INCOME", 2025, 100, Map.of(2L, 10), List.of(new Adjustment(AdjustmentKind.CHILDBIRTH,
                        "출산자녀 수 가산항목 및 비율 : 출산자녀 2인 이상 20% 가산, 출산자녀 1인 10% 가산")), null, List.of(),
                List.of(), List.of(), "월평균소득 100% 이하", YOUTH + ".requirements[1]")));
        EligibilityProfile oneBirth = withChildren(b(), 1L, LocalDate.of(2025, 1, 1));

        // 공통 소득 조건(가산 원문 없음)은 자녀가 있는 부부를 넓게 충족으로 보므로, 청년 경로의 소득 조건이 판정을 가른다.
        // 2인 5,866,270원 × (100% + 2인 10%p + 출산자녀 1명 10%p) = 7,039,524원.
        assertThat(youth(content, with(oneBirth, HOUSEHOLD_MONTHLY_INCOME, 7_039_524L))).isEqualTo(Status.ELIGIBLE);
        assertThat(youth(content, with(oneBirth, HOUSEHOLD_MONTHLY_INCOME, 7_039_525L))).isEqualTo(Status.INELIGIBLE);
    }

    @Test
    void 출산자녀_가산_비율은_출산자녀_문구에서만_읽는다() {
        assertThat(ExtractedEligibilityDraft.childbirthPercents("출산자녀 2인 이상 20% 가산, 출산자녀 1인 10% 가산"))
                .containsExactly(Map.entry(1, 10), Map.entry(2, 20));
        // 한 명당 비율이면 최대 2자녀까지 센다.
        assertThat(ExtractedEligibilityDraft.childbirthPercents("출산자녀 1명당 10%p 가산"))
                .containsExactly(Map.entry(1, 10), Map.entry(2, 20));
        // 쉼표 뒤 칸에 '자녀'가 다시 적히지 않아도 출산자녀 비율이면 읽는다(2자녀 가구가 1명 비율만 받지 않게).
        assertThat(ExtractedEligibilityDraft.childbirthPercents("출산자녀 수 가산항목 및 비율 : 1인 10%, 2인 이상 20%"))
                .containsExactly(Map.entry(1, 10), Map.entry(2, 20));
        assertThat(ExtractedEligibilityDraft.childbirthPercents("1인 가구 20% 가산, 출산자녀 1인 10% 가산"))
                .containsExactly(Map.entry(1, 10));
        assertThat(ExtractedEligibilityDraft.childbirthPercents("1인 가구 20% 가산, 2인 가구 10% 가산")).isEmpty();
        assertThat(ExtractedEligibilityDraft.childbirthPercents("월평균 소득('23년 3월 28일 이후 출생한 자녀가 있는 가구)"))
                .isEmpty();
        assertThat(ExtractedEligibilityDraft.childbirthPercents(null)).isEmpty();
    }

    @Test
    void 출산자녀_가산_비율을_읽지_못하면_자녀가_있는_가구를_넓게_보고_목록에_알린다() {
        EligibilityContent content = draft(evidence(), List.of(carValue("출산가구 자산 기준표 참조")));
        EligibilityProfile parent = with(withChildren(b(), 1L, LocalDate.of(2024, 5, 1)), FAMILY_OWNS_CAR, true);

        assertThat(youth(content, with(parent, FAMILY_CAR_VALUE, 60_000_000L))).isEqualTo(Status.ELIGIBLE);
        assertThat(guidance(content, "list-path-1").items())
                .containsExactly("출산자녀 가구는 자동차가액 기준이 더 높아요. 얼마나 높은지는 공고문에서 확인해 주세요.");
    }

    @Test
    void 이름도_대상도_없는_경로는_잇지_못한_경로로_알리고_안내에_null을_쓰지_않는다() {
        Route youth = new Route("청년", List.of("청년"), new Group(YOUTH, List.of(age(YOUTH + ".requirements[0]")), List.of()));
        Route nameless = new Route(null, List.of(), new Group(YOUTH, List.of(), List.of()));
        Source base = source(evidence(), null, List.of());
        ExtractedEligibility eligibility = new ExtractedEligibility(base.eligibility().common(), List.of(youth, nameless),
                List.of(), evidence(), List.of());
        var built = ExtractedEligibilityDraft.build(new Source(base.referenceDate(), base.document(),
                List.of(unit("1", new Target("청년", 10))), eligibility, base.incomeTables(), base.regionCodes()));
        validate(built.content());

        assertThat(built.content().paths()).extracting(EligibilityContent.EligibilityPath::label).containsExactly("청년");
        assertThat(built.notices()).containsExactly("공급대상과 잇지 못한 신청자격 경로: 이름 없는 경로");
    }

    @Test
    void 법정_자격_목록은_자격마다_경로를_나누고_공급대상과_이은_경로만_만든다() {
        EligibilityContent content = draft(evidence());

        assertThat(content.paths()).extracting(EligibilityContent.EligibilityPath::label).containsExactly(
                "청년", "신혼부부", "주거급여 수급자", "생계급여 수급자");
        assertThat(content.paths().subList(2, 4)).allSatisfy(path -> assertThat(path.qualificationIds()).hasSize(1));
        assertThat(content.metadata().scopeNote()).doesNotContain("AI").doesNotContain("잇지 못한");
        assertThat(build(evidence()).notices()).containsExactly("공급대상과 잇지 못한 신청자격 경로: 사라진 대상");
        // 모집수 0인 대상(2번 공급행의 청년)은 선택지가 없고, 모집수를 모르는 대상(2번 공급행의 신혼부부)은 UNKNOWN이다.
        assertThat(content.options()).extracting(EligibilityContent.ApplicationOption::id).containsExactly(
                "path-1-unit-1", "path-2-unit-1", "path-2-unit-2", "path-3-unit-1", "path-4-unit-1");
        assertThat(content.options()).extracting(EligibilityContent.ApplicationOption::recruitmentStatus)
                .containsExactly(RecruitmentStatus.RECRUITING, RecruitmentStatus.RECRUITING, RecruitmentStatus.UNKNOWN,
                        RecruitmentStatus.RECRUITING, RecruitmentStatus.RECRUITING);
        // 저장된 대상 이름(주거급여  수급자)이 워커가 맞춘 이름(주거급여 수급자)과 공백만 달라도 잇는다.
        assertThat(status(content, b(), "주거급여 수급자")).isEqualTo(Status.UNDETERMINED);
    }

    @Test
    void 탭_이름은_공고문_목차_기호와_겹친_경로_이름을_떼고_자격_이름만_쓴다() {
        Route defector = new Route("마. 북한이탈주민", List.of("북한이탈주민"), new Group(WELFARE, List.of(), List.of(
                new Qualification("북한이탈주민", null, "북한이탈주민", WELFARE + ".qualifications[0]"))));
        Route youth = new Route("가) 청년", List.of("청년"), new Group(YOUTH, List.of(age(YOUTH + ".requirements[0]")), List.of()));

        EligibilityContent content = draft(evidence(), List.of(defector, youth),
                List.of(new Target("북한이탈주민", 2), new Target("청년", 3)));

        assertThat(content.paths()).extracting(EligibilityContent.EligibilityPath::label)
                .containsExactly("북한이탈주민", "청년");
    }

    @Test
    void 저장된_공급대상_이름이_공고문_표기와_달라도_묶은_대상의_한_이름이_같으면_잇는다() {
        // 공고문 공급표는 '신혼부부·한부모가족', 수집·정제로 저장한 대상은 '신혼부부·한부모'인 공고(인천산곡 A1 행복주택).
        Route couple = new Route("신혼부부", List.of("신혼부부·한부모가족"), new Group(COUPLE, List.of(family(COUPLE + ".requirements[0]")), List.of()));
        Route single = new Route("한부모가족", List.of("신혼부부·한부모가족"), new Group(WELFARE, List.of(), List.of()));

        EligibilityContent content = draft(evidence(), List.of(couple, single), List.of(new Target("신혼부부·한부모", null)));

        assertThat(content.paths()).extracting(EligibilityContent.EligibilityPath::label).containsExactly("신혼부부", "한부모가족");
        assertThat(content.options()).extracting(EligibilityContent.ApplicationOption::pathId).containsExactly("path-1", "path-2");
    }

    @Test
    void 워커가_공급대상을_맞추지_못한_경로는_경로_이름으로_묶은_대상에_잇는다() {
        Route couple = new Route("신혼부부", List.of(), new Group(COUPLE, List.of(family(COUPLE + ".requirements[0]")), List.of()));

        EligibilityContent content = draft(evidence(), List.of(couple), List.of(new Target("신혼부부·한부모", 30)));

        assertThat(content.options()).extracting(EligibilityContent.ApplicationOption::pathId).containsExactly("path-1");
    }

    @Test
    void 괄호로_나눈_다른_대상이나_앞머리만_같은_대상에는_잇지_않는다() {
        Route general = new Route("가군(일반)", List.of("가군(일반)"), new Group(YOUTH, List.of(age(YOUTH + ".requirements[0]")), List.of()));
        Route couple = new Route("신혼부부", List.of("신혼부부"), new Group(COUPLE, List.of(family(COUPLE + ".requirements[0]")), List.of()));

        EligibilityContent content = draft(evidence(), List.of(general, couple),
                List.of(new Target("가군(우선)", 3), new Target("예비신혼부부", 2), new Target("신혼부부", 1)));

        // 공급행은 하나라 가군(일반)·신혼부부 경로 모두 이 행의 대상과 맞아야 이어진다: 신혼부부만 맞는다.
        // 맞는 경로가 없는 두 대상은 공통 요건만 담은 자기 경로를 받는다.
        assertThat(content.paths()).extracting(EligibilityContent.EligibilityPath::label)
                .containsExactly("신혼부부", "가군(우선)", "예비신혼부부");
    }

    @Test
    void 이름이_어느_공급대상과도_맞지_않는_경로는_분류로_잇고_주거약자용은_주거약자용_대상에만_잇는다() {
        // 울산다운2 A-3블록: 공급표 표기는 띄어쓰기로 나열한 '신혼부부 예비신혼부부 한부모가족'이라 경로 이름과 맞지 않는다.
        List<SupplyTargetGroup> couples = List.of(SupplyTargetGroup.NEWLYWED, SupplyTargetGroup.PRE_NEWLYWED,
                SupplyTargetGroup.SINGLE_PARENT);
        List<SupplyTargetGroup> vulnerableCouples = Stream.concat(couples.stream(),
                Stream.of(SupplyTargetGroup.HOUSING_VULNERABLE)).toList();
        Route couple = new Route("신혼부부", List.of("신혼부부·한부모가족"), List.of(), List.of(SupplyTargetGroup.NEWLYWED),
                new Group(COUPLE, List.of(family(COUPLE + ".requirements[0]")), List.of()));
        Route vulnerable = new Route("주거약자용 신혼부부", List.of("신혼부부·한부모가족"), List.of(),
                List.of(SupplyTargetGroup.NEWLYWED, SupplyTargetGroup.HOUSING_VULNERABLE),
                new Group(WELFARE, List.of(), List.of()));

        EligibilityContent content = draft(evidence(), List.of(couple, vulnerable), List.of(
                unit("1", new Target("신혼부부 예비신혼부부 한부모가족", "", couples, 203)),
                unit("2", new Target("신혼부부 예비신혼부부 한부모가족(주거약자용)", "", vulnerableCouples, 29))));

        assertThat(content.paths()).extracting(EligibilityContent.EligibilityPath::label)
                .containsExactly("신혼부부", "주거약자용 신혼부부");
        assertThat(content.options()).extracting(ApplicationOption::pathId, ApplicationOption::supplyUnitId)
                .containsExactly(tuple("path-1", "unit-1"), tuple("path-2", "unit-2"));
    }

    @Test
    void 주택형_이름에만_적은_주거약자용_모집은_주거약자용_경로만_신청하고_나머지_주택형은_나머지_경로만_신청한다() {
        // 과천 신혼희망타운: 대상 이름은 두 주택형이 같고, 공고문은 주거약자가 아닌 사람이 55AS를 신청하면 탈락시킨다.
        Target couples = new Target("신혼부부·한부모가족", 5);

        EligibilityContent content = draft(evidence(), coupleRoutes(),
                List.of(unit("1", "55A", couples), unit("2", "55AS (주거약자)", couples)));

        assertThat(content.options()).extracting(option -> label(content, option), ApplicationOption::supplyUnitId)
                .containsExactly(tuple("신혼부부", "unit-1"), tuple("주거약자용 신혼부부", "unit-2"));
    }

    @Test
    void 대상을_나누지_않은_공급행도_주택형_이름의_주거약자용_표기로_가른다() {
        EligibilityContent content = draft(evidence(), coupleRoutes(),
                List.of(unit("1", "55A"), unit("2", "55A(주거약자용)")));

        assertThat(content.options()).extracting(option -> label(content, option), ApplicationOption::supplyUnitId)
                .containsExactly(tuple("신혼부부", "unit-1"), tuple("주거약자용 신혼부부", "unit-2"));
    }

    @Test
    void 주거약자용_주택형만_모집하면_나머지_경로는_사용자에게_보이지_않고_관리자에게_알린다() {
        // 광주선운2 신혼희망타운: 신혼부부 요건과 주거약자 요건을 모두 갖춘 사람만 신청한다.
        ExtractedEligibilityDraft.Draft draft = build(coupleRoutes(),
                List.of(unit("1", "55A-1 (주거약자)", new Target("신혼부부·한부모가족", 10))));

        assertThat(draft.content().paths()).extracting(EligibilityContent.EligibilityPath::label)
                .containsExactly("주거약자용 신혼부부");
        assertThat(draft.content().guidances()).flatExtracting(Guidance::items).noneMatch(item -> item.startsWith("'신혼부부'"));
        assertThat(draft.notices()).containsExactly(
                "모집하는 주택형에 신청할 수 없어 넣지 않은 신청자격 경로: 신혼부부. 주거약자용 주택형을 바르게 나눴는지 공고문에서 확인해 주세요.");
    }

    @Test
    void 주거약자용_경로를_일부만_뽑았으면_짝이_없는_신청자는_주거약자용_주택형에서도_빼지_않는다() {
        // 모델이 '주거약자용 한부모가족'을 빠뜨렸다. 한부모가족을 빼면 주거약자인 한부모가족이 신청할 곳을 찾지 못한다.
        Target couples = new Target("신혼부부·한부모가족", 5);
        List<Route> routes = Stream.concat(coupleRoutes().stream(), Stream.of(
                new Route("한부모가족", List.of("신혼부부·한부모가족"), List.of(), List.of(SupplyTargetGroup.SINGLE_PARENT),
                        new Group(WELFARE, List.of(), List.of())))).toList();

        EligibilityContent both = draft(evidence(), routes,
                List.of(unit("1", "55A", couples), unit("2", "55AS (주거약자)", couples)));
        EligibilityContent vulnerableOnly = draft(evidence(), routes, List.of(unit("1", "55AS (주거약자)", couples)));

        assertThat(units(both, "신혼부부")).containsExactly("unit-1");
        assertThat(units(both, "한부모가족")).containsExactly("unit-1", "unit-2");
        assertThat(units(vulnerableOnly, "한부모가족")).containsExactly("unit-1");
    }

    @Test
    void 주거약자용_경로가_누구인지_나누지_않았으면_모든_신청자의_짝으로_본다() {
        Target couples = new Target("신혼부부·한부모가족", 5);
        List<Route> routes = List.of(coupleRoutes().getFirst(),
                new Route("주거약자용", List.of("신혼부부·한부모가족"), List.of(), List.of(SupplyTargetGroup.HOUSING_VULNERABLE),
                        new Group(WELFARE, List.of(), List.of())));

        EligibilityContent content = draft(evidence(), routes,
                List.of(unit("1", "55A", couples), unit("2", "55AS (주거약자)", couples)));

        assertThat(units(content, "신혼부부")).containsExactly("unit-1");
        assertThat(units(content, "주거약자용")).containsExactly("unit-2");
    }

    @ParameterizedTest
    @ValueSource(strings = {"55A1 · 55C(주거약자)", "26A, 26B(주거약자)", "26A/26B(주거약자)", "26A(일반·주거약자)", "26A(주거약자용 포함)",
        "26A(주거약자 우선)"})
    void 주거약자용이_아닌_주택형을_함께_적은_이름은_어느_경로도_빼지_않는다(String mixed) {
        Target couples = new Target("신혼부부·한부모가족", 5);

        EligibilityContent content = draft(evidence(), coupleRoutes(),
                List.of(unit("1", mixed, couples), unit("2", "55AS (주거약자)", couples), unit("3", "26A(비주거약자)", couples)));

        assertThat(units(content, "신혼부부")).containsExactly("unit-1", "unit-3");
        assertThat(units(content, "주거약자용 신혼부부")).containsExactly("unit-1", "unit-2");
    }

    @Test
    void 주택형_이름만으로_주거약자용을_가를_수_없으면_신청할_수_있는_사람을_줄이지_않는다() {
        Target couples = new Target("신혼부부·한부모가족", 5);
        List<Route> withoutVulnerable = List.of(coupleRoutes().getFirst());
        Target vulnerable = new Target("신혼부부·한부모가족(주거약자용)", "",
                List.of(SupplyTargetGroup.NEWLYWED, SupplyTargetGroup.HOUSING_VULNERABLE), 5);

        // 주거약자용 경로를 뽑지 못했다. '주거약자 외'는 주거약자용 주택형이 아니다.
        assertThat(units(draft(evidence(), withoutVulnerable, List.of(unit("1", "55A", couples), unit("2", "55AS (주거약자)", couples))),
                "신혼부부")).containsExactly("unit-1", "unit-2");
        assertThat(units(draft(evidence(), coupleRoutes(),
                List.of(unit("1", "55A", couples), unit("2", "55B(주거약자 외)", couples))), "신혼부부"))
                .containsExactly("unit-1", "unit-2");
        // 대상 이름이 이미 주거약자용을 나눈 공급행은 그 이름을 따른다.
        assertThat(units(draft(evidence(), coupleRoutes(),
                List.of(unit("1", "26A", couples, vulnerable), unit("2", "26B (주거약자)", couples))), "주거약자용 신혼부부"))
                .containsExactly("unit-1", "unit-2");
    }

    @Test
    void 분류로_잇는_경로도_다른_경로가_워커_키로_가리킨_공급대상에는_잇지_않는다() {
        List<SupplyTargetGroup> couples = List.of(SupplyTargetGroup.NEWLYWED, SupplyTargetGroup.PRE_NEWLYWED,
                SupplyTargetGroup.SINGLE_PARENT);
        Route pointing = new Route("신혼부부 예비신혼부부 한부모가족", List.of(),
                List.of(new SupplyTarget("신혼부부 예비신혼부부 한부모가족", "")), couples,
                new Group(COUPLE, List.of(family(COUPLE + ".requirements[0]")), List.of()));
        // 이름은 공급표 어느 대상과도 맞지 않고 분류(신혼부부)만 그 대상과 겹친다.
        Route grouped = new Route("신혼부부", List.of("신혼부부·한부모가족"), List.of(), List.of(SupplyTargetGroup.NEWLYWED),
                new Group(WELFARE, List.of(), List.of()));

        EligibilityContent content = draft(evidence(), List.of(pointing, grouped), List.of(
                unit("1", new Target("신혼부부 예비신혼부부 한부모가족", "", couples, 203))));

        assertThat(content.options()).extracting(ApplicationOption::pathId, ApplicationOption::supplyUnitId)
                .containsExactly(tuple("path-1", "unit-1"));
    }

    @Test
    void 이름이_맞는_공급대상이_있는_경로는_분류가_같은_다른_대상으로_넓히지_않는다() {
        List<SupplyTargetGroup> youth = List.of(SupplyTargetGroup.YOUTH);
        Route earning = new Route("청년 소득(○)", List.of("청년 소득(○)"), List.of(), youth,
                new Group(YOUTH, List.of(age(YOUTH + ".requirements[0]")), List.of()));

        EligibilityContent content = draft(evidence(), List.of(earning), List.of(
                unit("1", new Target("청년 소득(○)", "", youth, 10)), unit("2", new Target("청년 소득(×)", "", youth, 5))));

        // 소득(×) 대상은 소득(○) 경로를 받지 않고 공통 요건만 담은 자기 경로를 받는다.
        assertThat(content.paths()).extracting(EligibilityContent.EligibilityPath::label)
                .containsExactly("청년 소득(○)", "청년 소득(×)");
        assertThat(content.options()).extracting(ApplicationOption::pathId, ApplicationOption::supplyUnitId)
                .containsExactly(tuple("path-1", "unit-1"), tuple("path-2", "unit-2"));
    }

    @Test
    void 같은_표기라도_신청_조건이_다른_대상은_워커가_이은_대상_키대로_각기_다른_경로에_잇는다() {
        SupplyTarget earning = new SupplyTarget("청년", "소득 있음");
        SupplyTarget studying = new SupplyTarget("청년", "소득 없음");
        Route working = new Route("청년(소득 있음)", List.of("청년"), List.of(earning),
                new Group(YOUTH, List.of(age(YOUTH + ".requirements[0]")), List.of()));
        Route student = new Route("청년(소득 없음)", List.of("청년"), List.of(studying),
                new Group(COUPLE, List.of(family(COUPLE + ".requirements[0]")), List.of()));

        EligibilityContent content = draft(evidence(), List.of(working, student), List.of(
                unit("1", new Target("청년", "소득 있음", 10)), unit("2", new Target("청년", "소득 없음", 5))));

        assertThat(content.options()).extracting(ApplicationOption::pathId, ApplicationOption::supplyUnitId,
                ApplicationOption::supplyTargets).containsExactly(
                tuple("path-1", "unit-1", List.of(earning)), tuple("path-2", "unit-2", List.of(studying)));
    }

    @Test
    void 키가_공급표에_없어_이름으로_잇는_경로도_다른_경로가_키로_가리킨_같은_표기_대상에는_잇지_않는다() {
        // 관리자가 보정에서 첫 대상의 신청 조건을 고쳐 워커가 이은 키("소득 있음")가 공급표에 없다.
        SupplyTarget edited = new SupplyTarget("청년", "소득 있음(고침)");
        SupplyTarget studying = new SupplyTarget("청년", "소득 없음");
        Route working = new Route("청년(소득 있음)", List.of("청년"), List.of(new SupplyTarget("청년", "소득 있음")),
                new Group(YOUTH, List.of(age(YOUTH + ".requirements[0]")), List.of()));
        Route student = new Route("청년(소득 없음)", List.of("청년"), List.of(studying),
                new Group(COUPLE, List.of(family(COUPLE + ".requirements[0]")), List.of()));

        EligibilityContent content = draft(evidence(), List.of(working, student), List.of(
                unit("1", new Target("청년", "소득 있음(고침)", 10)), unit("2", new Target("청년", "소득 없음", 5))));

        assertThat(content.options()).extracting(ApplicationOption::pathId, ApplicationOption::supplyUnitId,
                ApplicationOption::supplyTargets).containsExactly(
                tuple("path-1", "unit-1", List.of(edited)), tuple("path-2", "unit-2", List.of(studying)));
    }

    @Test
    void 같은_표기의_다른_신청_조건_대상을_가리키는_경로가_없으면_그_대상은_공통_요건_경로를_따로_받는다() {
        SupplyTarget earning = new SupplyTarget("청년", "소득 있음");
        Route working = new Route("청년", List.of("청년"), List.of(earning),
                new Group(YOUTH, List.of(age(YOUTH + ".requirements[0]")), List.of()));

        EligibilityContent content = draft(evidence(), List.of(working), List.of(
                unit("1", new Target("청년", "소득 있음", 10), new Target("청년", "소득 없음", 5))));

        // 같은 표기의 두 경로는 신청 조건을 붙여 구분한다.
        assertThat(content.paths()).extracting(EligibilityContent.EligibilityPath::label)
                .containsExactly("청년", "청년 · 소득 없음");
        assertThat(content.options()).extracting(ApplicationOption::pathId, ApplicationOption::supplyTargets)
                .containsExactly(tuple("path-1", List.of(earning)),
                        tuple("path-2", List.of(new SupplyTarget("청년", "소득 없음"))));
    }

    @Test
    void 같은_자격이_여러_경로에_있으면_그_경로들만_경로_이름을_앞에_붙여_구분한다() {
        Function<String, Route> route = name -> new Route(name, List.of(name), new Group(WELFARE, List.of(), List.of(
                new Qualification("주거급여 수급자", null, "수급자", WELFARE + ".qualifications[0]"),
                new Qualification(name.equals("1. 우선공급") ? "생계급여 수급자" : "의료급여 수급자", null, "수급자",
                        WELFARE + ".qualifications[1]"))));

        EligibilityContent content = draft(evidence(), List.of(route.apply("1. 우선공급"), route.apply("2. 일반공급")),
                List.of(new Target("1. 우선공급", 2), new Target("2. 일반공급", 3)));

        assertThat(content.paths()).extracting(EligibilityContent.EligibilityPath::label).containsExactly(
                "우선공급 · 주거급여 수급자", "생계급여 수급자", "일반공급 · 주거급여 수급자", "의료급여 수급자");
    }

    @Test
    void 미혼은_출산자녀_가산_입력이_없어도_소득을_자동_판정한다() {
        EligibilityContent content = draft(evidence());
        EligibilityProfile unmarried = with(b(), FAMILY_TYPE, "UNMARRIED");

        // 자녀 입력을 받지 않는 미혼은 출산자녀 가산 대상이 아니므로 기본 상한으로 판정한다.
        assertThat(youth(content, with(unmarried, HOUSEHOLD_MONTHLY_INCOME, 6_452_897L))).isEqualTo(Status.ELIGIBLE);
        assertThat(youth(content, with(unmarried, HOUSEHOLD_MONTHLY_INCOME, 6_452_898L))).isEqualTo(Status.INELIGIBLE);
    }

    @Test
    void 혼인_중이_아니어야_하는_대상은_혼자_자녀를_키우는_사람도_지원할_수_있고_부부는_지원할_수_없다() {
        EligibilityContent content = draft(evidence(), List.of(Requirement.of(RequirementKind.FAMILY_TYPE, null, null, null,
                null, null, null, null, Map.of(), List.of(), null, List.of(), List.of("UNMARRIED"), List.of(),
                "혼인 중이 아닐 것", YOUTH + ".requirements[1]")));

        // 이혼·사별했거나 결혼하지 않고 자녀를 혼자 키우는 사람은 입력에서 '한부모'를 고른다.
        assertThat(youth(content, with(with(b(), FAMILY_TYPE, "SINGLE_PARENT"), HAS_CHILDREN_OR_PREGNANCY, true)))
                .isEqualTo(Status.ELIGIBLE);
        assertThat(youth(content, with(b(), FAMILY_TYPE, "UNMARRIED"))).isEqualTo(Status.ELIGIBLE);
        assertThat(youth(content, with(b(), FAMILY_TYPE, "COUPLE_OR_ENGAGED"))).isEqualTo(Status.INELIGIBLE);
        EligibilityDecision.OptionDecision unknown = option(content, without(b(), FAMILY_TYPE), "청년");
        assertThat(unknown.status()).isEqualTo(Status.UNDETERMINED);
        assertThat(unknown.missingInputs()).containsExactly(FAMILY_TYPE);
    }

    @Test
    void 맞벌이_가산은_맞벌이_부부만_기본_상한을_넘어도_지원_가능으로_보고_한부모와_맞벌이_아닌_부부는_기본_상한으로_판정한다() {
        EligibilityContent content = draft(evidence(), dualIncome());
        EligibilityProfile couple = with(b(), HOUSEHOLD_MONTHLY_INCOME, 6_000_000L);

        // 기본 상한(2인 5,866,270원)을 넘는 600만원: 맞벌이 아닌 부부는 미충족, 맞벌이 부부는 가산을 받을 수 있어 지원 가능.
        assertThat(youth(content, couple)).isEqualTo(Status.INELIGIBLE);
        assertThat(youth(content, with(couple, IS_DUAL_INCOME, true))).isEqualTo(Status.ELIGIBLE);
        // 한부모는 맞벌이 입력을 받지 않으므로 맞벌이 가산 대상이 아니라 기본 상한으로 판정한다.
        EligibilityProfile singleParent = with(b(), FAMILY_TYPE, "SINGLE_PARENT");
        assertThat(youth(content, with(singleParent, HOUSEHOLD_MONTHLY_INCOME, 5_000_000L))).isEqualTo(Status.ELIGIBLE);
        assertThat(youth(content, with(singleParent, HOUSEHOLD_MONTHLY_INCOME, 6_000_000L))).isEqualTo(Status.INELIGIBLE);
    }

    @Test
    void 맞벌이_비율이_적힌_가산은_맞벌이_부부를_그_비율_상한으로_판정한다() {
        // 구리갈매 A-1BL: "100퍼센트 이하(맞벌이 부부 120퍼센트 이하)". 2인 기본 상한 5,866,270원의 120%는 7,039,524원이다.
        // 공통 소득 조건(가산 원문 없는 출산자녀 가산)은 자녀가 있는 부부를 넓게 충족으로 보므로, 청년 경로의 소득 조건이 판정을 가른다.
        EligibilityContent content = draft(evidence(), dualIncome("맞벌이 부부 120퍼센트 이하"));
        EligibilityProfile dual = with(withChildren(with(b(), IS_DUAL_INCOME, true), 1, POSTED.minusYears(1)),
                HOUSEHOLD_MONTHLY_INCOME, 7_039_524L);

        assertThat(youth(content, dual)).isEqualTo(Status.ELIGIBLE);
        assertThat(youth(content, with(dual, HOUSEHOLD_MONTHLY_INCOME, 7_039_525L))).isEqualTo(Status.INELIGIBLE);
        assertThat(youth(content, with(with(dual, IS_DUAL_INCOME, false), HOUSEHOLD_MONTHLY_INCOME, 6_000_000L)))
                .isEqualTo(Status.INELIGIBLE);
    }

    @Test
    void 가구원_수를_적은_맞벌이_비율은_그_가구원_수_기준에서_더한_만큼으로_판정한다() {
        // 구리갈매 A-1BL: "100퍼센트 이하(2인 110퍼센트), 맞벌이 부부 120퍼센트 이하, 맞벌이 2인 가구의 경우 130퍼센트 이하".
        // 2인 가구 맞벌이 상한은 5,866,270원의 130%인 7,626,151원이다. 2인 줄을 읽지 못해 넓게 충족으로 보면 안 된다.
        EligibilityContent content = draft(evidence(), dualIncome(Map.of(2L, 10),
                "맞벌이 부부 120퍼센트 이하", "맞벌이 2인 가구의 경우 130퍼센트 이하"));
        EligibilityProfile dual = with(withChildren(with(b(), IS_DUAL_INCOME, true), 1, POSTED.minusYears(1)),
                HOUSEHOLD_MONTHLY_INCOME, 7_626_151L);

        assertThat(youth(content, dual)).isEqualTo(Status.ELIGIBLE);
        assertThat(youth(content, with(dual, HOUSEHOLD_MONTHLY_INCOME, 7_626_152L))).isEqualTo(Status.INELIGIBLE);
    }

    @Test
    void 맞벌이_포인트_가산은_기본_비율에_그만큼_더한_상한으로_판정한다() {
        // "맞벌이 가구 20%p 가산": 기본 100%에 20%p를 더한 120%, 2인 기본 상한 5,866,270원의 120%는 7,039,524원이다.
        EligibilityContent content = draft(evidence(), dualIncome("맞벌이 가구 20%p 가산"));
        EligibilityProfile dual = with(withChildren(with(b(), IS_DUAL_INCOME, true), 1, POSTED.minusYears(1)),
                HOUSEHOLD_MONTHLY_INCOME, 7_039_524L);

        assertThat(youth(content, dual)).isEqualTo(Status.ELIGIBLE);
        assertThat(youth(content, with(dual, HOUSEHOLD_MONTHLY_INCOME, 7_039_525L))).isEqualTo(Status.INELIGIBLE);
    }

    @Test
    void 가구원_수_가산이_없는_공고의_2인_맞벌이_비율은_기본_비율에서_센_만큼_더한_상한으로_판정한다() {
        // 기준표에 2인 가산이 없는데 "맞벌이 2인 가구 130퍼센트"만 적혔으면 기본 100%에서 30%p를 더한다.
        // 2인 상한은 5,866,270원의 130%인 7,626,151원이다.
        EligibilityContent content = draft(evidence(), dualIncome(Map.of(), "맞벌이 2인 가구의 경우 130퍼센트 이하"));
        EligibilityProfile dual = with(withChildren(with(b(), IS_DUAL_INCOME, true), 1, POSTED.minusYears(1)),
                HOUSEHOLD_MONTHLY_INCOME, 7_626_151L);

        assertThat(youth(content, dual)).isEqualTo(Status.ELIGIBLE);
        assertThat(youth(content, with(dual, HOUSEHOLD_MONTHLY_INCOME, 7_626_152L))).isEqualTo(Status.INELIGIBLE);
    }

    @Test
    void 본인_소득_기준은_가구원_수를_알_수_없어_판정하지_않고_목록에_둔다() {
        EligibilityContent content = draft(evidence(), applicantIncome());

        // 몇 인 가구 금액인지 몰라 판정에 넣지 않는다. 판정을 막지 않고 목록으로 알린다.
        assertThat(youth(content, with(b(), APPLICANT_MONTHLY_INCOME, 3_000_000L))).isEqualTo(Status.ELIGIBLE);
        assertThat(guidance(content, "list-path-1").kind()).isEqualTo(GuidanceKind.REQUIRED_CHECK);
        assertThat(content.paths().getFirst().checks()).extracting(EligibilityContent.ProfileCheck::label)
                .containsExactly("만 19세 이상 39세 이하");
    }

    @Test
    void 신청자격_경로가_없는_공급대상에는_공통_요건만_담은_경로를_두고_검토_안내로_알린다() {
        var units = List.of(new Unit("1", "인천석남", "21A", new BigDecimal("21.00"), 10L, 20L, "행복주택", List.of("28237"),
                List.of(new Target("청년", 10), new Target("고령자", 4), new Target("일반", 0))));

        var built = ExtractedEligibilityDraft.build(source(evidence(), units, List.of()));
        validate(built.content());

        assertThat(built.notices()).contains(
                "신청자격 경로가 없는 공급대상(고령자)에는 공통 요건만 담은 경로를 두었습니다. 공고문을 확인해 주세요.");
        // 고령자는 대상 요건을 모르므로 지원 가능으로 확정하지 않고 직접 확인으로 돌린다.
        EligibilityDecision.OptionDecision elderly = option(built.content(), b(), "고령자");
        assertThat(elderly.status()).isEqualTo(Status.UNDETERMINED);
        assertThat(elderly.directCheckGuidanceIds()).isNotEmpty();
    }

    @Test
    void 경로가_없는_일반_공급대상도_공통_요건인_무주택세대구성원으로_판정한다() {
        // 신청자격이 청년·신혼부부 경로만 나뉘어 있어도 일반 공급분 신청자는 무주택세대구성원이어야 한다.
        var units = List.of(new Unit("1", "인천석남", "21A", new BigDecimal("21.00"), 10L, 20L, "행복주택", List.of("28237"),
                List.of(new Target("청년", 10), new Target("일반", 5))));

        var built = ExtractedEligibilityDraft.build(source(evidence(), units, List.of()));
        validate(built.content());

        assertThat(status(built.content(), b(), "일반")).isEqualTo(Status.ELIGIBLE);
        assertThat(status(built.content(), with(b(), ProfileField.FAMILY_OWNS_HOUSE, true), "일반"))
                .isEqualTo(Status.INELIGIBLE);
        assertThat(status(built.content(), with(b(), HOUSEHOLD_MONTHLY_INCOME, 9_000_000L), "일반"))
                .isEqualTo(Status.INELIGIBLE);
        String general = built.content().paths().stream().filter(path -> path.label().equals("일반")).findFirst()
                .orElseThrow().id();
        assertThat(built.content().options()).filteredOn(option -> option.pathId().equals(general))
                .extracting(EligibilityContent.ApplicationOption::supplyUnitId).containsExactly("unit-1");
    }

    @Test
    void 공급대상_구분이_없는_공급행에는_모든_신청자격_경로를_잇고_검토_안내로_알린다() {
        // 통합공공임대처럼 공급표가 대상을 나누지 않으면 대상이 없거나 "전체" 하나뿐이고, 워커는 경로에 맞춘 대상을 주지 못한다.
        var units = List.of(
                new Unit("1", "남양주왕숙", "26A", new BigDecimal("26.00"), 10L, 20L, "통합공공임대", List.of("28237"),
                        List.of(new Target("전체", 10))),
                new Unit("2", "남양주왕숙", "37A", new BigDecimal("37.00"), 10L, 21L, "통합공공임대", List.of("28237"), List.of()));

        var built = ExtractedEligibilityDraft.build(source(evidence(), units, List.of()));
        validate(built.content());

        assertThat(built.content().paths()).extracting(EligibilityContent.EligibilityPath::label).containsExactly(
                "청년", "신혼부부", "주거급여 수급자", "생계급여 수급자", "사라진 대상");
        assertThat(built.content().options()).filteredOn(option -> option.pathId().equals("path-1"))
                .extracting(EligibilityContent.ApplicationOption::supplyUnitId,
                        EligibilityContent.ApplicationOption::recruitmentStatus)
                .containsExactly(tuple("unit-1", RecruitmentStatus.RECRUITING),
                        tuple("unit-2", RecruitmentStatus.UNKNOWN));
        assertThat(built.notices()).containsExactly(
                "공급대상 구분이 없는 공급행 2개에는 모든 신청자격 경로를 이었습니다. 경로마다 신청할 수 있는 공급행이 맞는지 확인해 주세요.");
        assertThat(youth(built.content(), b())).isEqualTo(Status.ELIGIBLE);
    }

    @Test
    void 대상별_행_없이_세대수만_있는_공급행은_모집_중으로_본다() {
        // 공급표가 대상을 나누지 않고 주택형 세대수만 적은 경우(예: 33A 56세대)에도 이번 공고에서 모집하는 주택형이다.
        var units = List.of(
                new Unit("1", "대구신서", "26A", new BigDecimal("26.92"), 10L, 20L, "국민임대", List.of("27140"),
                        List.of(new Target("전체", 52)), 52),
                new Unit("2", "대구신서", "33A", new BigDecimal("33.97"), 10L, 21L, "국민임대", List.of("27140"),
                        List.of(), 56),
                new Unit("3", "대구신서", "46A", new BigDecimal("46.93"), 10L, 22L, "국민임대", List.of("27140"),
                        List.of(), null));

        var built = ExtractedEligibilityDraft.build(source(evidence(), units, List.of()));
        validate(built.content());

        assertThat(built.content().options()).filteredOn(option -> option.pathId().equals("path-1"))
                .extracting(EligibilityContent.ApplicationOption::supplyUnitId,
                        EligibilityContent.ApplicationOption::recruitmentStatus)
                .containsExactly(tuple("unit-1", RecruitmentStatus.RECRUITING),
                        tuple("unit-2", RecruitmentStatus.RECRUITING),
                        tuple("unit-3", RecruitmentStatus.UNKNOWN));
    }

    @Test
    void 대상을_나눈_공급행에는_그_대상의_경로만_잇는다() {
        var units = List.of(
                new Unit("1", "인천석남", "21A", new BigDecimal("21.00"), 10L, 20L, "행복주택", List.of("28237"),
                        List.of(new Target("청년", 10))),
                new Unit("2", "인천석남", "36A", new BigDecimal("36.00"), 10L, 21L, "행복주택", List.of("28237"),
                        List.of(new Target("전체", 0))));

        var built = ExtractedEligibilityDraft.build(source(evidence(), units, List.of()));

        // 대상을 나눈 1번 공급행에는 청년만 잇고, 모집수 0인 2번 공급행에는 아무 경로도 잇지 않는다.
        assertThat(built.content().options()).extracting(EligibilityContent.ApplicationOption::id)
                .containsExactly("path-1-unit-1");
    }

    @Test
    void 대상_구분이_없는_행과_나눈_행이_섞이면_맞춘_대상이_없는_경로는_구분_없는_행에만_잇고_알린다() {
        var units = List.of(
                new Unit("1", "인천석남", "21A", new BigDecimal("21.00"), 10L, 20L, "행복주택", List.of("28237"),
                        List.of(new Target("전체", 10))),
                new Unit("2", "인천석남", "36A", new BigDecimal("36.00"), 10L, 21L, "행복주택", List.of("28237"),
                        List.of(new Target("청년", 10))));

        var built = ExtractedEligibilityDraft.build(source(evidence(), units, List.of()));
        validate(built.content());

        var paths = built.content().paths();
        String youth = paths.stream().filter(path -> path.label().equals("청년")).findFirst().orElseThrow().id();
        String missing = paths.stream().filter(path -> path.label().equals("사라진 대상")).findFirst().orElseThrow().id();
        assertThat(built.content().options()).filteredOn(option -> option.pathId().equals(youth))
                .extracting(EligibilityContent.ApplicationOption::supplyUnitId).containsExactly("unit-1", "unit-2");
        assertThat(built.content().options()).filteredOn(option -> option.pathId().equals(missing))
                .extracting(EligibilityContent.ApplicationOption::supplyUnitId).containsExactly("unit-1");
        assertThat(built.notices()).containsExactly(
                "공급대상 구분이 없는 공급행 1개에는 모든 신청자격 경로를 이었습니다. 경로마다 신청할 수 있는 공급행이 맞는지 확인해 주세요.",
                "공급대상을 나눈 공급행에는 잇지 못한 신청자격 경로: 사라진 대상");
    }

    @ParameterizedTest
    @ValueSource(strings = {"청년 2순위, 3순위", "청년 2, 3순위", "청년 2·3순위"})
    void 매입임대의_순위별_금액_구분에는_그_순위의_경로만_잇는다(String secondAndThird) {
        // 공고문은 세 순위의 대상을 모두 '청년'이라 적고, 주택목록은 금액 열을 순위로 나눈다.
        List<Route> routes = List.of(tierRoute("청년 1순위", "청년"), tierRoute("청년 2순위", "청년"), tierRoute("청년 3순위", "청년"));

        var built = build(routes, List.of(purchased(new Target("청년 1순위", null), new Target(secondAndThird, null))));

        assertThat(targetsOf(built.content(), "청년 1순위")).containsExactly("청년 1순위");
        assertThat(targetsOf(built.content(), "청년 2순위")).containsExactly(secondAndThird);
        assertThat(targetsOf(built.content(), "청년 3순위")).containsExactly(secondAndThird);
        assertThat(built.notices()).isEmpty();
    }

    @Test
    void 매입임대의_소득별_금액_구분에는_모든_경로를_잇고_검토_안내로_알린다() {
        List<Route> routes = List.of(tierRoute("신혼부부", "신혼부부"), tierRoute("신생아 가구", "신생아 가구"));

        var built = build(routes, List.of(purchased(new Target("신혼부부Ⅱ(전세형) 소득80%이하", null),
                new Target("신혼부부Ⅱ(전세형) 소득80%초과", null))));

        assertThat(built.content().paths()).extracting(EligibilityContent.EligibilityPath::label)
                .containsExactly("신혼부부", "신생아 가구");
        assertThat(targetsOf(built.content(), "신혼부부"))
                .containsExactly("신혼부부Ⅱ(전세형) 소득80%이하", "신혼부부Ⅱ(전세형) 소득80%초과");
        assertThat(targetsOf(built.content(), "신생아 가구"))
                .containsExactly("신혼부부Ⅱ(전세형) 소득80%이하", "신혼부부Ⅱ(전세형) 소득80%초과");
        assertThat(built.notices()).containsExactly("임대료 구분을 가리지 못해 모든 구분에 이은 신청자격 경로: 신혼부부, 신생아 가구. "
                + "정해진 구분에만 신청할 수 있는 경로가 있는지 공고문에서 확인해 주세요.");
    }

    @Test
    void 매입임대의_금액_구분이_경로_이름을_적었으면_그_구분에만_잇는다() {
        List<Route> routes = List.of(tierRoute("지원대상 한부모가족", "지원대상 한부모가족"), tierRoute("한부모가족", "한부모가족"));

        var built = build(routes, List.of(purchased(new Target("수급자, 지원대상 한부모가족, 차상위계층", null),
                new Target("그 외(소득70%이하)", null))));

        assertThat(targetsOf(built.content(), "지원대상 한부모가족")).containsExactly("수급자, 지원대상 한부모가족, 차상위계층");
        // 지원대상이 아닌 한부모가족도 수급자면 앞 구분의 금액을 내므로 두 구분에 모두 잇는다.
        assertThat(targetsOf(built.content(), "한부모가족"))
                .containsExactly("수급자, 지원대상 한부모가족, 차상위계층", "그 외(소득70%이하)");
        assertThat(built.notices()).singleElement().asString().contains("이은 신청자격 경로: 한부모가족.");
    }

    @Test
    void 매입임대가_아니면_이름이_어긋난_경로를_다른_공급대상에_잇지_않는다() {
        List<Route> routes = List.of(tierRoute("청년 2순위", "없는 대상"), tierRoute("신혼부부", "신혼부부"));

        var built = build(routes, List.of(unit("1", new Target("고령자 2순위", 5), new Target("신혼부부", 5))));

        assertThat(targetsOf(built.content(), "신혼부부")).containsExactly("신혼부부");
        assertThat(targetsOf(built.content(), "청년 2순위")).isEmpty();
        assertThat(built.notices()).contains("공급대상과 잇지 못한 신청자격 경로: 청년 2순위");
    }

    @Test
    void 유형의_뜻을_적은_요건은_목록으로_넘기지_않고_해당하는지_직접_확인하게_한다() {
        // 소득·자산만 판정하면 자녀가 없는 1인 가구도 '신생아 가구'로 지원 가능이 된다(신혼·신생아 매입임대 공고).
        Requirement definition = requirement(RequirementKind.OTHER, null, YOUTH + ".requirements[1]",
                "신생아 가구 : 2년 이내 출산한 자녀가 있는 가구");
        Requirement marriage = requirement(RequirementKind.OTHER, null, YOUTH + ".requirements[1]",
                "혼인가구 : 공고일 현재 혼인한 가구");
        Requirement notice = requirement(RequirementKind.OTHER, null, YOUTH + ".requirements[1]",
                "소득기준 : 우대항목은 중복 시 합산 적용");
        Requirement outlined = requirement(RequirementKind.OTHER, null, YOUTH + ".requirements[1]",
                "① 신생아 가구 : 2년 이내 출산한 자녀가 있는 가구");
        List<Unit> units = List.of(purchased(new Target("전체", 10)));

        for (var route : Map.of("신생아 가구", definition, "유자녀 혼인가구", marriage, "신생아", outlined).entrySet()) {
            EligibilityContent content = build(List.of(new Route(route.getKey(), List.of(), new Group(YOUTH,
                    List.of(age(YOUTH + ".requirements[0]"), route.getValue()), List.of()))), units).content();

            assertThat(status(content, b(), route.getKey())).isEqualTo(Status.UNDETERMINED);
            assertThat(guidance(content, "direct-path-1").items()).containsExactly(route.getValue().asWritten());
        }
        EligibilityContent listed = build(List.of(new Route("신생아 가구", List.of(), new Group(YOUTH,
                List.of(age(YOUTH + ".requirements[0]"), notice), List.of()))), units).content();
        assertThat(status(listed, b(), "신생아 가구")).isEqualTo(Status.ELIGIBLE);
    }

    @Test
    void 자기_조건이_없는_경로는_지원_가능으로_확정하지_않는다() {
        var units = List.of(new Unit("1", "공주옥룡", "26", new BigDecimal("26.00"), 10L, 20L, "영구임대", List.of("28237"),
                List.of(new Target("전체", 10))));

        EligibilityContent content = ExtractedEligibilityDraft.build(source(evidence(), units, List.of())).content();
        validate(content);

        // 경로 이름이 곧 자격(65세 이상 직계존속 부양자 등)인데 요건·자격을 하나도 못 뽑은 경로다. 공통 조건만으로 충족이 되면 안 된다.
        assertThat(status(content, b(), "사라진 대상")).isEqualTo(Status.UNDETERMINED);
        Guidance direct = guidance(content, "direct-path-5");
        assertThat(direct.kind()).isEqualTo(GuidanceKind.REQUIRED_QUALIFICATION);
        assertThat(direct.items()).containsExactly("신청 대상 '사라진 대상'에 해당하는지");
    }

    @Test
    void 경로의_마지막_조건까지_직접_확인으로_돌려도_저장되고_지원_가능으로_확정하지_않는다() {
        EligibilityContent content = draft(evidence());
        // 관리자 화면의 '직접 확인으로 바꾸기'는 조건을 빼고 공고 전체 대상의 직접 확인 안내에 옮긴다. 청년 경로는 조건이 하나도 안 남는다.
        EligibilityContent noChecks = new EligibilityContent(content.metadata(), content.documents(), content.evidences(),
                content.supplyUnits(), content.paths().stream().map(path -> path.label().equals("청년")
                        ? new EligibilityContent.EligibilityPath(path.id(), path.label(), path.kind(), List.of(),
                                path.qualificationIds())
                        : path).toList(),
                content.options(), content.guidances(), content.quantities(), content.rentOffers(), content.schedules(),
                List.of(), content.qualifications());
        Function<EligibilityContent.GuidanceTarget, EligibilityContent> withDirect = target -> new EligibilityContent(
                noChecks.metadata(), noChecks.documents(), noChecks.evidences(), noChecks.supplyUnits(), noChecks.paths(),
                noChecks.options(),
                Stream.concat(noChecks.guidances().stream(), Stream.of(new Guidance("direct-common",
                        GuidanceKind.REQUIRED_QUALIFICATION, "공고문에서 직접 확인할 신청자격", "직접 확인",
                        List.of("무주택세대구성원", "전년도 도시근로자 가구원수별 월평균소득 100% 이하"), List.of(target),
                        content.commonChecks().getFirst().evidenceIds()))).toList(),
                noChecks.quantities(), noChecks.rentOffers(), noChecks.schedules(), noChecks.commonChecks(),
                noChecks.qualifications());
        EligibilityContent moved = withDirect.apply(
                new EligibilityContent.GuidanceTarget(EligibilityContent.TargetScope.ANNOUNCEMENT, null, null));
        String otherPath = content.paths().stream().filter(path -> !path.label().equals("청년")).findFirst().orElseThrow().id();
        String unit = content.supplyUnits().getFirst().id();

        assertThatThrownBy(() -> validate(noChecks)).hasMessageContaining("아무 조건도 구조화하지 않은 경로");
        // 그 경로의 모든 선택지에 걸리지 않는 직접 확인(다른 경로, 공급단위 하나)으로는 조건 없는 경로를 허용하지 않는다.
        assertThatThrownBy(() -> validate(withDirect.apply(
                new EligibilityContent.GuidanceTarget(EligibilityContent.TargetScope.PATH, otherPath, null))))
                .hasMessageContaining("아무 조건도 구조화하지 않은 경로");
        assertThatThrownBy(() -> validate(withDirect.apply(
                new EligibilityContent.GuidanceTarget(EligibilityContent.TargetScope.UNIT, null, unit))))
                .hasMessageContaining("아무 조건도 구조화하지 않은 경로");
        validate(moved);
        EligibilityDecision.OptionDecision youth = option(moved, b(), "청년");
        assertThat(youth.status()).isEqualTo(Status.UNDETERMINED);
        assertThat(youth.directCheckGuidanceIds()).contains("direct-common");
    }

    @Test
    void 신청자격_근거가_없으면_초안을_만들지_않는다() {
        assertThatThrownBy(() -> draft(Map.of())).isInstanceOf(EligibilityDraftUnavailableException.class)
                .hasMessageContaining("근거가 없어");
    }

    private Status youth(EligibilityContent content, EligibilityProfile profile) {
        return status(content, profile, "청년");
    }

    private Status status(EligibilityContent content, EligibilityProfile profile, String pathLabel) {
        return option(content, profile, pathLabel).status();
    }

    private EligibilityDecision.OptionDecision option(EligibilityContent content, EligibilityProfile profile,
            String pathLabel) {
        EligibilityDecision decision = new EligibilityEvaluator().evaluate(content, profile, STANDARDS, regions);
        return decision.options().stream().filter(option -> option.pathLabel().equals(pathLabel))
                .findFirst().orElseThrow();
    }

    private static Guidance guidance(EligibilityContent content, String id) {
        return content.guidances().stream().filter(guidance -> guidance.id().equals(id)).findFirst().orElseThrow();
    }

    private static EligibilityContent draft(Map<String, Quote> quotes) {
        return draft(quotes, List.of());
    }

    /** 변환한 초안은 관리자 저장과 같은 검증기를 통과해야 한다. */
    private static EligibilityContent draft(Map<String, Quote> quotes, List<Requirement> youthExtra) {
        EligibilityContent content = ExtractedEligibilityDraft.build(source(quotes, null, youthExtra)).content();
        validate(content);
        return content;
    }

    private static void validate(EligibilityContent content) {
        new EligibilityContentValidator(new RegionMembership() {
            public Match match(Set<String> members, String supplied) {
                return Match.NO_MATCH;
            }

            public boolean isKnown(String code) {
                return code != null;
            }
        }, Set.of(1L)).validate(content, false);
    }

    /** 주어진 경로와, 그 경로 대상을 모두 담은 공급행 하나로 만든 초안. 공통 요건은 기본 픽스처와 같다. */
    private static EligibilityContent draft(Map<String, Quote> quotes, List<Route> routes, List<Target> targets) {
        Source base = source(quotes, null, List.of());
        ExtractedEligibility eligibility = new ExtractedEligibility(base.eligibility().common(), routes, List.of(), quotes, List.of());
        List<Unit> units = List.of(new Unit("1", "인천석남", "21A", new BigDecimal("21.00"), 10L, 20L, "행복주택",
                List.of("28237"), targets));
        EligibilityContent content = ExtractedEligibilityDraft.build(new Source(base.referenceDate(), base.document(), units,
                eligibility, base.incomeTables(), base.regionCodes())).content();
        validate(content);
        return content;
    }

    /** 주어진 경로와 공급행들로 만든 초안. 공통 요건은 기본 픽스처와 같다. */
    private static EligibilityContent draft(Map<String, Quote> quotes, List<Route> routes, Collection<Unit> units) {
        return build(quotes, routes, units).content();
    }

    private static ExtractedEligibilityDraft.Draft build(List<Route> routes, List<Unit> units) {
        return build(evidence(), routes, units);
    }

    private static ExtractedEligibilityDraft.Draft build(Map<String, Quote> quotes, List<Route> routes,
            Collection<Unit> units) {
        Source base = source(quotes, null, List.of());
        ExtractedEligibility eligibility = new ExtractedEligibility(base.eligibility().common(), routes, List.of(), quotes, List.of());
        ExtractedEligibilityDraft.Draft draft = ExtractedEligibilityDraft.build(new Source(base.referenceDate(), base.document(),
                List.copyOf(units), eligibility, base.incomeTables(), base.regionCodes()));
        validate(draft.content());
        return draft;
    }

    private EligibilityContent byArea(List<Unit> units) {
        return ExtractedEligibilityDraft.build(source(areaEligibility(), units)).content();
    }

    private static ExtractedEligibility areaEligibility() {
        Group common = new Group(COMMON, List.of(areaIncome("이하", 120, COMMON + ".requirements[0]"),
                areaIncome("초과", 150, COMMON + ".requirements[1]")), List.of());
        return new ExtractedEligibility(common, List.of(), List.of(), evidence(), List.of());
    }

    private static Source source(ExtractedEligibility eligibility, List<Unit> units) {
        Source base = source(evidence(), null, List.of());
        return new Source(base.referenceDate(), base.document(), units, eligibility, base.incomeTables(), base.regionCodes());
    }

    private static Unit areaUnit(String key, String area) {
        return new Unit(key, "마곡 16단지", "형" + key, area == null ? null : new BigDecimal(area), 10L, 20L, "장기전세",
                List.of("11500"), List.of(new Target("일반", 10)));
    }

    private static Requirement areaIncome(String side, int percent, String path) {
        return Requirement.of(RequirementKind.INCOME, "HOUSEHOLD", null, null, null, "URBAN_WORKER_MONTHLY_INCOME", 2025,
                percent, Map.of(), List.of(), null, List.of(), List.of(), List.of(),
                "(전용면적 60㎡ " + side + ") 월평균소득의 " + percent + "% 이하일 것", path);
    }

    private static Unit unit(String key, Target... targets) {
        return unit(key, "21A", targets);
    }

    private static Unit unit(String key, String typeLabel, Target... targets) {
        return new Unit(key, "인천석남", typeLabel, new BigDecimal("21.00"), 10L, 20L, "행복주택", List.of("28237"),
                List.of(targets), 5);
    }

    /** 매입임대 주택군 하나. 당첨 모집수가 없고 공급대상은 주택목록의 금액 열 이름이다. */
    private static Unit purchased(Target... targets) {
        return new Unit("1", "모집단위 A", "주택군", null, null, null, "매입임대", List.of("28237"), List.of(targets));
    }

    private static Route tierRoute(String name, String supplyTarget) {
        return new Route(name, List.of(supplyTarget), new Group(YOUTH, List.of(age(YOUTH + ".requirements[0]")), List.of()));
    }

    private static List<String> targetsOf(EligibilityContent content, String pathLabel) {
        return content.options().stream().filter(option -> label(content, option).equals(pathLabel))
                .flatMap(option -> option.supplyTargets().stream()).map(EligibilityContent.SupplyTarget::label).toList();
    }

    /** 신혼부부와 주거약자용 신혼부부. 공고문이 소속 대상을 나누지 않아 둘 다 같은 공급대상을 가리킨다. */
    private static List<Route> coupleRoutes() {
        return List.of(
                new Route("신혼부부", List.of("신혼부부·한부모가족"), List.of(), List.of(SupplyTargetGroup.NEWLYWED),
                        new Group(COUPLE, List.of(family(COUPLE + ".requirements[0]")), List.of())),
                new Route("주거약자용 신혼부부", List.of("신혼부부·한부모가족"), List.of(),
                        List.of(SupplyTargetGroup.NEWLYWED, SupplyTargetGroup.HOUSING_VULNERABLE),
                        new Group(WELFARE, List.of(), List.of())));
    }

    private static String label(EligibilityContent content, ApplicationOption option) {
        return content.paths().stream().filter(path -> path.id().equals(option.pathId())).findFirst().orElseThrow().label();
    }

    private static List<String> units(EligibilityContent content, String pathLabel) {
        return content.options().stream().filter(option -> label(content, option).equals(pathLabel))
                .map(ApplicationOption::supplyUnitId).toList();
    }

    private static ExtractedEligibilityDraft.Draft build(Map<String, Quote> quotes) {
        return ExtractedEligibilityDraft.build(source(quotes, null, List.of()));
    }

    private static Source source(Map<String, Quote> quotes, List<Unit> customUnits, List<Requirement> youthExtra) {
        Group common = new Group(COMMON, List.of(
                requirement(RequirementKind.NO_HOUSE, "HOUSEHOLD", COMMON + ".requirements[0]", "무주택세대구성원"),
                income(COMMON + ".requirements[1]")), List.of());
        List<Route> routes = List.of(
                new Route("청년", List.of("청년"), new Group(YOUTH, Stream.concat(
                        Stream.of(age(YOUTH + ".requirements[0]")), youthExtra.stream()).toList(), List.of())),
                new Route("신혼부부", List.of("신혼부부·한부모가족"), new Group(COUPLE, List.of(
                        family(COUPLE + ".requirements[0]"),
                        requirement(RequirementKind.OTHER, null, COUPLE + ".requirements[1]", "입주 전까지 주택청약종합저축 가입"),
                        requirement(RequirementKind.ASSETS, "HOUSEHOLD", COUPLE + ".requirements[2]", "총자산 34,500만원 이하")),
                        List.of())),
                new Route("주거급여수급자", List.of("주거급여 수급자"), new Group(WELFARE, List.of(), List.of(
                        new Qualification("주거급여 수급자", "「주거급여법」", "수급권자 또는 수급자", WELFARE + ".qualifications[0]"),
                        new Qualification("생계급여 수급자", null, "수급자", WELFARE + ".qualifications[1]")))),
                new Route("사라진 대상", List.of(), new Group(MISSING, List.of(), List.of())));
        ExtractedEligibility eligibility = new ExtractedEligibility(common, routes, List.of(), quotes, List.of());
        List<Unit> units = customUnits != null ? customUnits : List.of(
                new Unit("1", "인천석남", "21A", new BigDecimal("21.00"), 10L, 20L, "행복주택", List.of("28237"), List.of(
                        new Target("청년", 10), new Target("신혼부부·한부모가족", 5), new Target("주거급여  수급자", 3))),
                new Unit("2", "인천석남", "36A", new BigDecimal("36.00"), 10L, 21L, "행복주택", List.of("28237"),
                        List.of(new Target("청년", 0), new Target("신혼부부·한부모가족", null))));
        return new Source(POSTED,
                new Document("notice.pdf", "https://apply.lh.or.kr/notice.pdf", 23, "a".repeat(64)), units,
                eligibility, Map.of("URBAN_WORKER_MONTHLY_INCOME:2025", 1L), name -> List.of());
    }

    private static Map<String, Quote> evidence() {
        Map<String, Quote> quotes = new LinkedHashMap<>();
        for (String path : List.of(COMMON + ".requirements[0]", COMMON + ".requirements[1]", YOUTH + ".requirements[0]",
                COUPLE + ".requirements[0]", COUPLE + ".requirements[1]", COUPLE + ".requirements[2]",
                WELFARE + ".qualifications[0]", WELFARE + ".qualifications[1]", YOUTH + ".requirements[1]")) {
            quotes.put(path, new Quote(3, "원문 " + path));
        }
        return quotes;
    }

    private static EligibilityProfile without(EligibilityProfile profile, ProfileField field) {
        Map<ProfileField, InputValue> values = new EnumMap<>(profile.facts());
        values.remove(field);
        return new EligibilityProfile(profile.familyDetailsState(), values);
    }

    private static Requirement requirement(RequirementKind kind, String scope, String path, String asWritten) {
        return Requirement.of(kind, scope, null, null, null, null, null, null, Map.of(), List.of(), null, List.of(),
                List.of(), List.of(), asWritten, path);
    }

    private static Requirement age(String path) {
        return Requirement.of(RequirementKind.AGE, "APPLICANT", 19, 39, null, null, null, null, Map.of(), List.of(), null, List.of(),
                List.of(), List.of(), "만 19세 이상 39세 이하", path);
    }

    private static Requirement family(String path) {
        return Requirement.of(RequirementKind.FAMILY_TYPE, null, null, null, null, null, null, null, Map.of(), List.of(), null,
                List.of(), List.of("COUPLE_OR_ENGAGED"), List.of(), "혼인 중인 자", path);
    }

    private static Requirement carValue(String adjustment) {
        return Requirement.of(RequirementKind.CAR_VALUE, "HOUSEHOLD", null, null, null, null, null, null, Map.of(),
                List.of(new Adjustment(AdjustmentKind.CHILDBIRTH, adjustment)), 45_420_000L, List.of(), List.of(), List.of(),
                "세대구성원 전원이 보유하고 있는 개별 자동차가액 ( 4,542 )만원 이하", YOUTH + ".requirements[1]");
    }

    private static EligibilityProfile withChildren(EligibilityProfile profile, long count, LocalDate youngest) {
        return with(with(with(profile, HAS_CHILDREN_OR_PREGNANCY, true), CHILDREN_COUNT_INCLUDING_FETUS, count),
                YOUNGEST_CHILD, new DateEvent("BORN", youngest));
    }

    private static List<Requirement> dualIncome() {
        return dualIncome(null);
    }

    private static List<Requirement> dualIncome(String asWritten) {
        return dualIncome(Map.of(), asWritten);
    }

    private static List<Requirement> dualIncome(Map<Long, Integer> sizeExtra, String... asWritten) {
        List<Adjustment> adjustments = Arrays.stream(asWritten).map(text -> new Adjustment(AdjustmentKind.DUAL_INCOME, text)).toList();
        return List.of(Requirement.of(RequirementKind.INCOME, "HOUSEHOLD", null, null, null, "URBAN_WORKER_MONTHLY_INCOME", 2025, 100,
                sizeExtra, adjustments, null, List.of(), List.of(), List.of(), "월평균소득 100% 이하(맞벌이 120%)",
                YOUTH + ".requirements[1]"));
    }

    private static List<Requirement> applicantIncome() {
        return List.of(Requirement.of(RequirementKind.INCOME, "APPLICANT", null, null, null, "URBAN_WORKER_MONTHLY_INCOME", 2025, 100,
                Map.of(), List.of(), null, List.of(), List.of(), List.of(), "본인 월평균소득 100% 이하", YOUTH + ".requirements[1]"));
    }

    private static Requirement income(String path) {
        return Requirement.of(RequirementKind.INCOME, "HOUSEHOLD", null, null, null, "URBAN_WORKER_MONTHLY_INCOME", 2025, 100,
                Map.of(1L, 20, 2L, 10), List.of(new Adjustment(AdjustmentKind.CHILDBIRTH, null)), null, List.of(), List.of(), List.of(),
                "전년도 도시근로자 가구원수별 월평균소득 100% 이하", path);
    }
}
