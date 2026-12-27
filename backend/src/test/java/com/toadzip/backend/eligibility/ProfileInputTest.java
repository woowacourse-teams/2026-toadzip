package com.toadzip.backend.eligibility;

import static com.toadzip.backend.eligibility.domain.ProfileField.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.eligibility.domain.DateEvent;
import com.toadzip.backend.eligibility.domain.EligibilityProfile;
import com.toadzip.backend.eligibility.domain.EligibilityProfile.Access;
import com.toadzip.backend.eligibility.domain.FamilyDetailsState;
import com.toadzip.backend.eligibility.domain.FieldValue;
import com.toadzip.backend.eligibility.domain.InputValue;
import com.toadzip.backend.eligibility.domain.ProfileField;
import com.toadzip.backend.eligibility.domain.ValueState;
import com.toadzip.backend.eligibility.exception.InvalidEligibilityException;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** 회원 입력값을 항목 타입에 맞게 읽고(정규화), 입력 흐름에 맞는지 검증하는 규칙을 지금 동작 그대로 고정한다. */
class ProfileInputTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 6);

    @Test
    void 항목_타입마다_입력값을_정해진_타입으로_읽는다() {
        EligibilityProfile profile = new EligibilityProfile(FamilyDetailsState.PROVIDED, Map.of(
                BIRTH_DATE, InputValue.provided(BIRTH_DATE, "1989-01-10"),
                CURRENT_LEASE_END_DATE, InputValue.provided(CURRENT_LEASE_END_DATE, LocalDate.of(2027, 1, 1)),
                RESIDENCE_REGION, InputValue.provided(RESIDENCE_REGION, "4824000000"),
                REGISTERED_FAMILY_COUNT, InputValue.provided(REGISTERED_FAMILY_COUNT, 3),
                FAMILY_TOTAL_ASSETS, InputValue.provided(FAMILY_TOTAL_ASSETS, 10_000_000_000L),
                IS_JOB_SEEKER, InputValue.provided(IS_JOB_SEEKER, true),
                FAMILY_TYPE, InputValue.provided(FAMILY_TYPE, "COUPLE_OR_ENGAGED"),
                YOUNGEST_CHILD, InputValue.provided(YOUNGEST_CHILD, Map.of("kind", "BORN", "date", "2020-01-01")),
                MARRIAGE_EVENT, InputValue.provided(MARRIAGE_EVENT, new DateEvent("PLANNED", LocalDate.of(2027, 5, 1)))));

        assertThat(profile.value(BIRTH_DATE)).isEqualTo(InputValue.provided(new FieldValue.Day(LocalDate.of(1989, 1, 10))));
        assertThat(profile.value(CURRENT_LEASE_END_DATE)).isEqualTo(InputValue.provided(new FieldValue.Day(LocalDate.of(2027, 1, 1))));
        assertThat(profile.value(RESIDENCE_REGION)).isEqualTo(InputValue.provided(new FieldValue.Code("4824000000")));
        assertThat(profile.value(REGISTERED_FAMILY_COUNT)).isEqualTo(InputValue.provided(new FieldValue.Number(3)));
        assertThat(profile.value(FAMILY_TOTAL_ASSETS)).isEqualTo(InputValue.provided(new FieldValue.Number(10_000_000_000L)));
        assertThat(profile.value(IS_JOB_SEEKER)).isEqualTo(InputValue.provided(new FieldValue.Flag(true)));
        assertThat(profile.value(FAMILY_TYPE)).isEqualTo(InputValue.provided(new FieldValue.Code("COUPLE_OR_ENGAGED")));
        assertThat(profile.value(YOUNGEST_CHILD))
                .isEqualTo(InputValue.provided(new DateEvent("BORN", LocalDate.of(2020, 1, 1))));
        assertThat(profile.value(MARRIAGE_EVENT))
                .isEqualTo(InputValue.provided(new DateEvent("PLANNED", LocalDate.of(2027, 5, 1))));
        assertThat(profile.value(APPLICANT_ASSETS)).isEqualTo(InputValue.unknown());
    }

    @Test
    void 부부의_가족_수_1명은_배우자를_빼고_센_답이라_모르는_값으로_읽는다() {
        assertThat(profile(facts(FAMILY_TYPE, "COUPLE_OR_ENGAGED", REGISTERED_FAMILY_COUNT, 1)).value(REGISTERED_FAMILY_COUNT))
                .isEqualTo(InputValue.unknown());
        assertThat(profile(facts(FAMILY_TYPE, "COUPLE_OR_ENGAGED", REGISTERED_FAMILY_COUNT, 2)).number(REGISTERED_FAMILY_COUNT))
                .contains(2L);
        assertThat(profile(facts(FAMILY_TYPE, "UNMARRIED", REGISTERED_FAMILY_COUNT, 1)).number(REGISTERED_FAMILY_COUNT))
                .contains(1L);
    }

    static Stream<Arguments> malformedValues() {
        return Stream.of(
                Arguments.of(IS_JOB_SEEKER, "true", "입력 값의 타입이 올바르지 않습니다."),
                Arguments.of(BIRTH_DATE, 20260101, "입력 값의 타입이 올바르지 않습니다."),
                Arguments.of(BIRTH_DATE, "2026-13-01", "BIRTH_DATE: 값의 형식이나 범위가 올바르지 않습니다."),
                Arguments.of(RESIDENCE_REGION, "123", "지역 코드 형식이 올바르지 않습니다."),
                Arguments.of(RESIDENCE_REGION, 11, "입력 값의 타입이 올바르지 않습니다."),
                Arguments.of(APPLICANT_ASSETS, "1", "입력 값의 타입이 올바르지 않습니다."),
                Arguments.of(APPLICANT_ASSETS, 1.5, "APPLICANT_ASSETS: 값의 형식이나 범위가 올바르지 않습니다."),
                Arguments.of(APPLICANT_ASSETS, -1, "APPLICANT_ASSETS: 음수 또는 허용되지 않는 인원수입니다."),
                Arguments.of(REGISTERED_FAMILY_COUNT, 0, "REGISTERED_FAMILY_COUNT: 음수 또는 허용되지 않는 인원수입니다."),
                Arguments.of(REGISTERED_FAMILY_COUNT, 101, "인원수가 허용 범위를 벗어났습니다."),
                Arguments.of(CURRENT_REGION_RESIDENCE_MONTHS, 1801, "거주기간은 0~1800의 완료 개월 수로 입력해 주세요."),
                Arguments.of(FAMILY_TYPE, "MARRIED", "알 수 없는 가족 형태입니다."),
                Arguments.of(YOUNGEST_CHILD, new DateEvent("REGISTERED", TODAY), "날짜 종류가 항목과 다릅니다."),
                Arguments.of(MARRIAGE_EVENT, new DateEvent("BORN", TODAY), "날짜 종류가 항목과 다릅니다."),
                Arguments.of(MARRIAGE_EVENT, Map.of("kind", "PLANNED"), "날짜 사건의 형식이 올바르지 않습니다."),
                Arguments.of(MARRIAGE_EVENT, Map.of("kind", "PLANNED", "date", "2027-02-30"),
                        "MARRIAGE_EVENT: 값의 형식이나 범위가 올바르지 않습니다."));
    }

    @ParameterizedTest
    @MethodSource("malformedValues")
    void 항목_타입에_맞지_않는_입력값은_받지_않는다(ProfileField field, Object value, String message) {
        assertThatThrownBy(() -> new EligibilityProfile(FamilyDetailsState.PROVIDED,
                Map.of(field, InputValue.provided(field, value))))
                .isInstanceOf(InvalidEligibilityException.class)
                .hasMessage(message);
    }

    @Test
    void 상태와_값이_맞지_않거나_항목이_빠진_입력은_받지_않는다() {
        Map<ProfileField, InputValue> nullInput = new HashMap<>();
        nullInput.put(BIRTH_DATE, null);

        assertThatThrownBy(() -> InputValue.provided(BIRTH_DATE, null)).hasMessage("입력 값과 상태가 일치하지 않습니다.");
        assertThatThrownBy(() -> InputValue.read(BIRTH_DATE, ValueState.UNKNOWN, 1))
                .hasMessage("입력 값과 상태가 일치하지 않습니다.");
        assertThatThrownBy(() -> new EligibilityProfile(FamilyDetailsState.PROVIDED, nullInput))
                .hasMessage("입력 항목과 상태가 필요합니다.");
        assertThatThrownBy(() -> new EligibilityProfile(FamilyDetailsState.SKIPPED,
                Map.of(FAMILY_OWNS_HOUSE, InputValue.provided(FAMILY_OWNS_HOUSE, false))))
                .hasMessage("가족정보를 제공하려면 제공 상태를 선택해야 합니다.");
    }

    static Stream<Arguments> invalidProfiles() {
        return Stream.of(
                Arguments.of(facts(FAMILY_TYPE, "UNMARRIED", IS_DUAL_INCOME, false),
                        "IS_DUAL_INCOME: 현재 입력 흐름에서 수집하지 않는 항목입니다."),
                Arguments.of(facts(HAS_CHILDREN_OR_PREGNANCY, false),
                        "HAS_CHILDREN_OR_PREGNANCY: 현재 입력 흐름에서 수집하지 않는 항목입니다."),
                Arguments.of(facts(BIRTH_DATE, "2026-11-07"), "실제 생년월일은 미래일 수 없습니다."),
                Arguments.of(facts(BIRTH_DATE, "2007-11-07"), "이 입력 기능은 만 19세 이상을 대상으로 합니다."),
                Arguments.of(facts(FAMILY_TYPE, "COUPLE_OR_ENGAGED",
                                MARRIAGE_EVENT, new DateEvent("REGISTERED", TODAY.plusDays(1))),
                        "실제 신고일과 생년월일은 미래일 수 없습니다."),
                Arguments.of(with(facts(), APPLICANT_ASSETS, InputValue.notApplicable()),
                        "APPLICANT_ASSETS: 이 항목은 해당 없음으로 저장할 수 없습니다."),
                Arguments.of(with(facts(APPLICANT_OWNS_CAR, true), APPLICANT_CAR_VALUE, InputValue.notApplicable()),
                        "APPLICANT_CAR_VALUE: 이 항목은 해당 없음으로 저장할 수 없습니다."),
                Arguments.of(with(facts(FAMILY_TYPE, "SINGLE_PARENT", HAS_CHILDREN_OR_PREGNANCY, true),
                                YOUNGEST_CHILD, InputValue.notApplicable()),
                        "YOUNGEST_CHILD: 이 항목은 해당 없음으로 저장할 수 없습니다."),
                Arguments.of(facts(APPLICANT_OWNS_CAR, false, APPLICANT_CAR_VALUE, 1),
                        "자동차 없음과 차량 가격이 일치하지 않습니다."),
                Arguments.of(facts(FAMILY_OWNS_CAR, false, FAMILY_CAR_VALUE, 1),
                        "자동차 없음과 차량 가격이 일치하지 않습니다."),
                Arguments.of(facts(APPLICANT_OWNS_HOUSE, true, FAMILY_OWNS_HOUSE, false),
                        "본인 소유 항목은 본인 포함 가족 보유 정보와 일치해야 합니다."),
                Arguments.of(facts(APPLICANT_OWNS_CAR, true, FAMILY_OWNS_CAR, false),
                        "본인 소유 항목은 본인 포함 가족 보유 정보와 일치해야 합니다."),
                Arguments.of(facts(APPLICANT_CAR_VALUE, 20_000_000, FAMILY_CAR_VALUE, 19_999_999),
                        "본인 포함 가족 금액은 입력한 본인 금액보다 작을 수 없습니다."),
                Arguments.of(facts(FAMILY_TYPE, "SINGLE_PARENT", HAS_CHILDREN_OR_PREGNANCY, false,
                                CHILDREN_COUNT_INCLUDING_FETUS, 2),
                        "자녀 없음과 자녀 수가 일치하지 않습니다."),
                Arguments.of(facts(FAMILY_TYPE, "SINGLE_PARENT", HAS_CHILDREN_OR_PREGNANCY, false,
                                YOUNGEST_CHILD, new DateEvent("BORN", LocalDate.of(2020, 1, 1))),
                        "자녀 없음이면 막내 정보를 입력할 수 없습니다."),
                Arguments.of(facts(FAMILY_TYPE, "SINGLE_PARENT", HAS_CHILDREN_OR_PREGNANCY, true,
                                CHILDREN_COUNT_INCLUDING_FETUS, 0),
                        "자녀 또는 태아가 있으면 자녀 수는 1 이상이어야 합니다."));
    }

    @ParameterizedTest
    @MethodSource("invalidProfiles")
    void 입력_흐름과_맞지_않는_프로필은_받지_않는다(Map<ProfileField, InputValue> facts, String message) {
        EligibilityProfile profile = new EligibilityProfile(FamilyDetailsState.PROVIDED, facts);

        assertThatThrownBy(() -> profile.validate(TODAY))
                .isInstanceOf(InvalidEligibilityException.class)
                .hasMessage(message);
    }

    @Test
    void 자녀가_없으면_자녀_수_0명_입력은_받는다() {
        EligibilityProfile profile = new EligibilityProfile(FamilyDetailsState.PROVIDED,
                facts(FAMILY_TYPE, "SINGLE_PARENT", HAS_CHILDREN_OR_PREGNANCY, false, CHILDREN_COUNT_INCLUDING_FETUS, 0));

        assertThatCode(() -> profile.validate(TODAY)).doesNotThrowAnyException();
    }

    static Stream<Map<ProfileField, InputValue>> notApplicableAllowed() {
        return Stream.of(
                with(facts(), CURRENT_LEASE_END_DATE, InputValue.notApplicable()),
                with(facts(APPLICANT_OWNS_CAR, false), APPLICANT_CAR_VALUE, InputValue.notApplicable()),
                with(facts(FAMILY_OWNS_CAR, false), FAMILY_CAR_VALUE, InputValue.notApplicable()),
                with(with(facts(FAMILY_TYPE, "COUPLE_OR_ENGAGED", HAS_CHILDREN_OR_PREGNANCY, false),
                        YOUNGEST_CHILD, InputValue.notApplicable()),
                        CHILDREN_COUNT_INCLUDING_FETUS, InputValue.notApplicable()),
                with(facts(FAMILY_TYPE, "UNMARRIED"), IS_DUAL_INCOME, InputValue.notApplicable()),
                facts(BIRTH_DATE, "2007-11-06"));
    }

    @ParameterizedTest
    @MethodSource("notApplicableAllowed")
    void 해당_없음을_허용하는_항목과_수집하지_않는_항목의_해당_없음은_받는다(Map<ProfileField, InputValue> facts) {
        EligibilityProfile profile = new EligibilityProfile(FamilyDetailsState.PROVIDED, facts);

        assertThatCode(() -> profile.validate(TODAY)).doesNotThrowAnyException();
    }

    @Test
    void 가족_흐름_항목은_가족_형태에_따라_묻거나_기다리거나_묻지_않는다() {
        EligibilityProfile unknown = EligibilityProfile.empty();
        EligibilityProfile unmarried = profile(facts(FAMILY_TYPE, "UNMARRIED"));
        EligibilityProfile singleParent = profile(facts(FAMILY_TYPE, "SINGLE_PARENT"));
        EligibilityProfile couple = profile(facts(FAMILY_TYPE, "COUPLE_OR_ENGAGED"));

        assertThat(unknown.access(BIRTH_DATE)).isEqualTo(Access.active());
        assertThat(unknown.access(FAMILY_TOTAL_ASSETS)).isEqualTo(Access.active());
        assertThat(unknown.access(IS_HOUSEHOLD_SEPARATED)).isEqualTo(Access.waiting(Set.of(FAMILY_TYPE)));
        assertThat(unmarried.access(IS_HOUSEHOLD_SEPARATED)).isEqualTo(Access.active());
        assertThat(couple.access(IS_HOUSEHOLD_SEPARATED)).isEqualTo(Access.notCollected());
        assertThat(unmarried.access(YOUNGEST_CHILD)).isEqualTo(Access.notCollected());
        assertThat(singleParent.access(YOUNGEST_CHILD)).isEqualTo(Access.active());
        assertThat(singleParent.access(MARRIAGE_EVENT)).isEqualTo(Access.notCollected());
        assertThat(couple.access(MARRIAGE_EVENT)).isEqualTo(Access.active());
    }

    @Test
    void 부모_소득은_무소득_대학생이_세대를_분리한_미혼일_때만_묻는다() {
        Map<ProfileField, InputValue> exception = facts(FAMILY_TYPE, "UNMARRIED", IS_UNIVERSITY_STUDENT, true,
                IS_HOUSEHOLD_SEPARATED, true, APPLICANT_MONTHLY_INCOME, 0);

        assertThat(profile(exception).access(PARENTS_MONTHLY_INCOME)).isEqualTo(Access.active());
        assertThat(profile(with(exception, IS_UNIVERSITY_STUDENT, InputValue.provided(IS_UNIVERSITY_STUDENT, false)))
                .access(PARENTS_MONTHLY_INCOME)).isEqualTo(Access.notCollected());
        assertThat(profile(with(exception, IS_HOUSEHOLD_SEPARATED, InputValue.provided(IS_HOUSEHOLD_SEPARATED, false)))
                .access(PARENTS_MONTHLY_INCOME)).isEqualTo(Access.notCollected());
        assertThat(profile(with(exception, APPLICANT_MONTHLY_INCOME, InputValue.provided(APPLICANT_MONTHLY_INCOME, 1)))
                .access(PARENTS_MONTHLY_INCOME)).isEqualTo(Access.notCollected());
        assertThat(profile(facts(FAMILY_TYPE, "SINGLE_PARENT")).access(PARENTS_MONTHLY_INCOME))
                .isEqualTo(Access.notCollected());
        assertThat(profile(with(exception, IS_HOUSEHOLD_SEPARATED, InputValue.unknown()))
                .access(PARENTS_MONTHLY_INCOME)).isEqualTo(Access.waiting(Set.of(IS_HOUSEHOLD_SEPARATED)));
    }

    private static EligibilityProfile profile(Map<ProfileField, InputValue> facts) {
        return new EligibilityProfile(FamilyDetailsState.PROVIDED, facts);
    }

    /** 항목과 값을 번갈아 받아 값이 있는 입력으로 만든다. */
    private static Map<ProfileField, InputValue> facts(Object... fieldsAndValues) {
        Map<ProfileField, InputValue> facts = new LinkedHashMap<>();
        List<Object> pairs = List.of(fieldsAndValues);
        for (int index = 0; index < pairs.size(); index += 2) {
            ProfileField field = (ProfileField) pairs.get(index);
            facts.put(field, InputValue.provided(field, pairs.get(index + 1)));
        }
        return facts;
    }

    private static Map<ProfileField, InputValue> with(
            Map<ProfileField, InputValue> facts, ProfileField field, InputValue input) {
        Map<ProfileField, InputValue> changed = new EnumMap<>(ProfileField.class);
        changed.putAll(facts);
        changed.put(field, input);
        return changed;
    }
}
