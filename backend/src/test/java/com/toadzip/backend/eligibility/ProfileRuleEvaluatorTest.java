package com.toadzip.backend.eligibility;

import static com.toadzip.backend.eligibility.domain.ProfileField.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.eligibility.domain.DateEvent;
import com.toadzip.backend.eligibility.domain.EligibilityProfile;
import com.toadzip.backend.eligibility.domain.FamilyDetailsState;
import com.toadzip.backend.eligibility.domain.IncomeStandard;
import com.toadzip.backend.eligibility.domain.InputValue;
import com.toadzip.backend.eligibility.domain.ProfileField;
import com.toadzip.backend.eligibility.domain.ProfileRule;
import com.toadzip.backend.eligibility.domain.ProfileRule.Combination;
import com.toadzip.backend.eligibility.domain.ProfileRule.Equals;
import com.toadzip.backend.eligibility.domain.ProfileRule.IncomeCeiling;
import com.toadzip.backend.eligibility.domain.ProfileRule.IncomeLimit;
import com.toadzip.backend.eligibility.domain.ProfileRule.MoneyCeiling;
import com.toadzip.backend.eligibility.domain.ProfileRule.Range;
import com.toadzip.backend.eligibility.domain.ProfileRule.RegionIn;
import com.toadzip.backend.eligibility.domain.ProfileRuleEvaluator;
import com.toadzip.backend.eligibility.domain.RegionMembership;
import com.toadzip.backend.eligibility.domain.RuleReading;
import com.toadzip.backend.eligibility.domain.RuleReading.Status;
import com.toadzip.backend.eligibility.domain.ValueState;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 판정 조건 하나를 입력 상태(값 있음·모름·해당 없음·묻지 않음)마다 어떻게 읽는지 지금 동작 그대로 고정한다. 결과 상태뿐 아니라 화면에
 * 근거로 보이는 비교 값까지 본다.
 */
class ProfileRuleEvaluatorTest {
    private static final LocalDate REFERENCE = LocalDate.of(2026, 11, 6);
    private static final long STANDARD_ID = 7L;
    private static final IncomeStandard STANDARD =
            new IncomeStandard(STANDARD_ID, "STANDARD_MEDIAN_INCOME", 2026, "note", null, 3, Map.of(
                    1L, 3_000_000L, 2L, 4_000_000L, 3L, 5_000_001L));
    private static final RegionMembership REGIONS = new RegionMembership() {
        @Override
        public Match match(Set<String> members, String userRegion) {
            if (userRegion.equals("11")) {
                return Match.INSUFFICIENT_PRECISION;
            }
            if (members.contains(userRegion)) {
                return Match.MATCH;
            }
            return Match.NO_MATCH;
        }

        @Override
        public boolean isKnown(String code) {
            return true;
        }
    };

    @Test
    void 모르는_입력은_그_항목_입력을_요구한다() {
        RuleReading reading = read(EligibilityProfile.empty(), new Equals(IS_JOB_SEEKER, "true"));

        assertThat(reading).isEqualTo(new RuleReading(Status.INPUT_NEEDED, Set.of(IS_JOB_SEEKER), Map.of()));
    }

    @Test
    void 가족_형태를_모르면_가족_흐름_항목은_가족_형태_입력을_기다린다() {
        RuleReading reading = read(EligibilityProfile.empty(), new Equals(HAS_CHILDREN_OR_PREGNANCY, "true"));

        assertThat(reading).isEqualTo(new RuleReading(Status.INPUT_NEEDED, Set.of(FAMILY_TYPE), Map.of()));
    }

    @Test
    void 부모_소득은_예외_흐름을_가르는_네_항목을_모르면_그_항목들을_기다린다() {
        RuleReading reading = read(EligibilityProfile.empty(), new MoneyCeiling(PARENTS_MONTHLY_INCOME, 100));

        assertThat(reading).isEqualTo(new RuleReading(Status.INPUT_NEEDED,
                Set.of(FAMILY_TYPE, IS_UNIVERSITY_STUDENT, IS_HOUSEHOLD_SEPARATED, APPLICANT_MONTHLY_INCOME),
                Map.of()));
    }

    @Test
    void 미혼에게_묻지_않은_자녀_여부와_맞벌이는_없음으로_보고_비교한다() {
        EligibilityProfile unmarried = profile(Map.of(FAMILY_TYPE, "UNMARRIED"));

        assertThat(read(unmarried, new Equals(HAS_CHILDREN_OR_PREGNANCY, "false"))).isEqualTo(matched(true, Map.of(
                "field", HAS_CHILDREN_OR_PREGNANCY, "providedValue", false, "expected", "false", "operator", "EQ")));
        assertThat(read(unmarried, new Equals(IS_DUAL_INCOME, "true"))).isEqualTo(matched(false, Map.of(
                "field", IS_DUAL_INCOME, "providedValue", false, "expected", "true", "operator", "EQ")));
    }

    @Test
    void 미혼에게_묻지_않은_자녀_수는_0명으로_보고_비교한다() {
        EligibilityProfile unmarried = profile(Map.of(FAMILY_TYPE, "UNMARRIED"));

        assertThat(read(unmarried, new Range(Range.Kind.NUMBER, CHILDREN_COUNT_INCLUDING_FETUS, 1, 10)))
                .isEqualTo(matched(false, rangeValues(CHILDREN_COUNT_INCLUDING_FETUS, 0L, "PEOPLE", 0L, 1, 10)));
    }

    @Test
    void 미혼에게_묻지_않은_막내_생일과_혼인일은_해당_없음으로_미충족이다() {
        EligibilityProfile unmarried = profile(Map.of(FAMILY_TYPE, "UNMARRIED"));

        assertThat(read(unmarried, new Range(Range.Kind.AGE, YOUNGEST_CHILD, 0, 6))).isEqualTo(matched(false,
                Map.of("field", YOUNGEST_CHILD, "inputState", ValueState.NOT_APPLICABLE)));
        assertThat(read(unmarried, new Range(Range.Kind.MONTHS_SINCE, MARRIAGE_EVENT, 0, 84))).isEqualTo(
                matched(false, Map.of("field", MARRIAGE_EVENT, "inputState", ValueState.NOT_APPLICABLE)));
    }

    @Test
    void 가족_흐름이_아닌_항목을_묻지_않았으면_직접_확인이다() {
        EligibilityProfile couple = profile(Map.of(FAMILY_TYPE, "COUPLE_OR_ENGAGED"));

        assertThat(read(couple, new Equals(IS_HOUSEHOLD_SEPARATED, "true"))).isEqualTo(RuleReading.manual());
        assertThat(read(couple, new MoneyCeiling(PARENTS_MONTHLY_INCOME, 100))).isEqualTo(RuleReading.manual());
    }

    @Test
    void 자동차가_없으면_차량_가격을_몰라도_차량_가격_상한을_충족한다() {
        EligibilityProfile noCar = new EligibilityProfile(FamilyDetailsState.PROVIDED, Map.of(
                APPLICANT_OWNS_CAR, InputValue.provided(APPLICANT_OWNS_CAR, false), FAMILY_OWNS_CAR, InputValue.provided(FAMILY_OWNS_CAR, false)));

        assertThat(read(noCar, new MoneyCeiling(APPLICANT_CAR_VALUE, 10_000_000))).isEqualTo(matched(true,
                Map.of("field", APPLICANT_CAR_VALUE, "vehicleOwned", false)));
        assertThat(read(noCar, new MoneyCeiling(FAMILY_CAR_VALUE, 10_000_000))).isEqualTo(matched(true,
                Map.of("field", FAMILY_CAR_VALUE, "vehicleOwned", false)));
    }

    @Test
    void 자녀가_없어_해당_없음인_자녀_수는_0명으로_보고_비교한다() {
        EligibilityProfile noChildren = new EligibilityProfile(FamilyDetailsState.NOT_STARTED, Map.of(
                FAMILY_TYPE, InputValue.provided(FAMILY_TYPE, "COUPLE_OR_ENGAGED"),
                HAS_CHILDREN_OR_PREGNANCY, InputValue.provided(HAS_CHILDREN_OR_PREGNANCY, false),
                CHILDREN_COUNT_INCLUDING_FETUS, InputValue.notApplicable()));

        assertThat(read(noChildren, new Equals(CHILDREN_COUNT_INCLUDING_FETUS, "0"))).isEqualTo(matched(true,
                Map.of("field", CHILDREN_COUNT_INCLUDING_FETUS, "providedValue", 0L, "expected", "0",
                        "operator", "EQ")));
    }

    @Test
    void 그_밖의_해당_없음은_미충족이다() {
        EligibilityProfile noLease = new EligibilityProfile(FamilyDetailsState.NOT_STARTED, Map.of(
                CURRENT_LEASE_END_DATE, InputValue.notApplicable()));

        assertThat(read(noLease, new Range(Range.Kind.DAYS_FROM_REFERENCE, CURRENT_LEASE_END_DATE, -30, 90)))
                .isEqualTo(matched(false,
                        Map.of("field", CURRENT_LEASE_END_DATE, "inputState", ValueState.NOT_APPLICABLE)));
    }

    @Test
    void 일치_비교는_입력값의_문자열이_기준값과_같은지_본다() {
        EligibilityProfile user = profile(Map.of(REGISTERED_FAMILY_COUNT, 3, FAMILY_TYPE, "SINGLE_PARENT"));

        assertThat(read(user, new Equals(REGISTERED_FAMILY_COUNT, "3"))).isEqualTo(matched(true, Map.of(
                "field", REGISTERED_FAMILY_COUNT, "providedValue", 3L, "expected", "3", "operator", "EQ")));
        assertThat(read(user, new Equals(FAMILY_TYPE, "UNMARRIED"))).isEqualTo(matched(false, Map.of(
                "field", FAMILY_TYPE, "providedValue", "SINGLE_PARENT", "expected", "UNMARRIED", "operator", "EQ")));
    }

    @Test
    void 나이는_기준일의_만_나이로_비교한다() {
        LocalDate nineteenToday = LocalDate.of(2007, 11, 6);
        Range adult = new Range(Range.Kind.AGE, BIRTH_DATE, 19, 39);

        assertThat(read(profile(Map.of(BIRTH_DATE, "2007-11-06")), adult)).isEqualTo(matched(true,
                rangeValues(BIRTH_DATE, nineteenToday, "YEARS", 19L, 19, 39)));
        assertThat(read(profile(Map.of(BIRTH_DATE, "2007-11-07")), adult).status()).isEqualTo(Status.NOT_SATISFIED);
    }

    @Test
    void 막내_나이는_출산_예정이면_0세로_보고_실제_생년월일이_미래면_직접_확인이다() {
        DateEvent expected = new DateEvent("EXPECTED", LocalDate.of(2027, 3, 1));
        DateEvent bornLater = new DateEvent("BORN", LocalDate.of(2026, 12, 1));
        DateEvent born = new DateEvent("BORN", LocalDate.of(2020, 11, 6));
        Range young = new Range(Range.Kind.AGE, YOUNGEST_CHILD, 0, 6);

        assertThat(read(withChild(expected), young)).isEqualTo(matched(true,
                rangeValues(YOUNGEST_CHILD, expected, "YEARS", 0L, 0, 6)));
        assertThat(read(withChild(bornLater), young)).isEqualTo(RuleReading.manual());
        assertThat(read(withChild(born), young)).isEqualTo(matched(true,
                rangeValues(YOUNGEST_CHILD, born, "YEARS", 6L, 0, 6)));
    }

    @Test
    void 수치_범위는_입력한_수를_그대로_비교한다() {
        Range residence = new Range(Range.Kind.NUMBER, CURRENT_REGION_RESIDENCE_MONTHS, 24, 1800);

        assertThat(read(profile(Map.of(CURRENT_REGION_RESIDENCE_MONTHS, 24)), residence)).isEqualTo(matched(true,
                rangeValues(CURRENT_REGION_RESIDENCE_MONTHS, 24L, "MONTHS", 24L, 24, 1800)));
        assertThat(read(profile(Map.of(CURRENT_REGION_RESIDENCE_MONTHS, 23)), residence).status())
                .isEqualTo(Status.NOT_SATISFIED);
    }

    @Test
    void 계약_종료일은_기준일부터의_일수로_비교한다() {
        Range soon = new Range(Range.Kind.DAYS_FROM_REFERENCE, CURRENT_LEASE_END_DATE, -30, 90);
        LocalDate end = REFERENCE.plusDays(90);

        assertThat(read(profile(Map.of(CURRENT_LEASE_END_DATE, end.toString())), soon)).isEqualTo(matched(true,
                rangeValues(CURRENT_LEASE_END_DATE, end, "DAYS", 90L, -30, 90)));
        assertThat(read(profile(Map.of(CURRENT_LEASE_END_DATE, REFERENCE.minusDays(31).toString())), soon).status())
                .isEqualTo(Status.NOT_SATISFIED);
    }

    @Test
    void 혼인_예정은_0개월로_보고_비교한다() {
        DateEvent planned = new DateEvent("PLANNED", LocalDate.of(2027, 5, 1));

        assertThat(read(married(planned), new Range(Range.Kind.MONTHS_SINCE, MARRIAGE_EVENT, 0, 84)))
                .isEqualTo(matched(true, Map.of("field", MARRIAGE_EVENT, "providedValue", planned,
                        "operator", "BETWEEN_INCLUSIVE", "unit", "MONTHS", "comparedValue", 0L,
                        "minimum", 0L, "maximum", 84L, "referenceDate", REFERENCE)));
        assertThat(read(married(planned), new Range(Range.Kind.MONTHS_SINCE, MARRIAGE_EVENT, 1, 84)).status())
                .isEqualTo(Status.NOT_SATISFIED);
    }

    @Test
    void 혼인기간은_기준일에서_개월을_뺀_날짜_범위로_비교하고_미래_신고일은_직접_확인이다() {
        Range newlywed = new Range(Range.Kind.MONTHS_SINCE, MARRIAGE_EVENT, 0, 84);
        LocalDate earliest = LocalDate.of(2019, 11, 6);

        assertThat(read(married(new DateEvent("REGISTERED", earliest)), newlywed)).isEqualTo(matched(true,
                Map.of("field", MARRIAGE_EVENT, "providedValue", earliest, "operator", "BETWEEN_INCLUSIVE",
                        "earliest", earliest, "latest", REFERENCE)));
        assertThat(read(married(new DateEvent("REGISTERED", earliest.minusDays(1))), newlywed).status())
                .isEqualTo(Status.NOT_SATISFIED);
        assertThat(read(married(new DateEvent("REGISTERED", REFERENCE.plusDays(1))), newlywed))
                .isEqualTo(RuleReading.manual());
    }

    @Test
    void 거주지역은_기준_지역에_속하는지_보고_정밀도가_부족하면_입력을_요구한다() {
        RegionIn gyeongnam = new RegionIn(RESIDENCE_REGION, List.of("48240"));

        assertThat(read(profile(Map.of(RESIDENCE_REGION, "48240")), gyeongnam)).isEqualTo(matched(true, Map.of(
                "field", RESIDENCE_REGION, "providedValue", "48240", "requiredRegions", List.of("48240"))));
        assertThat(read(profile(Map.of(RESIDENCE_REGION, "48250")), gyeongnam).status())
                .isEqualTo(Status.NOT_SATISFIED);
        assertThat(read(profile(Map.of(RESIDENCE_REGION, "11")), gyeongnam)).isEqualTo(new RuleReading(
                Status.INPUT_NEEDED, Set.of(RESIDENCE_REGION), Map.of("reason", "REGION_PRECISION",
                "providedValue", "11", "requiredRegions", List.of("48240"))));
    }

    @Test
    void 금액_상한은_같은_금액까지_충족한다() {
        MoneyCeiling assets = new MoneyCeiling(APPLICANT_ASSETS, 60_000_000);

        assertThat(read(profile(Map.of(APPLICANT_ASSETS, 60_000_000)), assets)).isEqualTo(matched(true,
                amountValues(APPLICANT_ASSETS, 60_000_000L, BigDecimal.valueOf(60_000_000L), Map.of())));
        assertThat(read(profile(Map.of(APPLICANT_ASSETS, 60_000_001)), assets).status())
                .isEqualTo(Status.NOT_SATISFIED);
    }

    @Test
    void 소득_상한은_등본_가족_수의_기준_금액에_비율과_가구원수_가산을_적용해_반올림한다() {
        IncomeCeiling household = new IncomeCeiling(HOUSEHOLD_MONTHLY_INCOME,
                new IncomeLimit(STANDARD_ID, 100, Map.of(3L, 10), REGISTERED_FAMILY_COUNT, null));
        BigDecimal ceiling = BigDecimal.valueOf(5_500_001L);
        Map<String, Object> basis = Map.of("standardKind", "STANDARD_MEDIAN_INCOME", "standardYear", 2026,
                "familyCount", 3L, "percent", 110);

        assertThat(read(profile(Map.of(REGISTERED_FAMILY_COUNT, 3, HOUSEHOLD_MONTHLY_INCOME, 5_500_001)), household))
                .isEqualTo(matched(true, amountValues(HOUSEHOLD_MONTHLY_INCOME, 5_500_001L, ceiling, basis)));
        assertThat(read(profile(Map.of(REGISTERED_FAMILY_COUNT, 3, HOUSEHOLD_MONTHLY_INCOME, 5_500_002)), household)
                .status()).isEqualTo(Status.NOT_SATISFIED);
    }

    @Test
    void 소득_상한은_고정_가족_수를_쓸_수_있다() {
        IncomeCeiling applicant = new IncomeCeiling(APPLICANT_MONTHLY_INCOME,
                new IncomeLimit(STANDARD_ID, 50, Map.of(), null, 2L));

        assertThat(read(profile(Map.of(APPLICANT_MONTHLY_INCOME, 2_000_000)), applicant)).isEqualTo(matched(true,
                amountValues(APPLICANT_MONTHLY_INCOME, 2_000_000L, BigDecimal.valueOf(2_000_000L), Map.of(
                        "standardKind", "STANDARD_MEDIAN_INCOME", "standardYear", 2026, "familyCount", 2L,
                        "percent", 50))));
    }

    @Test
    void 소득_상한의_가족_수를_모르면_입력을_요구하고_기준_금액이_없으면_직접_확인이다() {
        IncomeCeiling household = new IncomeCeiling(HOUSEHOLD_MONTHLY_INCOME,
                new IncomeLimit(STANDARD_ID, 100, Map.of(), REGISTERED_FAMILY_COUNT, null));

        assertThat(read(profile(Map.of(HOUSEHOLD_MONTHLY_INCOME, 1)), household))
                .isEqualTo(new RuleReading(Status.INPUT_NEEDED, Set.of(REGISTERED_FAMILY_COUNT), Map.of()));
        assertThat(read(profile(Map.of(REGISTERED_FAMILY_COUNT, 4, HOUSEHOLD_MONTHLY_INCOME, 1)), household))
                .isEqualTo(RuleReading.manual());
    }

    @Test
    void 공개_내용에_없는_소득_기준표는_오류다() {
        IncomeCeiling unknown = new IncomeCeiling(APPLICANT_MONTHLY_INCOME,
                new IncomeLimit(99L, 100, Map.of(), null, 1L));

        assertThatThrownBy(() -> read(profile(Map.of(APPLICANT_MONTHLY_INCOME, 1)), unknown))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 조건_조합은_하위_조건을_모두_읽어_합친다() {
        EligibilityProfile user = profile(Map.of(IS_JOB_SEEKER, true));
        RuleReading jobSeeker = matched(true, Map.of(
                "field", IS_JOB_SEEKER, "providedValue", true, "expected", "true", "operator", "EQ"));
        RuleReading student = new RuleReading(Status.INPUT_NEEDED, Set.of(IS_UNIVERSITY_STUDENT), Map.of());
        List<ProfileRule> children = List.of(new Equals(IS_UNIVERSITY_STUDENT, "true"), new Equals(IS_JOB_SEEKER, "true"));

        assertThat(read(user, new Combination(Combination.Kind.ANY, children))).isEqualTo(new RuleReading(
                Status.SATISFIED, Set.of(), Map.of("children", List.of(student, jobSeeker))));
        assertThat(read(user, new Combination(Combination.Kind.ALL, children))).isEqualTo(new RuleReading(
                Status.INPUT_NEEDED, Set.of(IS_UNIVERSITY_STUDENT), Map.of("children", List.of(student, jobSeeker))));
    }

    private static RuleReading read(EligibilityProfile profile, ProfileRule rule) {
        return new ProfileRuleEvaluator(REFERENCE, profile, Map.of(STANDARD_ID, STANDARD), REGIONS).evaluate(rule);
    }

    private static EligibilityProfile profile(Map<ProfileField, Object> provided) {
        Map<ProfileField, InputValue> facts = new EnumMap<>(ProfileField.class);
        provided.forEach((field, value) -> facts.put(field, InputValue.provided(field, value)));
        return new EligibilityProfile(FamilyDetailsState.NOT_STARTED, facts);
    }

    private static EligibilityProfile withChild(DateEvent youngest) {
        return profile(Map.of(FAMILY_TYPE, "SINGLE_PARENT", HAS_CHILDREN_OR_PREGNANCY, true, YOUNGEST_CHILD, youngest));
    }

    private static EligibilityProfile married(DateEvent marriage) {
        return profile(Map.of(FAMILY_TYPE, "COUPLE_OR_ENGAGED", MARRIAGE_EVENT, marriage));
    }

    private static RuleReading matched(boolean matches, Map<String, Object> values) {
        return RuleReading.matched(matches, values);
    }

    private static Map<String, Object> rangeValues(
            ProfileField field, Object provided, String unit, long compared, long minimum, long maximum) {
        return Map.of("field", field, "providedValue", provided, "operator", "BETWEEN_INCLUSIVE", "unit", unit,
                "comparedValue", compared, "minimum", minimum, "maximum", maximum, "referenceDate", REFERENCE);
    }

    private static Map<String, Object> amountValues(
            ProfileField field, long provided, BigDecimal ceiling, Map<String, Object> basis) {
        return Map.of("field", field, "providedValue", provided, "fieldLabel", field.label(), "operator", "LTE",
                "comparisonLimit", ceiling, "unit", field.unit(), "basis", basis);
    }
}
