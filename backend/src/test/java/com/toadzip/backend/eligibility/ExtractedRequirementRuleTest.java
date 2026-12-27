package com.toadzip.backend.eligibility;

import static com.toadzip.backend.eligibility.domain.ProfileField.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.eligibility.domain.EligibilityContent;
import com.toadzip.backend.eligibility.domain.EligibilityContent.EligibilityPath;
import com.toadzip.backend.eligibility.domain.EligibilityContent.ProfileCheck;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Group;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Quote;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Requirement;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.RequirementKind;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Route;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.Document;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.Source;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.Target;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.Unit;
import com.toadzip.backend.eligibility.domain.ProfileRule;
import com.toadzip.backend.eligibility.domain.ProfileRule.Combination;
import com.toadzip.backend.eligibility.domain.ProfileRule.Equals;
import com.toadzip.backend.eligibility.domain.ProfileRule.IncomeCeiling;
import com.toadzip.backend.eligibility.domain.ProfileRule.IncomeLimit;
import com.toadzip.backend.eligibility.domain.ProfileRule.MoneyCeiling;
import com.toadzip.backend.eligibility.domain.ProfileRule.Range;
import com.toadzip.backend.eligibility.domain.ProfileRule.RegionIn;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * 추출 요건 하나가 종류·범위·칸 값에 따라 어떤 판정 조건이 되는지(조건이 되지 않으면 목록으로 빠지는지) 지금 동작 그대로 고정한다.
 * 신청 대상 하나에 요건 하나만 두고, 그 대상 경로의 판정 조건을 본다.
 */
class ExtractedRequirementRuleTest {
    private static final String TARGET = "eligibility.targets[0]";
    private static final String PATH = TARGET + ".requirements[0]";
    private static final long INCOME_TABLE = 1L;

    static Stream<Arguments> requirements() {
        return Stream.of(
                Arguments.of(range(RequirementKind.AGE, "APPLICANT", 19, 39),
                        List.of(new Range(Range.Kind.AGE, BIRTH_DATE, 19, 39))),
                Arguments.of(range(RequirementKind.AGE, "APPLICANT", null, 39),
                        List.of(new Range(Range.Kind.AGE, BIRTH_DATE, 0, 39))),
                Arguments.of(range(RequirementKind.AGE, "APPLICANT", 65, null),
                        List.of(new Range(Range.Kind.AGE, BIRTH_DATE, 65, 150))),
                Arguments.of(range(RequirementKind.AGE, "YOUNGEST_CHILD", null, 6),
                        List.of(new Range(Range.Kind.AGE, YOUNGEST_CHILD, 0, 6))),
                Arguments.of(range(RequirementKind.AGE, "HOUSEHOLD", 19, 39), List.of()),
                Arguments.of(range(RequirementKind.AGE, "APPLICANT", 40, 39), List.of()),
                Arguments.of(range(RequirementKind.AGE, "APPLICANT", null, null), List.of()),
                Arguments.of(scoped(RequirementKind.NO_HOUSE, "APPLICANT"),
                        List.of(new Equals(APPLICANT_OWNS_HOUSE, "false"))),
                Arguments.of(scoped(RequirementKind.NO_HOUSE, "HOUSEHOLD"),
                        List.of(new Equals(FAMILY_OWNS_HOUSE, "false"))),
                Arguments.of(scoped(RequirementKind.NO_HOUSE, null), List.of()),
                Arguments.of(scoped(RequirementKind.NO_CAR, "APPLICANT"),
                        List.of(new Equals(APPLICANT_OWNS_CAR, "false"))),
                Arguments.of(scoped(RequirementKind.NO_CAR, "HOUSEHOLD"),
                        List.of(new Equals(FAMILY_OWNS_CAR, "false"))),
                Arguments.of(money(RequirementKind.ASSETS, "HOUSEHOLD", 345_000_000L),
                        List.of(new MoneyCeiling(FAMILY_TOTAL_ASSETS, 345_000_000L))),
                Arguments.of(money(RequirementKind.ASSETS, "APPLICANT", 254_000_000L),
                        List.of(new MoneyCeiling(APPLICANT_ASSETS, 254_000_000L))),
                Arguments.of(money(RequirementKind.ASSETS, "HOUSEHOLD", null), List.of()),
                Arguments.of(money(RequirementKind.CAR_VALUE, "HOUSEHOLD", 45_420_000L),
                        List.of(new MoneyCeiling(FAMILY_CAR_VALUE, 45_420_000L))),
                Arguments.of(money(RequirementKind.CAR_VALUE, "APPLICANT", 37_080_000L),
                        List.of(new MoneyCeiling(APPLICANT_CAR_VALUE, 37_080_000L))),
                Arguments.of(income("HOUSEHOLD", 2025, 100, Map.of(1L, 20)), List.of(new IncomeCeiling(
                        HOUSEHOLD_MONTHLY_INCOME,
                        new IncomeLimit(INCOME_TABLE, 100, Map.of(1L, 20), REGISTERED_FAMILY_COUNT, null)))),
                Arguments.of(income("APPLICANT", 2025, 100, Map.of()), List.of()),
                Arguments.of(income("HOUSEHOLD", 2024, 100, Map.of()), List.of()),
                Arguments.of(income("HOUSEHOLD", 2025, 0, Map.of()), List.of()),
                Arguments.of(residence(List.of("서울특별시", "경기도 수원시"), null),
                        List.of(new RegionIn(RESIDENCE_REGION, List.of("11", "41110")))),
                Arguments.of(residence(List.of("서울특별시"), 12), List.of(new Combination(Combination.Kind.ALL, List.of(
                        new RegionIn(RESIDENCE_REGION, List.of("11")),
                        new Range(Range.Kind.NUMBER, CURRENT_REGION_RESIDENCE_MONTHS, 12, 1800))))),
                Arguments.of(residence(List.of("서울특별시", "모르는 지역"), null), List.of()),
                Arguments.of(residence(List.of(), null), List.of()),
                Arguments.of(range(RequirementKind.MARRIAGE_PERIOD, null, null, 7),
                        List.of(new Range(Range.Kind.MONTHS_SINCE, MARRIAGE_EVENT, 0, 84))),
                Arguments.of(range(RequirementKind.MARRIAGE_PERIOD, null, null, null), List.of()),
                Arguments.of(family(List.of("COUPLE_OR_ENGAGED")), List.of(new Equals(FAMILY_TYPE, "COUPLE_OR_ENGAGED"))),
                Arguments.of(family(List.of("COUPLE_OR_ENGAGED", "SINGLE_PARENT")),
                        List.of(new Combination(Combination.Kind.ANY, List.of(
                                new Equals(FAMILY_TYPE, "COUPLE_OR_ENGAGED"), new Equals(FAMILY_TYPE, "SINGLE_PARENT"))))),
                // 공고의 '혼인 중이 아닐 것'은 자녀를 혼자 키우는 사람도 맞는다. 입력은 미혼과 한부모를 나눠 받는다.
                Arguments.of(family(List.of("UNMARRIED")), List.of(new Combination(Combination.Kind.ANY, List.of(
                        new Equals(FAMILY_TYPE, "UNMARRIED"), new Equals(FAMILY_TYPE, "SINGLE_PARENT"))))),
                Arguments.of(family(List.of("UNMARRIED", "SINGLE_PARENT")),
                        List.of(new Combination(Combination.Kind.ANY, List.of(
                                new Equals(FAMILY_TYPE, "UNMARRIED"), new Equals(FAMILY_TYPE, "SINGLE_PARENT"))))),
                Arguments.of(family(List.of()), List.of()),
                Arguments.of(scoped(RequirementKind.UNIVERSITY_STUDENT, null),
                        List.of(new Equals(IS_UNIVERSITY_STUDENT, "true"))),
                Arguments.of(scoped(RequirementKind.JOB_SEEKER, null), List.of(new Equals(IS_JOB_SEEKER, "true"))),
                Arguments.of(anyOf(List.of(scoped(RequirementKind.UNIVERSITY_STUDENT, null),
                                scoped(RequirementKind.JOB_SEEKER, null))),
                        List.of(new Combination(Combination.Kind.ANY, List.of(
                                new Equals(IS_UNIVERSITY_STUDENT, "true"), new Equals(IS_JOB_SEEKER, "true"))))),
                Arguments.of(anyOf(List.of(scoped(RequirementKind.UNIVERSITY_STUDENT, null),
                        scoped(RequirementKind.OTHER, null))), List.of()),
                Arguments.of(anyOf(List.of()), List.of()),
                Arguments.of(scoped(RequirementKind.OTHER, null), List.of()),
                Arguments.of(scoped(RequirementKind.UNKNOWN, "APPLICANT"), List.of()));
    }

    @ParameterizedTest
    @MethodSource("requirements")
    void 요건_종류와_범위마다_만드는_판정_조건(Requirement requirement, List<ProfileRule> expected) {
        assertThat(rules(requirement)).isEqualTo(expected);
    }

    private static List<ProfileRule> rules(Requirement requirement) {
        Group common = new Group("eligibility.common", List.of(), List.of());
        Route route = new Route("청년", List.of("청년"), new Group(TARGET, List.of(requirement), List.of()));
        ExtractedEligibility eligibility = new ExtractedEligibility(common, List.of(route), List.of(),
                Map.of(PATH, new Quote(3, "원문")), List.of());
        Unit unit = new Unit("1", "인천석남", "21A", new BigDecimal("21.00"), 10L, 20L, "행복주택", List.of("28237"),
                List.of(new Target("청년", 10)));
        Map<String, List<String>> codes = Map.of("서울특별시", List.of("11"), "경기도 수원시", List.of("41110"));
        Source source = new Source(LocalDate.of(2026, 9, 30),
                new Document("notice.pdf", "https://apply.lh.or.kr/notice.pdf", 23, "a".repeat(64)), List.of(unit),
                eligibility, Map.of("URBAN_WORKER_MONTHLY_INCOME:2025", INCOME_TABLE),
                name -> codes.getOrDefault(name, List.of()));
        EligibilityContent content = ExtractedEligibilityDraft.build(source).content();
        EligibilityPath path = content.paths().stream().filter(candidate -> candidate.label().equals("청년"))
                .findFirst().orElseThrow();
        return path.checks().stream().map(ProfileCheck::rule).toList();
    }

    private static Requirement scoped(RequirementKind kind, String scope) {
        return requirement(kind, scope, null, null, null, null, null, null, Map.of(), null, List.of(), List.of(),
                List.of());
    }

    private static Requirement range(RequirementKind kind, String scope, Integer minimum, Integer maximum) {
        return requirement(kind, scope, minimum, maximum, null, null, null, null, Map.of(), null, List.of(), List.of(),
                List.of());
    }

    private static Requirement money(RequirementKind kind, String scope, Long maximumKrw) {
        return requirement(kind, scope, null, null, null, null, null, null, Map.of(), maximumKrw, List.of(), List.of(),
                List.of());
    }

    private static Requirement income(String scope, int baseYear, int percent, Map<Long, Integer> sizeExtra) {
        return requirement(RequirementKind.INCOME, scope, null, null, null, "URBAN_WORKER_MONTHLY_INCOME", baseYear,
                percent, sizeExtra, null, List.of(), List.of(), List.of());
    }

    private static Requirement residence(List<String> regions, Integer minimumMonths) {
        return requirement(RequirementKind.RESIDENCE, null, null, null, minimumMonths, null, null, null, Map.of(), null,
                regions, List.of(), List.of());
    }

    private static Requirement family(List<String> familyTypes) {
        return requirement(RequirementKind.FAMILY_TYPE, null, null, null, null, null, null, null, Map.of(), null,
                List.of(), familyTypes, List.of());
    }

    private static Requirement anyOf(List<Requirement> options) {
        return requirement(RequirementKind.ANY_OF, null, null, null, null, null, null, null, Map.of(), null, List.of(),
                List.of(), options);
    }

    private static Requirement requirement(RequirementKind kind, String scope, Integer minimum, Integer maximum,
            Integer minimumMonths, String incomeStandard, Integer incomeBaseYear, Integer percent,
            Map<Long, Integer> sizeExtra, Long maximumKrw, List<String> regions, List<String> familyTypes,
            List<Requirement> options) {
        return Requirement.of(kind, scope, minimum, maximum, minimumMonths, incomeStandard, incomeBaseYear, percent,
                sizeExtra, List.of(), maximumKrw, regions, familyTypes, options, "원문 요건", PATH);
    }
}
