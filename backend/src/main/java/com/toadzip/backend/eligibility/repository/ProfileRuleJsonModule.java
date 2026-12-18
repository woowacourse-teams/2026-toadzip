package com.toadzip.backend.eligibility.repository;

import com.toadzip.backend.eligibility.domain.EligibilityContent;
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
import org.springframework.stereotype.Component;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.module.SimpleModule;

/**
 * 판정 조건(ProfileRule)의 JSON 모양. 저장된 신청자격, 관리자 저장 요청, 화면 응답이 모두 연산 이름과 여덟 칸을 싣는 평면 모양을 쓴다.
 * 쓸 때는 그 조건이 쓰지 않는 칸을 비워 싣고, 읽을 때는 연산이 쓰지 않는 칸에 값이 있거나 필요한 칸이 비어 있으면 거절한다.
 * 스프링이 만드는 JSON 변환기에 등록되므로 저장과 응답이 같은 모양이다.
 */
@Component
public class ProfileRuleJsonModule extends SimpleModule {
    public ProfileRuleJsonModule() {
        super(ProfileRuleJsonModule.class.getSimpleName());
        addSerializer(ProfileRule.class, new Serializer());
        addDeserializer(ProfileRule.class, new Deserializer());
    }

    enum Operator {
        EQUALS,
        AGE_RANGE,
        NUMBER_RANGE,
        DAYS_FROM_REFERENCE,
        MONTHS_SINCE,
        REGION_IN,
        MONEY_CEILING,
        INCOME_CEILING,
        ALL,
        ANY
    }

    record Flat(
            Operator operator,
            ProfileField field,
            String expected,
            Long minimum,
            Long maximum,
            List<String> regions,
            IncomeLimit incomeLimit,
            List<ProfileRule> children) {
        Flat {
            regions = EligibilityContent.immutable(regions);
            children = EligibilityContent.immutable(children);
        }

        static Flat of(ProfileRule rule) {
            return switch (rule) {
                case Combination combination -> new Flat(
                        combination.kind() == Combination.Kind.ALL ? Operator.ALL : Operator.ANY,
                        null, null, null, null, null, null, combination.children());
                case Equals equals -> leaf(Operator.EQUALS, equals.field(), equals.expected(), null, null, null, null);
                case Range range -> leaf(operator(range.kind()), range.field(), null, range.minimum(), range.maximum(),
                        null, null);
                case RegionIn regionIn -> leaf(Operator.REGION_IN, regionIn.field(), null, null, null,
                        regionIn.regions(), null);
                case MoneyCeiling ceiling -> leaf(Operator.MONEY_CEILING, ceiling.field(), null, null,
                        ceiling.maximum(), null, null);
                case IncomeCeiling ceiling -> leaf(Operator.INCOME_CEILING, ceiling.field(), null, null, null, null,
                        ceiling.limit());
            };
        }

        /** 연산이 쓰는 칸이 모두 차 있는지. 목록 칸(regions, children)은 없으면 빈 목록이다. */
        boolean filled() {
            return operator != null && switch (operator) {
                case ALL, ANY -> true;
                case EQUALS -> field != null && expected != null;
                case AGE_RANGE, NUMBER_RANGE, DAYS_FROM_REFERENCE, MONTHS_SINCE ->
                        field != null && minimum != null && maximum != null;
                case REGION_IN -> field != null;
                case MONEY_CEILING -> field != null && maximum != null;
                case INCOME_CEILING -> field != null && incomeLimit != null;
            };
        }

        /** 칸이 모두 찬(filled) 모양만 조건으로 만든다. */
        ProfileRule rule() {
            return switch (operator) {
                case ALL -> new Combination(Combination.Kind.ALL, children);
                case ANY -> new Combination(Combination.Kind.ANY, children);
                case EQUALS -> new Equals(field, expected);
                case AGE_RANGE -> new Range(Range.Kind.AGE, field, minimum, maximum);
                case NUMBER_RANGE -> new Range(Range.Kind.NUMBER, field, minimum, maximum);
                case DAYS_FROM_REFERENCE -> new Range(Range.Kind.DAYS_FROM_REFERENCE, field, minimum, maximum);
                case MONTHS_SINCE -> new Range(Range.Kind.MONTHS_SINCE, field, minimum, maximum);
                case REGION_IN -> new RegionIn(field, regions);
                case MONEY_CEILING -> new MoneyCeiling(field, maximum);
                case INCOME_CEILING -> new IncomeCeiling(field, incomeLimit);
            };
        }

        private static Flat leaf(Operator operator, ProfileField field, String expected, Long minimum, Long maximum,
                List<String> regions, IncomeLimit incomeLimit) {
            return new Flat(operator, field, expected, minimum, maximum, regions, incomeLimit, null);
        }

        private static Operator operator(Range.Kind kind) {
            return switch (kind) {
                case AGE -> Operator.AGE_RANGE;
                case NUMBER -> Operator.NUMBER_RANGE;
                case DAYS_FROM_REFERENCE -> Operator.DAYS_FROM_REFERENCE;
                case MONTHS_SINCE -> Operator.MONTHS_SINCE;
            };
        }
    }

    private static final class Serializer extends ValueSerializer<ProfileRule> {
        @Override
        public void serialize(ProfileRule rule, JsonGenerator generator, SerializationContext context) {
            context.writeValue(generator, Flat.of(rule));
        }
    }

    private static final class Deserializer extends ValueDeserializer<ProfileRule> {
        @Override
        public ProfileRule deserialize(JsonParser parser, DeserializationContext context) {
            Flat flat = context.readValue(parser, Flat.class);
            if (!flat.filled()) {
                return context.reportInputMismatch(ProfileRule.class, "판정 조건에 필요한 값이 비어 있습니다.");
            }
            ProfileRule rule = flat.rule();
            // 만든 조건을 다시 펼친 모양이 받은 모양과 다르면, 이 연산이 쓰지 않는 칸에 값이 실려 온 것이다. 조용히 버리지 않는다.
            if (!Flat.of(rule).equals(flat)) {
                return context.reportInputMismatch(ProfileRule.class, "판정 조건의 연산이 쓰지 않는 값이 있습니다.");
            }
            return rule;
        }
    }
}
