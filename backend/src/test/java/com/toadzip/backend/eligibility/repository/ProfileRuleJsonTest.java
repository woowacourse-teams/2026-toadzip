package com.toadzip.backend.eligibility.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.eligibility.domain.ProfileField;
import com.toadzip.backend.eligibility.domain.ProfileRule;
import com.toadzip.backend.eligibility.domain.ProfileRule.IncomeLimit;
import com.toadzip.backend.eligibility.domain.ProfileRule.Operator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.json.JsonMapper;

/** 판정 조건의 저장·요청·응답 JSON은 연산 이름과 여덟 칸을 모두 싣는 평면 모양이다. DB에 저장된 신청자격과 화면이 이 모양을 쓴다. */
class ProfileRuleJsonTest {
    private static final String EQUALS = """
            {"operator":"EQUALS","field":"FAMILY_TYPE","expected":"UNMARRIED","minimum":null,"maximum":null,\
            "regions":[],"incomeLimit":null,"children":[]}""";
    private static final String REGION = """
            {"operator":"REGION_IN","field":"RESIDENCE_REGION","expected":null,"minimum":null,"maximum":null,\
            "regions":["1100000000","4100000000"],"incomeLimit":null,"children":[]}""";

    private final JsonMapper json = JsonMapper.builder().build();

    static Stream<Arguments> rules() {
        ProfileRule equal = new ProfileRule(Operator.EQUALS, ProfileField.FAMILY_TYPE, "UNMARRIED", null, null,
                List.of(), null, List.of());
        ProfileRule region = new ProfileRule(Operator.REGION_IN, ProfileField.RESIDENCE_REGION, null, null, null,
                List.of("1100000000", "4100000000"), null, List.of());
        return Stream.of(
                Arguments.of(equal, EQUALS),
                Arguments.of(range(Operator.AGE_RANGE, ProfileField.BIRTH_DATE, 19, 39), """
                        {"operator":"AGE_RANGE","field":"BIRTH_DATE","expected":null,"minimum":19,"maximum":39,\
                        "regions":[],"incomeLimit":null,"children":[]}"""),
                Arguments.of(range(Operator.NUMBER_RANGE, ProfileField.CURRENT_REGION_RESIDENCE_MONTHS, 12, 1800), """
                        {"operator":"NUMBER_RANGE","field":"CURRENT_REGION_RESIDENCE_MONTHS","expected":null,\
                        "minimum":12,"maximum":1800,"regions":[],"incomeLimit":null,"children":[]}"""),
                Arguments.of(range(Operator.DAYS_FROM_REFERENCE, ProfileField.CURRENT_LEASE_END_DATE, -30, 90), """
                        {"operator":"DAYS_FROM_REFERENCE","field":"CURRENT_LEASE_END_DATE","expected":null,\
                        "minimum":-30,"maximum":90,"regions":[],"incomeLimit":null,"children":[]}"""),
                Arguments.of(range(Operator.MONTHS_SINCE, ProfileField.MARRIAGE_EVENT, 0, 84), """
                        {"operator":"MONTHS_SINCE","field":"MARRIAGE_EVENT","expected":null,"minimum":0,"maximum":84,\
                        "regions":[],"incomeLimit":null,"children":[]}"""),
                Arguments.of(region, REGION),
                Arguments.of(new ProfileRule(Operator.MONEY_CEILING, ProfileField.FAMILY_TOTAL_ASSETS, null, null,
                        337_000_000L, List.of(), null, List.of()), """
                        {"operator":"MONEY_CEILING","field":"FAMILY_TOTAL_ASSETS","expected":null,"minimum":null,\
                        "maximum":337000000,"regions":[],"incomeLimit":null,"children":[]}"""),
                Arguments.of(new ProfileRule(Operator.INCOME_CEILING, ProfileField.HOUSEHOLD_MONTHLY_INCOME, null, null,
                        null, List.of(), new IncomeLimit(7, 100, Map.of(1L, 20), ProfileField.REGISTERED_FAMILY_COUNT,
                                null), List.of()), """
                        {"operator":"INCOME_CEILING","field":"HOUSEHOLD_MONTHLY_INCOME","expected":null,"minimum":null,\
                        "maximum":null,"regions":[],"incomeLimit":{"standardTableId":7,"percent":100,\
                        "sizeExtraPercent":{"1":20},"familyCountField":"REGISTERED_FAMILY_COUNT",\
                        "fixedFamilyCount":null},"children":[]}"""),
                Arguments.of(new ProfileRule(Operator.INCOME_CEILING, ProfileField.APPLICANT_MONTHLY_INCOME, null, null,
                        null, List.of(), new IncomeLimit(7, 70, Map.of(), null, 1L), List.of()), """
                        {"operator":"INCOME_CEILING","field":"APPLICANT_MONTHLY_INCOME","expected":null,"minimum":null,\
                        "maximum":null,"regions":[],"incomeLimit":{"standardTableId":7,"percent":70,\
                        "sizeExtraPercent":{},"familyCountField":null,"fixedFamilyCount":1},"children":[]}"""),
                Arguments.of(group(Operator.ALL, List.of(equal, region)),
                        "{\"operator\":\"ALL\",\"field\":null,\"expected\":null,\"minimum\":null,\"maximum\":null,"
                                + "\"regions\":[],\"incomeLimit\":null,\"children\":[" + EQUALS + "," + REGION + "]}"),
                Arguments.of(group(Operator.ANY, List.of(group(Operator.ALL, List.of(equal)), region)),
                        "{\"operator\":\"ANY\",\"field\":null,\"expected\":null,\"minimum\":null,\"maximum\":null,"
                                + "\"regions\":[],\"incomeLimit\":null,\"children\":[{\"operator\":\"ALL\",\"field\":null,"
                                + "\"expected\":null,\"minimum\":null,\"maximum\":null,\"regions\":[],\"incomeLimit\":null,"
                                + "\"children\":[" + EQUALS + "]}," + REGION + "]}"));
    }

    @ParameterizedTest
    @MethodSource("rules")
    void 판정_조건은_연산_이름과_여덟_칸을_모두_실은_평면_JSON으로_쓰고_읽는다(ProfileRule rule, String stored) {
        assertThat(json.writeValueAsString(rule)).isEqualTo(stored);
        assertThat(json.readValue(stored, ProfileRule.class)).isEqualTo(rule);
    }

    private static ProfileRule range(Operator operator, ProfileField field, long minimum, long maximum) {
        return new ProfileRule(operator, field, null, minimum, maximum, List.of(), null, List.of());
    }

    private static ProfileRule group(Operator operator, List<ProfileRule> children) {
        return new ProfileRule(operator, null, null, null, null, List.of(), null, children);
    }
}
