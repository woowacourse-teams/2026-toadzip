package com.toadzip.backend.eligibility;

import static com.toadzip.backend.eligibility.domain.ProfileField.*;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.eligibility.domain.ProfileField;
import com.toadzip.backend.eligibility.domain.ProfileRule;
import com.toadzip.backend.eligibility.domain.ProfileRule.Combination;
import com.toadzip.backend.eligibility.domain.ProfileRule.Equals;
import com.toadzip.backend.eligibility.domain.ProfileRule.IncomeCeiling;
import com.toadzip.backend.eligibility.domain.ProfileRule.IncomeLimit;
import com.toadzip.backend.eligibility.domain.ProfileRule.MoneyCeiling;
import com.toadzip.backend.eligibility.domain.ProfileRule.Range;
import com.toadzip.backend.eligibility.domain.ProfileRule.RegionIn;
import com.toadzip.backend.eligibility.domain.ProfileRuleValidator;
import com.toadzip.backend.eligibility.exception.InvalidEligibilityException;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** 저장하는 판정 조건이 종류마다 받는 항목·값의 범위를 지금 동작 그대로 고정한다. */
class ProfileRuleValidatorTest {
    private static final long STANDARD_ID = 7L;
    private static final ProfileRuleValidator VALIDATOR = new ProfileRuleValidator(Set.of(STANDARD_ID));

    static Stream<ProfileRule> accepted() {
        return Stream.of(
                new Equals(IS_JOB_SEEKER, "true"),
                new Equals(FAMILY_OWNS_HOUSE, "false"),
                new Equals(FAMILY_TYPE, "COUPLE_OR_ENGAGED"),
                new Equals(REGISTERED_FAMILY_COUNT, "100"),
                new Range(Range.Kind.AGE, BIRTH_DATE, 0, 150),
                new Range(Range.Kind.AGE, YOUNGEST_CHILD, 0, 6),
                new Range(Range.Kind.NUMBER, CHILDREN_COUNT_INCLUDING_FETUS, 2, 2),
                new Range(Range.Kind.NUMBER, CURRENT_REGION_RESIDENCE_MONTHS, 0, 1800),
                new Range(Range.Kind.DAYS_FROM_REFERENCE, CURRENT_LEASE_END_DATE, -36525, 36525),
                new Range(Range.Kind.MONTHS_SINCE, MARRIAGE_EVENT, 0, 1800),
                new RegionIn(RESIDENCE_REGION, List.of("11")),
                new MoneyCeiling(FAMILY_TOTAL_ASSETS, 0),
                new IncomeCeiling(HOUSEHOLD_MONTHLY_INCOME,
                        new IncomeLimit(STANDARD_ID, 1000, Map.of(100L, 1000, 1L, 0), REGISTERED_FAMILY_COUNT, null)),
                new IncomeCeiling(PARENTS_MONTHLY_INCOME, new IncomeLimit(STANDARD_ID, 1, Map.of(), null, 100L)),
                new Combination(Combination.Kind.ANY, Collections.nCopies(32, new Equals(IS_JOB_SEEKER, "true"))),
                nested(8));
    }

    @ParameterizedTest
    @MethodSource("accepted")
    void 받는_조건(ProfileRule rule) {
        assertThatCode(() -> VALIDATOR.validate(rule)).doesNotThrowAnyException();
    }

    static Stream<Arguments> rejected() {
        return Stream.of(
                Arguments.of(null, "기본 조건의 연산이 필요합니다."),
                Arguments.of(nested(9), "기본 조건의 크기 또는 깊이를 초과했습니다."),
                Arguments.of(new Combination(Combination.Kind.ALL, Collections.nCopies(8,
                                new Combination(Combination.Kind.ALL, Collections.nCopies(32,
                                        new Equals(IS_JOB_SEEKER, "true"))))),
                        "기본 조건의 크기 또는 깊이를 초과했습니다."),
                Arguments.of(new Combination(Combination.Kind.ALL, List.of()), "조건 조합은 비어 있을 수 없습니다."),
                Arguments.of(new Combination(Combination.Kind.ANY,
                                Collections.nCopies(33, new Equals(IS_JOB_SEEKER, "true"))),
                        "조건 조합은 비어 있을 수 없습니다."),
                Arguments.of(new Equals(IS_JOB_SEEKER, "yes"), "불리언 기준이 올바르지 않습니다."),
                Arguments.of(new Equals(FAMILY_TYPE, "MARRIED"), "가족 형태 기준이 올바르지 않습니다."),
                Arguments.of(new Equals(REGISTERED_FAMILY_COUNT, "1000"), "일치 비교에 지원하지 않는 입력입니다."),
                Arguments.of(new Equals(APPLICANT_ASSETS, "0"), "일치 비교에 지원하지 않는 입력입니다."),
                Arguments.of(new Range(Range.Kind.AGE, MARRIAGE_EVENT, 0, 10), "나이 비교 항목이 아닙니다."),
                Arguments.of(new Range(Range.Kind.AGE, BIRTH_DATE, 0, 151), "기간 범위가 올바르지 않습니다."),
                Arguments.of(new Range(Range.Kind.AGE, BIRTH_DATE, 40, 39), "기간 범위가 올바르지 않습니다."),
                Arguments.of(new Range(Range.Kind.NUMBER, APPLICANT_ASSETS, 0, 10),
                        "인원 또는 거주기간만 수치 범위로 비교합니다."),
                Arguments.of(new Range(Range.Kind.NUMBER, CURRENT_REGION_RESIDENCE_MONTHS, -1, 10),
                        "기간 범위가 올바르지 않습니다."),
                Arguments.of(new Range(Range.Kind.NUMBER, CURRENT_REGION_RESIDENCE_MONTHS, 0, 1801),
                        "기간 범위가 올바르지 않습니다."),
                Arguments.of(new Range(Range.Kind.DAYS_FROM_REFERENCE, BIRTH_DATE, 0, 10), "계약 종료일 비교 항목이 아닙니다."),
                Arguments.of(new Range(Range.Kind.DAYS_FROM_REFERENCE, CURRENT_LEASE_END_DATE, -36526, 0),
                        "기준일 전후 일수 범위가 올바르지 않습니다."),
                Arguments.of(new Range(Range.Kind.DAYS_FROM_REFERENCE, CURRENT_LEASE_END_DATE, 10, 9),
                        "기준일 전후 일수 범위가 올바르지 않습니다."),
                Arguments.of(new Range(Range.Kind.MONTHS_SINCE, YOUNGEST_CHILD, 0, 10), "혼인신고일만 혼인기간으로 비교합니다."),
                Arguments.of(new Range(Range.Kind.MONTHS_SINCE, MARRIAGE_EVENT, 0, 1801), "기간 범위가 올바르지 않습니다."),
                Arguments.of(new RegionIn(RESIDENCE_REGION, List.of()), "거주지역 목록이 필요합니다."),
                Arguments.of(new RegionIn(BIRTH_DATE, List.of("11")), "거주지역 목록이 필요합니다."),
                Arguments.of(new MoneyCeiling(REGISTERED_FAMILY_COUNT, 1), "금액 상한이 필요합니다."),
                Arguments.of(new MoneyCeiling(APPLICANT_ASSETS, -1), "금액 상한이 필요합니다."),
                Arguments.of(income(APPLICANT_ASSETS, new IncomeLimit(STANDARD_ID, 100, Map.of(), null, 1L)),
                        "소득 입력만 소득표와 비교할 수 있습니다."),
                Arguments.of(income(new IncomeLimit(8L, 100, Map.of(), null, 1L)), "소득 기준표를 찾을 수 없습니다."),
                Arguments.of(income(new IncomeLimit(STANDARD_ID, 0, Map.of(), null, 1L)), "소득 비율이 올바르지 않습니다."),
                Arguments.of(income(new IncomeLimit(STANDARD_ID, 1001, Map.of(), null, 1L)), "소득 비율이 올바르지 않습니다."),
                Arguments.of(income(new IncomeLimit(STANDARD_ID, 100, Map.of(), null, null)),
                        "가구원수 기준을 하나만 선택해야 합니다."),
                Arguments.of(income(new IncomeLimit(STANDARD_ID, 100, Map.of(), REGISTERED_FAMILY_COUNT, 1L)),
                        "가구원수 기준을 하나만 선택해야 합니다."),
                Arguments.of(income(new IncomeLimit(STANDARD_ID, 100, Map.of(), CHILDREN_COUNT_INCLUDING_FETUS, null)),
                        "현재 수집하지 않는 가구원수를 사용할 수 없습니다."),
                Arguments.of(income(new IncomeLimit(STANDARD_ID, 100, Map.of(), null, 0L)), "고정 가구원수가 올바르지 않습니다."),
                Arguments.of(income(new IncomeLimit(STANDARD_ID, 100, Map.of(), null, 101L)), "고정 가구원수가 올바르지 않습니다."),
                Arguments.of(income(new IncomeLimit(STANDARD_ID, 100, Map.of(0L, 10), null, 1L)),
                        "가구원수 가산이 올바르지 않습니다."),
                Arguments.of(income(new IncomeLimit(STANDARD_ID, 100, Map.of(101L, 10), null, 1L)),
                        "가구원수 가산이 올바르지 않습니다."),
                Arguments.of(income(new IncomeLimit(STANDARD_ID, 100, Map.of(2L, -1), null, 1L)),
                        "가구원수 가산이 올바르지 않습니다."),
                Arguments.of(income(new IncomeLimit(STANDARD_ID, 100, Map.of(2L, 1001), null, 1L)),
                        "가구원수 가산이 올바르지 않습니다."));
    }

    @ParameterizedTest
    @MethodSource("rejected")
    void 거절하는_조건(ProfileRule rule, String message) {
        assertThatThrownBy(() -> VALIDATOR.validate(rule))
                .isInstanceOf(InvalidEligibilityException.class)
                .hasMessage(message);
    }

    /** 깊이 depth까지 조합을 겹친 조건(맨 안쪽 비교 조건이 깊이 depth). */
    private static ProfileRule nested(int depth) {
        ProfileRule rule = new Equals(IS_JOB_SEEKER, "true");
        for (int level = 0; level < depth; level++) {
            rule = new Combination(Combination.Kind.ALL, List.of(rule));
        }
        return rule;
    }

    private static ProfileRule income(IncomeLimit limit) {
        return income(HOUSEHOLD_MONTHLY_INCOME, limit);
    }

    private static ProfileRule income(ProfileField field, IncomeLimit limit) {
        return new IncomeCeiling(field, limit);
    }
}
