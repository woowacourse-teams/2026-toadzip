package com.toadzip.backend.eligibility.domain;

import static com.toadzip.backend.eligibility.domain.ProfileRuleValidator.require;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Period;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Only predicates over the closed current input contract; no selection or special-status rules.
 * 조건 조합이거나 입력 항목 하나를 비교하는 조건이다. 종류마다 그 비교에 쓰는 값만 갖고, 회원 입력을 읽는 법과 저장할 수 있는 모양을
 * 스스로 안다. 판정 문맥(기준일, 회원 입력, 소득 기준표, 지역)은 {@link ProfileRuleEvaluator}가, 크기·깊이 제한은
 * {@link ProfileRuleValidator}가 맡는다.
 */
public sealed interface ProfileRule permits ProfileRule.Combination, ProfileRule.FieldRule {

    /** 하위 조건. 입력 항목 하나를 비교하는 조건에는 없다. */
    List<ProfileRule> children();

    /** 회원 입력으로 이 조건을 읽는다. */
    RuleReading read(ProfileRuleEvaluator evaluator);

    /** 저장할 수 있는 모양과 범위인지 검증한다. 하위 조건은 검증기가 차례로 검증한다. */
    void validate(Set<Long> knownStandardIds);

    /**
     * 자동 판정에 한계가 있어 직접 확인 안내(REQUIRED_CHECK)를 함께 연결해야 하는 조건인지. 소득 기준표 비교와, 가족 형태나 예외
     * 흐름에 따라 묻는 항목(부모 소득, 혼인일, 막내 등)의 비교다. AI 추출 초안 변환도 같은 기준을 쓴다.
     */
    boolean needsFallback();

    /** 조건 조합. ALL은 모두, ANY는 하나 이상 충족해야 한다. */
    record Combination(Kind kind, List<ProfileRule> children) implements ProfileRule {
        public Combination {
            Objects.requireNonNull(kind);
            children = EligibilityContent.immutable(children);
        }

        @Override
        public RuleReading read(ProfileRuleEvaluator evaluator) {
            return RuleReading.combine(children.stream().map(evaluator::evaluate).toList(), kind == Kind.ALL);
        }

        @Override
        public void validate(Set<Long> knownStandardIds) {
            require(!children.isEmpty() && children.size() <= 32, "조건 조합은 비어 있을 수 없습니다.");
        }

        @Override
        public boolean needsFallback() {
            return children.stream().anyMatch(ProfileRule::needsFallback);
        }

        public enum Kind {
            ALL,
            ANY
        }
    }

    /** 입력 항목 하나를 비교하는 조건. 입력 상태(모름·해당 없음·묻지 않음)는 판정기가 가르고, 입력한 값의 비교는 종류가 한다. */
    sealed interface FieldRule extends ProfileRule permits Equals, Range, RegionIn, MoneyCeiling, IncomeCeiling {
        ProfileField field();

        /** 입력한 값(또는 묻지 않았어도 아는 값)을 이 조건으로 비교한다. */
        RuleReading compare(FieldValue value, ProfileRuleEvaluator evaluator);

        /** 이 항목이 딸린 여부 질문이 '없음'이라 이 항목이 없을 때 값 없이 정해지는 결과. 정해지지 않으면 입력 상태대로 읽는다. */
        default Optional<RuleReading> readAbsent() {
            return Optional.empty();
        }

        @Override
        default List<ProfileRule> children() {
            return List.of();
        }

        @Override
        default RuleReading read(ProfileRuleEvaluator evaluator) {
            return evaluator.compare(this);
        }

        @Override
        default boolean needsFallback() {
            return field().flow() != ProfileField.Flow.ALWAYS && field().flow() != ProfileField.Flow.OPTIONAL_FAMILY;
        }
    }

    /** 입력값이 기준값과 같아야 한다. */
    record Equals(ProfileField field, String expected) implements FieldRule {
        public Equals {
            Objects.requireNonNull(field);
            Objects.requireNonNull(expected);
        }

        @Override
        public RuleReading compare(FieldValue value, ProfileRuleEvaluator evaluator) {
            return RuleReading.matched(
                    value.text().equals(expected),
                    Map.of("field", field, "providedValue", value.raw(), "expected", expected, "operator", "EQ"));
        }

        @Override
        public void validate(Set<Long> knownStandardIds) {
            if (field.type() == ProfileField.Type.BOOLEAN) {
                require(Set.of("true", "false").contains(expected), "불리언 기준이 올바르지 않습니다.");
                return;
            }
            if (field.type() == ProfileField.Type.FAMILY_TYPE) {
                require(Set.of("UNMARRIED", "SINGLE_PARENT", "COUPLE_OR_ENGAGED").contains(expected),
                        "가족 형태 기준이 올바르지 않습니다.");
                return;
            }
            require(field.type() == ProfileField.Type.COUNT && expected.matches("[0-9]{1,3}"),
                    "일치 비교에 지원하지 않는 입력입니다.");
        }
    }

    /** 입력값에서 구한 수가 하한과 상한 사이(양 끝 포함)여야 한다. 무엇을 세는지는 종류가 정한다. */
    record Range(Kind kind, ProfileField field, long minimum, long maximum) implements FieldRule {
        public Range {
            Objects.requireNonNull(kind);
            Objects.requireNonNull(field);
        }

        @Override
        public RuleReading compare(FieldValue value, ProfileRuleEvaluator evaluator) {
            return kind.compare(this, value, evaluator);
        }

        @Override
        public void validate(Set<Long> knownStandardIds) {
            kind.validate(this);
        }

        /** 구한 수를 범위와 비교한다. 근거에는 입력한 값(입력하지 않았으면 구한 수)과 단위, 기준일을 싣는다. */
        private RuleReading within(long compared, ProfileRuleEvaluator evaluator) {
            return RuleReading.matched(
                    compared >= minimum && compared <= maximum,
                    Map.of(
                            "field", field,
                            "providedValue", supplied(compared, evaluator),
                            "operator", "BETWEEN_INCLUSIVE",
                            "unit", kind.unit(field),
                            "comparedValue", compared,
                            "minimum", minimum,
                            "maximum", maximum,
                            "referenceDate", evaluator.referenceDate()));
        }

        private Object supplied(long compared, ProfileRuleEvaluator evaluator) {
            InputValue input = evaluator.profile().value(field);
            if (!input.hasValue()) {
                return compared;
            }
            return input.value().raw();
        }

        /** 기간 범위는 0 이상이고 상한을 넘지 않는다. */
        private void bounds(long limit) {
            require(minimum >= 0 && maximum >= minimum && maximum <= limit, "기간 범위가 올바르지 않습니다.");
        }

        public enum Kind {
            /** 기준일의 만 나이. */
            AGE {
                @Override
                RuleReading compare(Range rule, FieldValue value, ProfileRuleEvaluator evaluator) {
                    // 출산 예정이면 기준일에 막 태어난 아이(0세)로 본다. 일반 사용자가 '자녀 있음'으로 지원해 볼 수준이다.
                    if (value.upcoming()) {
                        return rule.within(0L, evaluator);
                    }
                    LocalDate referenceDate = evaluator.referenceDate();
                    if (value.actualDate().isEmpty() || value.futureEventOn(referenceDate)) {
                        return RuleReading.manual();
                    }
                    return rule.within(Period.between(value.actualDate().get(), referenceDate).getYears(), evaluator);
                }

                @Override
                void validate(Range rule) {
                    require(Set.of(ProfileField.BIRTH_DATE, ProfileField.YOUNGEST_CHILD).contains(rule.field()),
                            "나이 비교 항목이 아닙니다.");
                    rule.bounds(150);
                }

                @Override
                String unit(ProfileField field) {
                    return "YEARS";
                }
            },
            /** 입력한 수 그대로(인원, 거주 개월 수). */
            NUMBER {
                @Override
                RuleReading compare(Range rule, FieldValue value, ProfileRuleEvaluator evaluator) {
                    return rule.within(value.number(), evaluator);
                }

                @Override
                void validate(Range rule) {
                    require(Set.of(ProfileField.Type.COUNT, ProfileField.Type.MONTHS).contains(rule.field().type()),
                            "인원 또는 거주기간만 수치 범위로 비교합니다.");
                    rule.bounds(1800);
                }
            },
            /** 기준일부터 입력한 날짜까지의 일수. 지난 날짜는 음수다. */
            DAYS_FROM_REFERENCE {
                @Override
                RuleReading compare(Range rule, FieldValue value, ProfileRuleEvaluator evaluator) {
                    return rule.within(ChronoUnit.DAYS.between(evaluator.referenceDate(), value.date()), evaluator);
                }

                @Override
                void validate(Range rule) {
                    require(rule.field() == ProfileField.CURRENT_LEASE_END_DATE, "계약 종료일 비교 항목이 아닙니다.");
                    require(rule.minimum() >= -36525 && rule.maximum() <= 36525 && rule.minimum() <= rule.maximum(),
                            "기준일 전후 일수 범위가 올바르지 않습니다.");
                }

                @Override
                String unit(ProfileField field) {
                    return "DAYS";
                }
            },
            /** 입력한 날짜부터 기준일까지 지난 개월 수. */
            MONTHS_SINCE {
                @Override
                RuleReading compare(Range rule, FieldValue value, ProfileRuleEvaluator evaluator) {
                    LocalDate referenceDate = evaluator.referenceDate();
                    // 혼인 예정이면 기준일에 막 혼인한 것(0개월)으로 본다. 예비 신혼부부가 신혼부부로 지원해 볼 수준이다.
                    if (value.upcoming()) {
                        return RuleReading.matched(rule.minimum() <= 0 && rule.maximum() >= 0, Map.of(
                                "field", rule.field(), "providedValue", value.raw(), "operator", "BETWEEN_INCLUSIVE",
                                "unit", "MONTHS", "comparedValue", 0L, "minimum", rule.minimum(),
                                "maximum", rule.maximum(), "referenceDate", referenceDate));
                    }
                    if (value.actualDate().isEmpty()) {
                        return RuleReading.manual();
                    }
                    LocalDate marriage = value.actualDate().get();
                    if (marriage.isAfter(referenceDate)) {
                        return RuleReading.manual();
                    }
                    LocalDate earliest = referenceDate.minusMonths(rule.maximum());
                    LocalDate latest = referenceDate.minusMonths(rule.minimum());
                    return RuleReading.matched(
                            !marriage.isBefore(earliest) && !marriage.isAfter(latest),
                            Map.of("field", rule.field(), "providedValue", marriage, "operator", "BETWEEN_INCLUSIVE",
                                    "earliest", earliest, "latest", latest));
                }

                @Override
                void validate(Range rule) {
                    require(rule.field() == ProfileField.MARRIAGE_EVENT, "혼인신고일만 혼인기간으로 비교합니다.");
                    rule.bounds(1800);
                }
            };

            abstract RuleReading compare(Range rule, FieldValue value, ProfileRuleEvaluator evaluator);

            abstract void validate(Range rule);

            /** 근거에 싣는 구한 수의 단위. 입력한 수를 그대로 쓰면 항목의 단위다. */
            String unit(ProfileField field) {
                return field.unit();
            }
        }
    }

    /** 거주지역이 기준 지역 중 하나에 속해야 한다. */
    record RegionIn(ProfileField field, List<String> regions) implements FieldRule {
        public RegionIn {
            Objects.requireNonNull(field);
            regions = EligibilityContent.immutable(regions);
        }

        /** 입력한 지역이 기준 지역보다 넓으면(시도만 입력) 더 좁은 지역 입력을 요청한다. */
        @Override
        public RuleReading compare(FieldValue value, ProfileRuleEvaluator evaluator) {
            String region = value.code();
            RegionMembership.Match match = evaluator.regions().match(Set.copyOf(regions), region);
            if (match == RegionMembership.Match.INSUFFICIENT_PRECISION) {
                return new RuleReading(RuleReading.Status.INPUT_NEEDED, Set.of(field),
                        Map.of("reason", "REGION_PRECISION", "providedValue", region, "requiredRegions", regions));
            }
            return RuleReading.matched(match == RegionMembership.Match.MATCH,
                    Map.of("field", field, "providedValue", region, "requiredRegions", regions));
        }

        @Override
        public void validate(Set<Long> knownStandardIds) {
            require(field == ProfileField.RESIDENCE_REGION && !regions.isEmpty(), "거주지역 목록이 필요합니다.");
        }
    }

    /** 금액이 고정 상한 이하여야 한다. */
    record MoneyCeiling(ProfileField field, long maximum) implements FieldRule {
        public MoneyCeiling {
            Objects.requireNonNull(field);
        }

        @Override
        public RuleReading compare(FieldValue value, ProfileRuleEvaluator evaluator) {
            return atMost(field, value.number(), BigDecimal.valueOf(maximum), Map.of());
        }

        /** 자동차가 없으면 차량 가격을 몰라도 차량 가격 상한을 충족한다. */
        @Override
        public Optional<RuleReading> readAbsent() {
            return Optional.of(RuleReading.matched(true, Map.of("field", field, "vehicleOwned", false)));
        }

        @Override
        public void validate(Set<Long> knownStandardIds) {
            require(field.type() == ProfileField.Type.MONEY && maximum >= 0, "금액 상한이 필요합니다.");
        }
    }

    /** 소득이 소득 기준표에서 구한 상한 이하여야 한다. */
    record IncomeCeiling(ProfileField field, IncomeLimit limit) implements FieldRule {
        public IncomeCeiling {
            Objects.requireNonNull(field);
            Objects.requireNonNull(limit);
        }

        @Override
        public RuleReading compare(FieldValue value, ProfileRuleEvaluator evaluator) {
            Long familyCount = limit.fixedFamilyCount();
            if (limit.familyCountField() != null) {
                Optional<Long> count = evaluator.profile().number(limit.familyCountField());
                if (count.isEmpty()) {
                    return RuleReading.missing(Set.of(limit.familyCountField()));
                }
                familyCount = count.get();
            }
            IncomeStandard standard = evaluator.standard(limit.standardTableId());
            Optional<BigDecimal> ceiling = limit.maximum(standard, familyCount);
            if (ceiling.isEmpty()) {
                return RuleReading.manual();
            }
            return atMost(field, value.number(), ceiling.get(), Map.of(
                    "standardKind", standard.kind(),
                    "standardYear", standard.baseYear(),
                    "familyCount", familyCount,
                    "percent", limit.percentFor(familyCount)));
        }

        @Override
        public void validate(Set<Long> knownStandardIds) {
            require(Set.of(ProfileField.APPLICANT_MONTHLY_INCOME, ProfileField.HOUSEHOLD_MONTHLY_INCOME,
                            ProfileField.PARENTS_MONTHLY_INCOME).contains(field),
                    "소득 입력만 소득표와 비교할 수 있습니다.");
            limit.validate(knownStandardIds);
        }

        /** 소득 기준표 비교는 가구원수·기준표 해석에 한계가 있어 언제나 직접 확인 안내를 함께 건다. */
        @Override
        public boolean needsFallback() {
            return true;
        }
    }

    record IncomeLimit(
            long standardTableId,
            int percent,
            Map<Long, Integer> sizeExtraPercent,
            ProfileField familyCountField,
            Long fixedFamilyCount) {
        public IncomeLimit {
            if (sizeExtraPercent == null) {
                sizeExtraPercent = Map.of();
            }
            sizeExtraPercent = Map.copyOf(sizeExtraPercent);
        }

        /** 이 가구원수의 상한: 기준 금액 × (비율 + 가구원수 가산)을 원 단위로 반올림한 값. 기준표에 금액이 없으면 비어 있다. */
        Optional<BigDecimal> maximum(IncomeStandard standard, long familyCount) {
            return standard.amount(familyCount).map(amount -> amount
                    .multiply(BigDecimal.valueOf(percentFor(familyCount)))
                    .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP));
        }

        private int percentFor(long familyCount) {
            return percent + sizeExtraPercent.getOrDefault(familyCount, 0);
        }

        /** 가구원수는 등본상 가족 수 입력이나 고정 인원 중 하나로 정한다. */
        void validate(Set<Long> knownStandardIds) {
            require(knownStandardIds.contains(standardTableId), "소득 기준표를 찾을 수 없습니다.");
            require(percent > 0 && percent <= 1000, "소득 비율이 올바르지 않습니다.");
            require((fixedFamilyCount == null) != (familyCountField == null), "가구원수 기준을 하나만 선택해야 합니다.");
            if (familyCountField != null) {
                require(familyCountField == ProfileField.REGISTERED_FAMILY_COUNT,
                        "현재 수집하지 않는 가구원수를 사용할 수 없습니다.");
            }
            if (fixedFamilyCount != null) {
                require(fixedFamilyCount > 0 && fixedFamilyCount <= 100, "고정 가구원수가 올바르지 않습니다.");
            }
            require(sizeExtraPercent.entrySet().stream().allMatch(entry -> entry.getKey() > 0
                            && entry.getKey() <= 100 && entry.getValue() >= 0 && entry.getValue() <= 1000),
                    "가구원수 가산이 올바르지 않습니다.");
        }
    }

    /** 금액이 상한 이하인지 비교한다. 근거에는 항목 이름·단위와 상한을 구한 근거(basis)를 싣는다. */
    private static RuleReading atMost(ProfileField field, long value, BigDecimal ceiling, Map<String, Object> basis) {
        return RuleReading.matched(
                BigDecimal.valueOf(value).compareTo(ceiling) <= 0,
                Map.of(
                        "field", field,
                        "providedValue", value,
                        "fieldLabel", field.label(),
                        "operator", "LTE",
                        "comparisonLimit", ceiling,
                        "unit", field.unit(),
                        "basis", basis));
    }
}
