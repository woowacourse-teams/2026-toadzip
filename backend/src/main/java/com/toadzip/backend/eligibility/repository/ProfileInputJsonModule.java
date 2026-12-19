package com.toadzip.backend.eligibility.repository;

import com.toadzip.backend.eligibility.domain.EligibilityProfile;
import com.toadzip.backend.eligibility.domain.FamilyDetailsState;
import com.toadzip.backend.eligibility.domain.FieldValue;
import com.toadzip.backend.eligibility.domain.InputValue;
import com.toadzip.backend.eligibility.domain.ProfileField;
import com.toadzip.backend.eligibility.domain.ValueState;
import com.toadzip.backend.eligibility.exception.InvalidEligibilityException;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.module.SimpleModule;

/**
 * 회원 입력(EligibilityProfile)의 JSON 모양. 저장된 프로필, 저장 요청, 화면 응답이 모두 항목마다 `{state, value}`를 싣고 value는
 * 원시값(여부·수·날짜 글자·코드, 날짜 사건은 `{kind, date}`)이다. 읽을 때는 항목의 꼴로 값을 읽는다. 스프링이 만드는 JSON 변환기에
 * 등록되므로 저장과 응답이 같은 모양이다.
 */
@Component
public class ProfileInputJsonModule extends SimpleModule {
    public ProfileInputJsonModule() {
        super(ProfileInputJsonModule.class.getSimpleName());
        addSerializer(FieldValue.Flag.class, new RawSerializer<>());
        addSerializer(FieldValue.Number.class, new RawSerializer<>());
        addSerializer(FieldValue.Day.class, new RawSerializer<>());
        addSerializer(FieldValue.Code.class, new RawSerializer<>());
        addDeserializer(EligibilityProfile.class, new ProfileDeserializer());
    }

    /** JSON에 적힌 그대로의 프로필. 값은 항목의 꼴로 읽기 전의 원시값이다. */
    record WrittenProfile(FamilyDetailsState familyDetailsState, Map<ProfileField, WrittenInput> facts) {}

    record WrittenInput(ValueState state, Object value) {}

    /** 날짜 사건 밖의 값은 원시값 하나로 쓴다. 날짜 사건은 기록 그대로 `{kind, date}`다. */
    private static final class RawSerializer<T extends FieldValue> extends ValueSerializer<T> {
        @Override
        public void serialize(T value, JsonGenerator generator, SerializationContext context) {
            context.writeValue(generator, value.raw());
        }
    }

    private static final class ProfileDeserializer extends ValueDeserializer<EligibilityProfile> {
        /**
         * 입력 규칙에 맞지 않는 값은 JSON 읽기 오류로 감싼다. 저장 요청은 codec이 같은 입력 오류 문구로 바꾸고, DB에 저장된 프로필이
         * 깨졌으면 회원 입력 오류(400)가 아니라 서버 오류로 드러난다.
         */
        @Override
        public EligibilityProfile deserialize(JsonParser parser, DeserializationContext context) {
            WrittenProfile written = context.readValue(parser, WrittenProfile.class);
            try {
                return profile(written);
            } catch (InvalidEligibilityException exception) {
                throw context.instantiationException(EligibilityProfile.class, exception);
            }
        }

        private static EligibilityProfile profile(WrittenProfile written) {
            if (written.facts() == null) {
                return new EligibilityProfile(written.familyDetailsState(), null);
            }
            Map<ProfileField, InputValue> facts = new EnumMap<>(ProfileField.class);
            written.facts().forEach((field, input) -> facts.put(field, read(field, input)));
            return new EligibilityProfile(written.familyDetailsState(), facts);
        }

        /** 빠진 입력은 프로필이 '입력 항목과 상태가 필요합니다'로 거절하도록 그대로 넘긴다. */
        private static InputValue read(ProfileField field, WrittenInput input) {
            if (field == null || input == null) {
                return null;
            }
            return InputValue.read(field, input.state(), input.value());
        }
    }
}
