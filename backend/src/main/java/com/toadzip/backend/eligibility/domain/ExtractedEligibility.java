package com.toadzip.backend.eligibility.domain;

import com.toadzip.backend.announcement.supply.domain.SupplyTargetGroup;
import com.toadzip.backend.eligibility.domain.ProfileRule.Combination;
import com.toadzip.backend.eligibility.domain.ProfileRule.Equals;
import com.toadzip.backend.eligibility.domain.ProfileRule.IncomeCeiling;
import com.toadzip.backend.eligibility.domain.ProfileRule.IncomeLimit;
import com.toadzip.backend.eligibility.domain.ProfileRule.MoneyCeiling;
import com.toadzip.backend.eligibility.domain.ProfileRule.Range;
import com.toadzip.backend.eligibility.domain.ProfileRule.RegionIn;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * AI 워커가 공고 PDF 신청자격 장에서 뽑은 요건(추출 결과의 data.eligibility). 숫자는 워커가 근거 인용과 대조해 남긴 값만 있다.
 * evidencePath는 같은 추출 결과의 근거 목록(evidence)에서 이 항목의 근거를 찾는 경로다.
 */
public record ExtractedEligibility(
        Group common, List<Route> routes, List<Exclusion> exclusions, Map<String, Quote> quotes,
        List<UnknownKind> unknownKinds) {
    public ExtractedEligibility {
        routes = EligibilityContent.immutable(routes);
        exclusions = EligibilityContent.immutable(exclusions);
        unknownKinds = EligibilityContent.immutable(unknownKinds);
        // 근거 ID 순서와 '묶음의 첫 근거'가 실행마다 같도록 원래 순서를 지킨다.
        quotes = Collections.unmodifiableMap(new LinkedHashMap<>(quotes));
    }

    /** 공고 전체(common) 또는 경로 하나에 걸린 요건과, 그중 하나만 갖추면 되는 직접 확인 자격. */
    public record Group(String evidencePath, List<Requirement> requirements, List<Qualification> qualifications) {
        public Group {
            requirements = EligibilityContent.immutable(requirements);
            qualifications = EligibilityContent.immutable(qualifications);
        }
    }

    /**
     * 신청 자격 경로. supplyTargets는 워커가 맞춘 공급표 대상 이름 원문이다. supplyTargetKeys는 워커가 이은 공급표 대상 키를 같은 추출의
     * 공급표(data.supplySheet.targets)에서 찾은 (표기, 신청 조건)이다. 키가 있으면 공급대상은 이 키로만 잇는다. groups는 워커가 경로
     * 이름(없으면 소속 대상)에서 읽은 공급대상 분류로, 키도 이름도 공급대상에 맞지 않을 때 쓴다.
     */
    public record Route(String name, List<String> supplyTargets, List<EligibilityContent.SupplyTarget> supplyTargetKeys,
            List<SupplyTargetGroup> groups, Group group) {
        public Route {
            supplyTargets = EligibilityContent.immutable(supplyTargets);
            supplyTargetKeys = EligibilityContent.immutable(supplyTargetKeys);
            groups = EligibilityContent.immutable(groups);
        }

        /** 분류가 없는 경로(분류를 읽기 전 워커의 추출). */
        public Route(String name, List<String> supplyTargets, List<EligibilityContent.SupplyTarget> supplyTargetKeys,
                Group group) {
            this(name, supplyTargets, supplyTargetKeys, List.of(), group);
        }

        /** 공급표 대상 키가 없는 경로(이전 워커의 추출, 워커가 대상 이름을 맞추지 못한 경로). */
        public Route(String name, List<String> supplyTargets, Group group) {
            this(name, supplyTargets, List.of(), group);
        }
    }

    /**
     * 요건 종류(ai-worker/contract의 닫힌 목록). UNRESOLVED는 워커가 판정에 쓸 요건을 잃은 자리에 둔다.
     * UNKNOWN은 계약에 없는 값을 받았을 때 서버가 두는 종류로, OTHER처럼 판정을 막지 않는 목록으로 간다.
     */
    public enum RequirementKind {
        AGE,
        NO_HOUSE,
        INCOME,
        ASSETS,
        CAR_VALUE,
        NO_CAR,
        RESIDENCE,
        MARRIAGE_PERIOD,
        FAMILY_TYPE,
        UNIVERSITY_STUDENT,
        JOB_SEEKER,
        ANY_OF,
        OTHER,
        UNRESOLVED,
        UNKNOWN;

        /** 계약에 없는 값은 UNKNOWN이다. */
        public static RequirementKind of(String written) {
            return Arrays.stream(values()).filter(kind -> kind.name().equals(written)).findFirst().orElse(UNKNOWN);
        }
    }

    /** 가산 종류(ai-worker/contract의 닫힌 목록). UNKNOWN은 계약에 없는 값을 받았을 때 서버가 두는 종류로, OTHER처럼 다룬다. */
    public enum AdjustmentKind {
        CHILDBIRTH,
        DUAL_INCOME,
        DISABILITY,
        OTHER,
        UNKNOWN;

        /** 계약에 없는 값은 UNKNOWN이다. */
        public static AdjustmentKind of(String written) {
            return Arrays.stream(values()).filter(kind -> kind.name().equals(written)).findFirst().orElse(UNKNOWN);
        }
    }

    /**
     * 요건 하나. 종류마다 쓰는 칸만 갖고, 판정 조건으로 바꾸는 법을 스스로 안다. 바꿀 수 없으면(원문 대조 전 값이 비었거나, 입력으로
     * 판정할 수 없는 범위면) 비어 있고, 그 요건은 판정을 막지 않는 목록으로 간다.
     */
    public sealed interface Requirement permits Requirement.Age, Requirement.Ownership, Requirement.Amount,
            Requirement.Income, Requirement.Residence, Requirement.MarriagePeriod, Requirement.FamilyTypes,
            Requirement.Status, Requirement.AnyOf, Requirement.Unconverted {
        long MAXIMUM_AGE = 150;
        long MAXIMUM_MONTHS = 1800;

        Common common();

        /** 판정 조건으로 바꾼다. 바꿀 수 없으면 비어 있다. */
        Optional<ProfileRule> rule(Catalogs catalogs);

        default RequirementKind kind() {
            return common().kind();
        }

        default List<Adjustment> adjustments() {
            return common().adjustments();
        }

        default String asWritten() {
            return common().asWritten();
        }

        default String evidencePath() {
            return common().evidencePath();
        }

        /** AI 계약의 평평한 요건 한 줄(모든 종류의 칸이 nullable로 모인 꼴)을 종류에 맞는 요건으로 나눈다. 종류가 쓰지 않는 칸은 버린다. */
        static Requirement of(RequirementKind kind, String scope, Integer minimum, Integer maximum, Integer minimumMonths,
                String incomeStandard, Integer incomeBaseYear, Integer percent,
                Map<Long, Integer> householdSizeExtraPercent, List<Adjustment> adjustments, Long maximumKrw,
                List<String> regions, List<String> familyTypes, List<Requirement> options, String asWritten,
                String evidencePath) {
            Common common = new Common(kind, adjustments, asWritten, evidencePath);
            return switch (kind) {
                case AGE -> new Age(common, scope, minimum, maximum);
                case NO_HOUSE, NO_CAR -> new Ownership(common, scope);
                case ASSETS, CAR_VALUE -> new Amount(common, scope, maximumKrw);
                case INCOME -> new Income(common, scope, incomeStandard, incomeBaseYear, percent,
                        householdSizeExtraPercent);
                case RESIDENCE -> new Residence(common, regions, minimumMonths);
                case MARRIAGE_PERIOD -> new MarriagePeriod(common, maximum);
                case FAMILY_TYPE -> new FamilyTypes(common, familyTypes);
                case UNIVERSITY_STUDENT, JOB_SEEKER -> new Status(common);
                case ANY_OF -> new AnyOf(common, options);
                case OTHER, UNRESOLVED, UNKNOWN -> new Unconverted(common);
            };
        }

        /** 종류와 상관없이 모든 요건에 있는 칸: 종류, 가산, 원문, 근거 경로. */
        record Common(RequirementKind kind, List<Adjustment> adjustments, String asWritten, String evidencePath) {
            public Common {
                Objects.requireNonNull(kind);
                adjustments = EligibilityContent.immutable(adjustments);
            }
        }

        /** 요건을 판정 조건으로 바꿀 때 쓰는 공고 밖 자료: 소득 기준표 ID("기준:연도" → ID)와 지역 이름의 지역 코드(못 찾으면 빈 목록). */
        record Catalogs(Map<String, Long> incomeTables, Function<String, List<String>> regionCodes) {}

        /** 신청자(APPLICANT) 또는 막내(YOUNGEST_CHILD)의 만 나이 범위. 한쪽만 있으면 다른 쪽은 0세·150세다. */
        record Age(Common common, String scope, Integer minimum, Integer maximum) implements Requirement {
            @Override
            public Optional<ProfileRule> rule(Catalogs catalogs) {
                Optional<ProfileField> field = field();
                if ((minimum == null && maximum == null) || field.isEmpty()) {
                    return Optional.empty();
                }
                long from = Optional.ofNullable(minimum).map(Integer::longValue).orElse(0L);
                long to = Optional.ofNullable(maximum).map(Integer::longValue).orElse(MAXIMUM_AGE);
                if (from > to) {
                    return Optional.empty();
                }
                return Optional.of(new Range(Range.Kind.AGE, field.get(), from, to));
            }

            private Optional<ProfileField> field() {
                if ("YOUNGEST_CHILD".equals(scope)) {
                    return Optional.of(ProfileField.YOUNGEST_CHILD);
                }
                if ("APPLICANT".equals(scope)) {
                    return Optional.of(ProfileField.BIRTH_DATE);
                }
                return Optional.empty();
            }
        }

        /** 세대(HOUSEHOLD) 또는 본인(APPLICANT)의 무주택(NO_HOUSE)·자동차 없음(NO_CAR). */
        record Ownership(Common common, String scope) implements Requirement {
            @Override
            public Optional<ProfileRule> rule(Catalogs catalogs) {
                if (kind() == RequirementKind.NO_HOUSE) {
                    return scoped(scope, ProfileField.FAMILY_OWNS_HOUSE, ProfileField.APPLICANT_OWNS_HOUSE)
                            .map(field -> new Equals(field, "false"));
                }
                return scoped(scope, ProfileField.FAMILY_OWNS_CAR, ProfileField.APPLICANT_OWNS_CAR)
                        .map(field -> new Equals(field, "false"));
            }
        }

        /** 세대 또는 본인의 총자산(ASSETS)·자동차가액(CAR_VALUE) 상한(원). */
        record Amount(Common common, String scope, Long maximumKrw) implements Requirement {
            @Override
            public Optional<ProfileRule> rule(Catalogs catalogs) {
                if (maximumKrw == null) {
                    return Optional.empty();
                }
                Optional<ProfileField> field = scoped(scope, ProfileField.FAMILY_CAR_VALUE, ProfileField.APPLICANT_CAR_VALUE);
                if (kind() == RequirementKind.ASSETS) {
                    field = scoped(scope, ProfileField.FAMILY_TOTAL_ASSETS, ProfileField.APPLICANT_ASSETS);
                }
                return field.map(compared -> new MoneyCeiling(compared, maximumKrw));
            }
        }

        /**
         * 소득 기준표(기준·연도)의 비율 상한과 가구원수별 가산. 세대 소득만 판정한다. 본인 소득 기준이 몇 인 가구 금액인지 추출 결과에
         * 없어, 입력한 가족 수로 판정하지 않고 목록으로 보인다.
         */
        record Income(Common common, String scope, String standard, Integer baseYear, Integer percent,
                Map<Long, Integer> householdSizeExtraPercent) implements Requirement {
            public Income {
                householdSizeExtraPercent = Map.copyOf(householdSizeExtraPercent);
            }

            @Override
            public Optional<ProfileRule> rule(Catalogs catalogs) {
                Long table = catalogs.incomeTables().get(standard + ":" + baseYear);
                if (!"HOUSEHOLD".equals(scope) || table == null || percent == null || percent <= 0) {
                    return Optional.empty();
                }
                return Optional.of(new IncomeCeiling(ProfileField.HOUSEHOLD_MONTHLY_INCOME, new IncomeLimit(table,
                        percent, householdSizeExtraPercent, ProfileField.REGISTERED_FAMILY_COUNT, null)));
            }
        }

        /** 거주지역(지역 이름)과 최소 거주 개월 수. 지역 하나라도 코드로 바꾸지 못하면 판정하지 않는다. */
        record Residence(Common common, List<String> regions, Integer minimumMonths) implements Requirement {
            public Residence {
                regions = EligibilityContent.immutable(regions);
            }

            @Override
            public Optional<ProfileRule> rule(Catalogs catalogs) {
                Set<String> codes = new LinkedHashSet<>();
                for (String region : regions) {
                    List<String> resolved = catalogs.regionCodes().apply(region);
                    if (resolved.isEmpty()) {
                        return Optional.empty();
                    }
                    codes.addAll(resolved);
                }
                if (codes.isEmpty()) {
                    return Optional.empty();
                }
                ProfileRule region = new RegionIn(ProfileField.RESIDENCE_REGION, List.copyOf(codes));
                if (minimumMonths == null) {
                    return Optional.of(region);
                }
                return Optional.of(new Combination(Combination.Kind.ALL, List.of(region, new Range(Range.Kind.NUMBER,
                        ProfileField.CURRENT_REGION_RESIDENCE_MONTHS, minimumMonths, MAXIMUM_MONTHS))));
            }
        }

        /** 혼인 기간 상한(년). 혼인신고일부터 기준일까지의 개월 수로 판정한다. */
        record MarriagePeriod(Common common, Integer maximum) implements Requirement {
            @Override
            public Optional<ProfileRule> rule(Catalogs catalogs) {
                if (maximum == null) {
                    return Optional.empty();
                }
                return Optional.of(new Range(Range.Kind.MONTHS_SINCE, ProfileField.MARRIAGE_EVENT, 0L,
                        Math.min(maximum * 12L, MAXIMUM_MONTHS)));
            }
        }

        /**
         * 가족 형태 중 하나. 공고의 UNMARRIED는 '혼인 중이 아닐 것'이라 자녀를 혼자 키우는 사람도 맞는다. 회원 입력은 이 사람을 미혼이
         * 아니라 한부모로 받으므로 둘 다 받는 조건으로 바꾼다.
         */
        record FamilyTypes(Common common, List<String> familyTypes) implements Requirement {
            public FamilyTypes {
                familyTypes = EligibilityContent.immutable(familyTypes);
            }

            @Override
            public Optional<ProfileRule> rule(Catalogs catalogs) {
                if (familyTypes.isEmpty()) {
                    return Optional.empty();
                }
                Set<String> accepted = new LinkedHashSet<>(familyTypes);
                if (accepted.contains("UNMARRIED")) {
                    accepted.add("SINGLE_PARENT");
                }
                List<ProfileRule> rules = accepted.stream()
                        .<ProfileRule>map(type -> new Equals(ProfileField.FAMILY_TYPE, type))
                        .toList();
                if (rules.size() == 1) {
                    return Optional.of(rules.getFirst());
                }
                return Optional.of(new Combination(Combination.Kind.ANY, rules));
            }
        }

        /** 대학생(UNIVERSITY_STUDENT)·취업준비생(JOB_SEEKER)이어야 한다. */
        record Status(Common common) implements Requirement {
            @Override
            public Optional<ProfileRule> rule(Catalogs catalogs) {
                if (kind() == RequirementKind.UNIVERSITY_STUDENT) {
                    return Optional.of(new Equals(ProfileField.IS_UNIVERSITY_STUDENT, "true"));
                }
                return Optional.of(new Equals(ProfileField.IS_JOB_SEEKER, "true"));
            }
        }

        /**
         * 선택 요건 중 하나. 선택 하나라도 조건으로 바꾸지 못하거나 가산이 붙어 있으면, 그 선택으로 지원할 수 있는 사람을 놓치지 않게
         * 전체를 판정하지 않고 목록으로 보인다.
         */
        record AnyOf(Common common, List<Requirement> options) implements Requirement {
            public AnyOf {
                options = EligibilityContent.immutable(options);
            }

            @Override
            public Optional<ProfileRule> rule(Catalogs catalogs) {
                List<ProfileRule> rules = new ArrayList<>();
                for (Requirement option : options) {
                    Optional<ProfileRule> rule = Optional.empty();
                    if (option.adjustments().isEmpty()) {
                        rule = option.rule(catalogs);
                    }
                    if (rule.isEmpty()) {
                        return Optional.empty();
                    }
                    rules.add(rule.get());
                }
                if (rules.isEmpty()) {
                    return Optional.empty();
                }
                return Optional.of(new Combination(Combination.Kind.ANY, rules));
            }
        }

        /** 조건으로 바꾸지 않는 종류(기타, 워커가 잃은 요건, 계약에 없는 종류). 받을 사람을 떨어뜨리지 않게 판정에서 뺀다. */
        record Unconverted(Common common) implements Requirement {
            @Override
            public Optional<ProfileRule> rule(Catalogs catalogs) {
                return Optional.empty();
            }
        }

        private static Optional<ProfileField> scoped(String scope, ProfileField household, ProfileField applicant) {
            if ("HOUSEHOLD".equals(scope)) {
                return Optional.of(household);
            }
            if ("APPLICANT".equals(scope)) {
                return Optional.of(applicant);
            }
            return Optional.empty();
        }
    }

    /** 출산자녀·맞벌이·장애인 등 가산. asWritten은 가산 원문(예: "출산자녀 2인 이상 20% 가산, 출산자녀 1인 10% 가산")이며 없을 수 있다. */
    public record Adjustment(AdjustmentKind kind, String asWritten) {}

    public record Qualification(String exactName, String legalBasis, String conditionsAsWritten, String evidencePath) {}

    public record Exclusion(String title, String body, String evidencePath) {}

    public record Quote(int page, String quote) {}

    /** 계약에 없어 UNKNOWN으로 읽은 요건·가산 종류의 원래 표기와, 추출 결과에서 그 값이 있던 자리. */
    public record UnknownKind(String written, String path) {}
}
