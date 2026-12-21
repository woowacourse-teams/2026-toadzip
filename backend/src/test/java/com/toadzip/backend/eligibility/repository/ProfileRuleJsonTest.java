package com.toadzip.backend.eligibility.repository;

import static org.assertj.core.api.Assertions.assertThat;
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
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** 판정 조건의 저장·요청·응답 JSON은 연산 이름과 여덟 칸을 모두 싣는 평면 모양이다. DB에 저장된 신청자격과 화면이 이 모양을 쓴다. */
class ProfileRuleJsonTest {
    private static final String EQUALS = """
            {"operator":"EQUALS","field":"FAMILY_TYPE","expected":"UNMARRIED","minimum":null,"maximum":null,\
            "regions":[],"incomeLimit":null,"children":[]}""";
    private static final String REGION = """
            {"operator":"REGION_IN","field":"RESIDENCE_REGION","expected":null,"minimum":null,"maximum":null,\
            "regions":["1100000000","4100000000"],"incomeLimit":null,"children":[]}""";

    private final JsonMapper json = JsonMapper.builder().addModule(new ProfileRuleJsonModule()).build();

    static Stream<Arguments> rules() {
        ProfileRule equal = new Equals(ProfileField.FAMILY_TYPE, "UNMARRIED");
        ProfileRule region = new RegionIn(ProfileField.RESIDENCE_REGION, List.of("1100000000", "4100000000"));
        return Stream.of(
                Arguments.of(equal, EQUALS),
                Arguments.of(new Range(Range.Kind.AGE, ProfileField.BIRTH_DATE, 19, 39), """
                        {"operator":"AGE_RANGE","field":"BIRTH_DATE","expected":null,"minimum":19,"maximum":39,\
                        "regions":[],"incomeLimit":null,"children":[]}"""),
                Arguments.of(new Range(Range.Kind.NUMBER, ProfileField.CURRENT_REGION_RESIDENCE_MONTHS, 12, 1800), """
                        {"operator":"NUMBER_RANGE","field":"CURRENT_REGION_RESIDENCE_MONTHS","expected":null,\
                        "minimum":12,"maximum":1800,"regions":[],"incomeLimit":null,"children":[]}"""),
                Arguments.of(new Range(Range.Kind.DAYS_FROM_REFERENCE, ProfileField.CURRENT_LEASE_END_DATE, -30, 90), """
                        {"operator":"DAYS_FROM_REFERENCE","field":"CURRENT_LEASE_END_DATE","expected":null,\
                        "minimum":-30,"maximum":90,"regions":[],"incomeLimit":null,"children":[]}"""),
                Arguments.of(new Range(Range.Kind.MONTHS_SINCE, ProfileField.MARRIAGE_EVENT, 0, 84), """
                        {"operator":"MONTHS_SINCE","field":"MARRIAGE_EVENT","expected":null,"minimum":0,"maximum":84,\
                        "regions":[],"incomeLimit":null,"children":[]}"""),
                Arguments.of(region, REGION),
                Arguments.of(new MoneyCeiling(ProfileField.FAMILY_TOTAL_ASSETS, 337_000_000L), """
                        {"operator":"MONEY_CEILING","field":"FAMILY_TOTAL_ASSETS","expected":null,"minimum":null,\
                        "maximum":337000000,"regions":[],"incomeLimit":null,"children":[]}"""),
                Arguments.of(new IncomeCeiling(ProfileField.HOUSEHOLD_MONTHLY_INCOME,
                        new IncomeLimit(7, 100, Map.of(1L, 20), ProfileField.REGISTERED_FAMILY_COUNT, null)), """
                        {"operator":"INCOME_CEILING","field":"HOUSEHOLD_MONTHLY_INCOME","expected":null,"minimum":null,\
                        "maximum":null,"regions":[],"incomeLimit":{"standardTableId":7,"percent":100,\
                        "sizeExtraPercent":{"1":20},"familyCountField":"REGISTERED_FAMILY_COUNT",\
                        "fixedFamilyCount":null},"children":[]}"""),
                Arguments.of(new IncomeCeiling(ProfileField.APPLICANT_MONTHLY_INCOME,
                        new IncomeLimit(7, 70, Map.of(), null, 1L)), """
                        {"operator":"INCOME_CEILING","field":"APPLICANT_MONTHLY_INCOME","expected":null,"minimum":null,\
                        "maximum":null,"regions":[],"incomeLimit":{"standardTableId":7,"percent":70,\
                        "sizeExtraPercent":{},"familyCountField":null,"fixedFamilyCount":1},"children":[]}"""),
                Arguments.of(new Combination(Combination.Kind.ALL, List.of(equal, region)),
                        "{\"operator\":\"ALL\",\"field\":null,\"expected\":null,\"minimum\":null,\"maximum\":null,"
                                + "\"regions\":[],\"incomeLimit\":null,\"children\":[" + EQUALS + "," + REGION + "]}"),
                Arguments.of(new Combination(Combination.Kind.ANY,
                        List.of(new Combination(Combination.Kind.ALL, List.of(equal)), region)),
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

    @Test
    void 화면이_비워_보내는_목록_칸은_없어도_읽는다() {
        assertThat(json.readValue("{\"operator\":\"EQUALS\",\"field\":\"FAMILY_TYPE\",\"expected\":\"UNMARRIED\"}",
                ProfileRule.class)).isEqualTo(new Equals(ProfileField.FAMILY_TYPE, "UNMARRIED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        // 연산이 쓰지 않는 칸에 실린 값은 조용히 버리지 않는다.
        "{\"operator\":\"EQUALS\",\"field\":\"FAMILY_TYPE\",\"expected\":\"UNMARRIED\",\"minimum\":1}",
        "{\"operator\":\"MONEY_CEILING\",\"field\":\"APPLICANT_ASSETS\",\"minimum\":0,\"maximum\":100}",
        "{\"operator\":\"AGE_RANGE\",\"field\":\"BIRTH_DATE\",\"minimum\":19,\"maximum\":39,\"regions\":[\"1100000000\"]}",
        "{\"operator\":\"ALL\",\"field\":\"BIRTH_DATE\",\"children\":[" + "{\"operator\":\"EQUALS\","
                + "\"field\":\"FAMILY_TYPE\",\"expected\":\"UNMARRIED\"}]}",
        "{\"operator\":\"REGION_IN\",\"field\":\"RESIDENCE_REGION\",\"regions\":[\"1100000000\"],\"children\":["
                + "{\"operator\":\"EQUALS\",\"field\":\"FAMILY_TYPE\",\"expected\":\"UNMARRIED\"}]}",
        // 연산에 필요한 칸이 비었다.
        "{\"field\":\"FAMILY_TYPE\",\"expected\":\"UNMARRIED\"}",
        "{\"operator\":\"EQUALS\",\"field\":\"FAMILY_TYPE\"}",
        "{\"operator\":\"EQUALS\",\"expected\":\"UNMARRIED\"}",
        "{\"operator\":\"AGE_RANGE\",\"field\":\"BIRTH_DATE\",\"minimum\":19}",
        "{\"operator\":\"MONEY_CEILING\",\"field\":\"APPLICANT_ASSETS\"}",
        "{\"operator\":\"INCOME_CEILING\",\"field\":\"HOUSEHOLD_MONTHLY_INCOME\"}",
        "{\"operator\":\"NUMBER_RANGE\",\"field\":\"CHILDREN_COUNT_INCLUDING_FETUS\",\"maximum\":3}",
        "{\"operator\":\"DAYS_FROM_REFERENCE\",\"minimum\":0,\"maximum\":30}",
        "{\"operator\":\"REGION_IN\",\"regions\":[\"1100000000\"]}",
        "{\"operator\":\"MONEY_CEILING\",\"maximum\":100}",
        // 모르는 연산과 모르는 칸.
        "{\"operator\":\"BETWEEN\",\"field\":\"BIRTH_DATE\",\"minimum\":19,\"maximum\":39}",
        "{\"operator\":\"EQUALS\",\"field\":\"FAMILY_TYPE\",\"expected\":\"UNMARRIED\",\"note\":\"x\"}"
    })
    void 연산과_맞지_않는_모양의_판정_조건은_읽지_않는다(String malformed) {
        JsonMapper strict = json.rebuild().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

        assertThatThrownBy(() -> strict.readValue(malformed, ProfileRule.class)).isInstanceOf(DatabindException.class);
    }
}
