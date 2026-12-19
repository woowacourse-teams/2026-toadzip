package com.toadzip.backend.eligibility.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.eligibility.domain.DateEvent;
import com.toadzip.backend.eligibility.domain.EligibilityProfile;
import com.toadzip.backend.eligibility.domain.FieldValue;
import com.toadzip.backend.eligibility.domain.InputValue;
import com.toadzip.backend.eligibility.domain.ProfileField;
import com.toadzip.backend.eligibility.exception.InvalidEligibilityException;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 회원 입력의 저장·요청·응답 JSON은 항목마다 상태와 원시값을 싣는다. DB에 저장된 프로필과 화면이 이 모양을 쓴다. 저장된 프로필을 읽는
 * codec의 설정(모르는 칸 거절, 실수·문자열 수 거절)을 그대로 거친다.
 */
class ProfileInputJsonTest {
    private static final String PROFILE = """
            {"familyDetailsState":"PROVIDED","facts":{\
            "BIRTH_DATE":{"state":"PROVIDED","value":"1990-01-01"},\
            "RESIDENCE_REGION":{"state":"PROVIDED","value":"1100000000"},\
            "REGISTERED_FAMILY_COUNT":{"state":"PROVIDED","value":3},\
            "IS_JOB_SEEKER":{"state":"PROVIDED","value":true},\
            "MARRIAGE_EVENT":{"state":"PROVIDED","value":{"kind":"PLANNED","date":"2027-05-01"}},\
            "CURRENT_LEASE_END_DATE":{"state":"NOT_APPLICABLE","value":null},\
            "APPLICANT_ASSETS":{"state":"UNKNOWN","value":null}}}""";

    private final JsonMapper json = JsonMapper.builder().addModule(new ProfileInputJsonModule()).build();
    private final EligibilityJsonCodec codec = new EligibilityJsonCodec(json, null);

    @Test
    void 항목의_꼴로_값을_읽고_원시값_모양으로_다시_쓴다() {
        EligibilityProfile profile = stored(PROFILE);

        assertThat(profile.value(ProfileField.BIRTH_DATE))
                .isEqualTo(InputValue.provided(new FieldValue.Day(LocalDate.of(1990, 1, 1))));
        assertThat(profile.value(ProfileField.REGISTERED_FAMILY_COUNT))
                .isEqualTo(InputValue.provided(new FieldValue.Number(3)));
        assertThat(profile.value(ProfileField.MARRIAGE_EVENT))
                .isEqualTo(InputValue.provided(new DateEvent("PLANNED", LocalDate.of(2027, 5, 1))));
        assertThat(profile.value(ProfileField.CURRENT_LEASE_END_DATE)).isEqualTo(InputValue.notApplicable());
        JsonNode written = json.readTree(codec.write(profile));
        JsonNode original = json.readTree(PROFILE);
        assertThat(written.get("familyDetailsState")).isEqualTo(original.get("familyDetailsState"));
        original.get("facts").properties().forEach(fact ->
                assertThat(written.get("facts").get(fact.getKey())).as(fact.getKey()).isEqualTo(fact.getValue()));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        // 상태와 값이 맞지 않는다.
        "{\"state\":\"UNKNOWN\",\"value\":3}",
        "{\"state\":\"PROVIDED\",\"value\":null}",
        // 항목의 꼴이 아니다.
        "{\"state\":\"PROVIDED\",\"value\":\"3\"}",
        "{\"state\":\"PROVIDED\",\"value\":0}",
        // 모르는 칸.
        "{\"state\":\"PROVIDED\",\"value\":3,\"note\":\"x\"}"
    })
    void 상태와_값이나_항목의_꼴이_맞지_않는_저장_프로필은_JSON_읽기_오류다(String input) {
        String malformed = """
                {"familyDetailsState":"PROVIDED","facts":{"REGISTERED_FAMILY_COUNT":%s}}""".formatted(input);

        // 회원 입력 오류(400)로 응답되지 않게 JSON 읽기 오류로 감싼다. 저장 요청은 codec이 일반 입력 오류 문구로 바꾼다.
        assertThatThrownBy(() -> stored(malformed)).isInstanceOf(DatabindException.class);
    }

    @Test
    void 프로필_전체_규칙에_맞지_않는_저장_프로필도_JSON_읽기_오류다() {
        String skippedWithFamily = """
                {"familyDetailsState":"SKIPPED","facts":{"FAMILY_TOTAL_ASSETS":{"state":"PROVIDED","value":1}}}""";

        assertThatThrownBy(() -> stored(skippedWithFamily))
                .isInstanceOf(DatabindException.class)
                .hasRootCauseMessage("가족정보를 제공하려면 제공 상태를 선택해야 합니다.");
    }

    @Test
    void 저장_요청의_입력_오류는_일반_입력_오류_문구다() {
        JsonNode request = json.readTree("""
                {"familyDetailsState":"PROVIDED","facts":{"REGISTERED_FAMILY_COUNT":{"state":"PROVIDED","value":0}}}""");

        assertThatThrownBy(() -> codec.request(request, EligibilityProfile.class))
                .isInstanceOf(InvalidEligibilityException.class)
                .hasMessage("정해진 입력 항목과 값의 형식을 확인해 주세요.");
    }

    private EligibilityProfile stored(String profile) {
        return codec.profile(profile, EligibilityProfile.CONTRACT_VERSION);
    }
}
