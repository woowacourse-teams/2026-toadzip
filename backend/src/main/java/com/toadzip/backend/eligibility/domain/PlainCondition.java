package com.toadzip.backend.eligibility.domain;

import static com.toadzip.backend.eligibility.domain.ListedRequirementText.won;
import static com.toadzip.backend.eligibility.domain.RuleAdjustments.CHILDBIRTH_SINCE;

import com.toadzip.backend.eligibility.domain.EligibilityContent.ProfileCheck;
import com.toadzip.backend.eligibility.domain.EligibilityGuide.Limit;
import com.toadzip.backend.eligibility.domain.ProfileRule.Combination;
import com.toadzip.backend.eligibility.domain.ProfileRule.Equals;
import com.toadzip.backend.eligibility.domain.ProfileRule.FieldRule;
import com.toadzip.backend.eligibility.domain.ProfileRule.IncomeCeiling;
import com.toadzip.backend.eligibility.domain.ProfileRule.IncomeLimit;
import com.toadzip.backend.eligibility.domain.ProfileRule.MoneyCeiling;
import com.toadzip.backend.eligibility.domain.ProfileRule.Range;
import com.toadzip.backend.eligibility.domain.ProfileRule.RegionIn;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import java.util.stream.Stream;

/**
 * 판정 조건을 신청할 사람이 바로 읽는 짧은 말로 바꾼다. 소득은 비율 대신 가구원 수별 금액으로 쓴다(1인 가구 월 458만원 이하).
 * 공고 상세 화면(eligibilityGuide.ts)이 이 말의 모양으로 조건의 종류를 가린다. 말을 바꾸면 화면도 함께 본다.
 * 말로 바꾸지 못하는 조건은 공고문 문구를 그대로 쓴다.
 */
final class PlainCondition {
    /** 누구인지 읽는 순서: 나이, 가족, 학생·취업, 거주지, 주택. */
    private static final List<ProfileField> READING_ORDER = List.of(ProfileField.BIRTH_DATE, ProfileField.FAMILY_TYPE,
            ProfileField.MARRIAGE_EVENT, ProfileField.HAS_CHILDREN_OR_PREGNANCY, ProfileField.YOUNGEST_CHILD,
            ProfileField.IS_UNIVERSITY_STUDENT, ProfileField.IS_JOB_SEEKER, ProfileField.RESIDENCE_REGION,
            ProfileField.CURRENT_REGION_RESIDENCE_MONTHS, ProfileField.APPLICANT_OWNS_HOUSE,
            ProfileField.FAMILY_OWNS_HOUSE);
    private static final Set<ProfileField> LIMITED = EnumSet.of(ProfileField.APPLICANT_MONTHLY_INCOME,
            ProfileField.HOUSEHOLD_MONTHLY_INCOME, ProfileField.PARENTS_MONTHLY_INCOME, ProfileField.APPLICANT_ASSETS,
            ProfileField.FAMILY_TOTAL_ASSETS, ProfileField.APPLICANT_OWNS_CAR, ProfileField.FAMILY_OWNS_CAR,
            ProfileField.APPLICANT_CAR_VALUE, ProfileField.FAMILY_CAR_VALUE);
    /** 한 줄에 쓰는 가장 큰 가구원 수. 그보다 큰 가구의 금액은 설명에 둔다. */
    private static final long SHOWN_HOUSEHOLD_SIZE = 4;

    /** 영구임대 순위 표가 임대조건 칸에 적는 말: '생계·의료급여수급자 선정기준액 이하인 자 : 「가」군 · 그 외 : 「나」군'. */
    private static final Pattern RENT_GROUP_BY_INCOME = Pattern.compile(
            "선정\\s*기준액?\\s*이하인\\s*자\\s*:\\s*「?([가-하])」?\\s*군.*그\\s*외\\s*:\\s*「?([가-하])」?\\s*군");
    /** 항목 앞의 번호와 글머리: '➀-㉯ (사회초년생) …', '소득: ③ 신청자 부모와…'. 따로 떼어 보이면 가리키는 곳이 없다. */
    private static final Pattern BULLET = Pattern.compile("^(\\S+(?: \\S+)?: )?[\\s·ㆍ•□○※①-⑳➀-➓㉮-㉻-]+");
    /** 공고문의 '혼인 중이 아닐 것'을 저장하는 두 가족 형태({@link ExtractedEligibility}). */
    private static final List<ProfileRule> NOT_MARRIED = List.of(
            new Equals(ProfileField.FAMILY_TYPE, "UNMARRIED"), new Equals(ProfileField.FAMILY_TYPE, "SINGLE_PARENT"));
    private static final String HOMELESS_HOUSEHOLD = "세대원 모두 무주택";
    /** 주택 면적마다 나눠 적은 상한: '(전용면적 60㎡ 이하) 해당 무주택세대구성원의 월평균소득이…'. */
    private static final Pattern AREA_SCOPE = Pattern.compile("^\\((전용면적[^()]*)\\)");
    /** 줄이 뭉개진 표: '1인 (+20%p) 170% 160% 150% - 170%…', '41,700만원 이하 4,542만원 이하'. 어느 칸의 값인지 알 수 없다. */
    private static final Pattern FLATTENED_TABLE = Pattern.compile("(?:\\d+%[\\s-]+){2,}\\d+%|만원 이하 [\\d,]+만원 이하");
    /** 공고문이 붙인 꼬리표: '총 5년(【완화조건】 7년(2~3순위)) 이내'. */
    private static final Pattern LABEL_MARK = Pattern.compile("【([^】]*)】");
    /** 통합공공임대가 자리만 비워 둔 우대비율: '100% 이하 + @% (우대비율, 우대항목 중복 시 합산 적용)'. */
    private static final Pattern BLANK_EXTRA = Pattern.compile("\\s*\\+\\s*@\\s*%\\s*(?:\\([^)]*우대[^)]*\\))?");
    /** 항목 이름을 되풀이하는 머리: '소득: 소득기준 : …'. */
    private static final Pattern REPEATED_KIND = Pattern.compile("^(\\S+): \\1\\s*기준\\s*:\\s*");
    /** 공고문의 바로 아래 목록을 가리키는 말. 항목만 떼어 보이면 그 목록이 없다. */
    private static final Pattern MISSING_LIST = Pattern.compile(
            "(?:※\\s*)?(?:(?:아래|다음)(?:의|\\s*각\\s*호의)?\\s*(?:LIST)?|LIST)\\s*(?:중\\s*)?(?:어느\\s*)?하나에"
                    .replace("LIST", "(?:\\d\\)|[①-⑳❶-❿])(?:\\s*[,~～∼]\\s*(?:\\d\\)|[①-⑳❶-❿]))*"));
    private static final Pattern MISSING_STANDARDS = Pattern.compile("다음의\\s*기준\\s*\\d(?:\\s*,\\s*\\d)*를");
    private static final Pattern TABLE_NUMBER = Pattern.compile("([“\"]?)<표\\s*(\\d+)>\\s*");
    /** "본인 또는 배우자 중 1인이 입주 전까지 주택청약종합저축(청약저축 포함) 가입사실을 증명할 수 있을 것" */
    private static final Pattern SUBSCRIPTION = Pattern.compile(
            "^(?:본인(?<spouse>\\s*또는\\s*배우자\\s*(?:\\((?<engaged>예비신혼부부)[^)]*\\))?\\s*중\\s*1인이)?"
                    + "\\s*(?<before>입주\\s*전까지)\\s*)?"
                    + "주택청약종합저축\\s*(?<older>\\(청약\\s*저축\\s*포함\\))?\\s*가입\\s*사실을\\s*증명할\\s*수\\s*있을\\s*것");
    private static final Pattern WON = Pattern.compile("(\\d{1,3}(?:,\\d{3})+)\\s*(천)?원");

    private final Map<Long, IncomeStandard> standards;
    private final Map<String, String> regionNames;

    /** regionNames는 지역 코드 → 사람이 읽는 지역 이름이다. */
    PlainCondition(Map<Long, IncomeStandard> standards, Map<String, String> regionNames) {
        this.standards = Map.copyOf(standards);
        this.regionNames = Map.copyOf(regionNames);
    }

    /** 소득·자산·자동차 상한이 아닌 조건. */
    List<String> who(List<ProfileCheck> checks) {
        boolean engaged = checks.stream().anyMatch(check -> forEngaged(check.rule()));
        return checks.stream().filter(check -> limited(check.rule()).isEmpty())
                .filter(check -> checks.stream().noneMatch(other -> narrower(other.rule(), check.rule())))
                .sorted(Comparator.comparingInt(PlainCondition::readingOrder))
                .map(check -> phrase(check.rule()).orElse(check.label()) + (check.acceptsOutside() ? "(일부 예외 있음)" : ""))
                // 예비부부의 무주택은 지금 함께 사는 세대가 아니라 결혼해서 꾸릴 세대를 본다.
                .map(text -> engaged && text.equals(HOMELESS_HOUSEHOLD)
                        ? HOMELESS_HOUSEHOLD + "(예비부부는 결혼해서 꾸릴 세대)" : text)
                .distinct().toList();
    }

    private static boolean forEngaged(ProfileRule rule) {
        return rule instanceof Equals equals && equals.field() == ProfileField.FAMILY_TYPE
                && equals.expected().equals("COUPLE_OR_ENGAGED")
                || rule.children().stream().anyMatch(PlainCondition::forEngaged);
    }

    /** 소득·자산·자동차 상한. 소득, 자산, 자동차 순서다. */
    List<Limit> limits(List<ProfileCheck> checks) {
        return checks.stream().flatMap(check -> limited(check.rule()).stream()
                        .map(base -> Map.entry(base.field(), limit(base, check))))
                .sorted(Comparator.comparingInt(entry -> kind(entry.getKey()).ordinal()))
                .map(Map.Entry::getValue).distinct().toList();
    }

    /** 사람들을 부르는 이름. '장애인(2순위) · 장애인'처럼 앞말에 이미 있는 뒷말은 뺀다. */
    String name(String label) {
        List<String> parts = new ArrayList<>();
        for (String part : label.split(" · ")) {
            if (parts.stream().noneMatch(earlier -> earlier.contains(part))) {
                parts.add(part);
            }
        }
        return String.join(" · ", parts);
    }

    /** 판정하지 않는 확인 항목. 공고문 문구를 두되, 자주 나오는 읽기 어려운 투만 뜻이 같은 말로 풀어 쓴다. */
    String readable(String item) {
        Optional<String> relieved = HomeOwnerRelief.plain(item);
        if (relieved.isPresent()) {
            return relieved.get();
        }
        Matcher rentGroup = RENT_GROUP_BY_INCOME.matcher(item);
        if (rentGroup.find()) {
            return "소득이 생계·의료급여 수급자 기준 이하이면 " + rentGroup.group(1) + "군, 넘으면 " + rentGroup.group(2)
                    + "군 임대료가 적용돼요";
        }
        if (FLATTENED_TABLE.matcher(item).find()) {
            int kind = item.indexOf(": ");
            return (kind < 0 ? "자세한" : item.substring(0, kind)) + " 기준은 공고문의 표에서 확인해 주세요";
        }
        String text = REPEATED_KIND.matcher(BULLET.matcher(item).replaceFirst("$1")).replaceFirst("$1: ");
        text = LABEL_MARK.matcher(text).replaceAll("$1");
        text = SUBSCRIPTION.matcher(text).replaceFirst(PlainCondition::subscription);
        text = MISSING_LIST.matcher(text).replaceAll("공고문에 적힌 경우 중 하나에");
        text = MISSING_STANDARDS.matcher(text).replaceAll("공고문에 적힌 기준을");
        text = TABLE_NUMBER.matcher(text).replaceAll("공고문 표$2의 $1");
        text = BLANK_EXTRA.matcher(text).replaceFirst(" (우대 항목에 해당하면 기준이 더 높아요)");
        return WON.matcher(text).replaceAll(amount -> {
            long krw = Long.parseLong(amount.group(1).replace(",", "")) * (amount.group(2) == null ? 1 : 1_000);
            return Matcher.quoteReplacement(krw % 10_000 == 0 ? won(krw) : amount.group());
        });
    }

    /** 누가 언제까지인지는 원문에 적힌 만큼만 쓴다. */
    private static String subscription(MatchResult found) {
        String who = found.group("before") == null ? "" : found.group("spouse") == null ? "본인이 입주 전까지 "
                : "본인이나 배우자" + (found.group("engaged") == null ? "" : "(예비부부는 결혼할 사람)") + " 중 한 명이 입주 전까지 ";
        return who + "청약통장(주택청약종합저축" + (found.group("older") == null ? "" : "·청약저축") + ")에 가입해야 해요";
    }

    /** 같은 나이 조건이면서 더 좁은지. 만 65세 이상이면 공통 조건인 만 19세 이상은 말하지 않아도 된다. */
    private static boolean narrower(ProfileRule rule, ProfileRule wider) {
        return rule instanceof Range one && wider instanceof Range other && !one.equals(other)
                && one.kind() == Range.Kind.AGE && other.kind() == Range.Kind.AGE && one.field() == other.field()
                && one.minimum() >= other.minimum() && one.maximum() <= other.maximum();
    }

    /**
     * 상한 조건이면 가산 전 기본 상한. 가산을 넣은 조건은 ANY(기본 상한, 가산을 받는 가구…)이다({@link RuleAdjustments}).
     */
    private static Optional<FieldRule> limited(ProfileRule rule) {
        ProfileRule base = rule;
        if (rule instanceof Combination group && group.kind() == Combination.Kind.ANY && raised(group)) {
            base = group.children().getFirst();
        }
        return base instanceof FieldRule field && LIMITED.contains(field.field())
                ? Optional.of(field) : Optional.empty();
    }

    private static boolean raised(Combination group) {
        return group.children().stream().skip(1)
                .allMatch(child -> child instanceof Combination all && all.kind() == Combination.Kind.ALL);
    }

    private Limit limit(FieldRule base, ProfileCheck check) {
        List<String> details = new ArrayList<>();
        String text = switch (base) {
            case IncomeCeiling income -> income(income.limit(), details);
            case MoneyCeiling money -> won(money.maximum()) + " 이하";
            default -> "없어야 해요";
        };
        whose(base.field()).ifPresent(details::add);
        details.addAll(raisedFor(check.rule()));
        Matcher area = AREA_SCOPE.matcher(check.label());
        return new Limit(kind(base.field()).label, area.find() ? area.group(1) + " 주택은 " + text : text, details);
    }

    /** 가구원 수별 금액. 기준표에 금액이 없으면 비율로 쓴다. */
    private String income(IncomeLimit limit, List<String> details) {
        IncomeStandard standard = standards.get(limit.standardTableId());
        String basis = percents(limit);
        if (standard == null) {
            return basis + " 이하";
        }
        details.add(standard.baseYear() + "년 " + standardName(standard) + "의 " + basis);
        if (limit.fixedFamilyCount() != null) {
            return amount(standard, limit, limit.fixedFamilyCount()).map(value -> value + " 이하").orElse(basis + " 이하");
        }
        List<String> shown = amounts(standard, limit, 1, SHOWN_HOUSEHOLD_SIZE);
        List<String> larger = amounts(standard, limit, SHOWN_HOUSEHOLD_SIZE + 1, standard.maximumHouseholdSize());
        if (!larger.isEmpty()) {
            details.add(String.join(", ", larger) + " 이하");
        }
        return shown.isEmpty() ? basis + " 이하" : "가구원 수별 " + String.join(", ", shown) + " 이하";
    }

    private static List<String> amounts(IncomeStandard standard, IncomeLimit limit, long from, long to) {
        return LongStream.rangeClosed(from, to).boxed().flatMap(size ->
                amount(standard, limit, size).map(value -> size + "인 " + value).stream()).toList();
    }

    /** 판정과 같은 계산({@link IncomeLimit#maximum})을 만원 단위로 올려 쓴다. 신청할 수 있는 사람이 기준을 넘은 것으로 읽지 않게 한다. */
    private static Optional<String> amount(IncomeStandard standard, IncomeLimit limit, long householdSize) {
        return limit.maximum(standard, householdSize).map(value -> won(value
                .divide(BigDecimal.valueOf(10_000), 0, RoundingMode.CEILING).longValueExact() * 10_000));
    }

    private static String standardName(IncomeStandard standard) {
        return standard.kind().equals("STANDARD_MEDIAN_INCOME") ? "기준 중위소득" : "도시근로자 월평균 소득";
    }

    /** "100%(1인 가구 120%, 2인 가구 110%)". 가구원 수마다 다른 비율은 가산을 더한 값이다. */
    private static String percents(IncomeLimit limit) {
        if (limit.sizeExtraPercent().isEmpty()) {
            return limit.percent() + "%";
        }
        return limit.percent() + "% (" + new TreeMap<>(limit.sizeExtraPercent()).entrySet().stream()
                .map(extra -> extra.getKey() + "인 가구 " + (limit.percent() + extra.getValue()) + "%")
                .collect(Collectors.joining(", ")) + ")";
    }

    private static Optional<String> whose(ProfileField field) {
        return switch (field) {
            case APPLICANT_MONTHLY_INCOME, APPLICANT_ASSETS, APPLICANT_CAR_VALUE, APPLICANT_OWNS_CAR ->
                    Optional.of("신청하는 본인 기준");
            case PARENTS_MONTHLY_INCOME -> Optional.of("부모님 기준");
            case HOUSEHOLD_MONTHLY_INCOME, FAMILY_TOTAL_ASSETS -> Optional.of("함께 사는 세대원을 모두 합친 금액");
            case FAMILY_CAR_VALUE, FAMILY_OWNS_CAR -> Optional.of("세대원이 가진 자동차 기준");
            default -> Optional.empty();
        };
    }

    /** 기본 상한보다 높은 기준을 받는 가구. */
    private static List<String> raisedFor(ProfileRule rule) {
        if (!(rule instanceof Combination group)) {
            return List.of();
        }
        Set<ProfileField> fields = group.children().stream().skip(1).flatMap(PlainCondition::fields)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(ProfileField.class)));
        List<String> households = new ArrayList<>();
        if (fields.contains(ProfileField.HAS_CHILDREN_OR_PREGNANCY)
                || fields.contains(ProfileField.CHILDREN_COUNT_INCLUDING_FETUS)) {
            households.add(CHILDBIRTH_SINCE.getYear() + "년 " + CHILDBIRTH_SINCE.getMonthValue() + "월 "
                    + CHILDBIRTH_SINCE.getDayOfMonth() + "일 이후 태어난 자녀가 있거나 임신 중인 가구");
        }
        if (fields.contains(ProfileField.IS_DUAL_INCOME)) {
            households.add("맞벌이 부부");
        }
        return households.stream().map(household -> household + "는 기준이 더 높아요").toList();
    }

    private static Stream<ProfileField> fields(ProfileRule rule) {
        if (rule instanceof FieldRule field) {
            return Stream.of(field.field());
        }
        return rule.children().stream().flatMap(PlainCondition::fields);
    }

    private static int readingOrder(ProfileCheck check) {
        return fields(check.rule()).mapToInt(READING_ORDER::indexOf).filter(index -> index >= 0).min()
                .orElse(READING_ORDER.size());
    }

    /** 조건의 짧은 말. 하위 조건 하나라도 말로 바꾸지 못하면 비어 있다. */
    private Optional<String> phrase(ProfileRule rule) {
        return switch (rule) {
            case Combination group -> {
                // '혼인 중이 아닐 것'은 미혼과 자녀를 혼자 키우는 사람을 함께 받는 묶음으로 저장된다. 둘을 나눠 적으면 이혼·사별하고
                // 자녀가 없는 사람이 자기는 아니라고 읽는다.
                boolean notMarried = group.kind() == Combination.Kind.ANY && group.children().containsAll(NOT_MARRIED);
                List<Optional<String>> parts = group.children().stream()
                        .filter(child -> !notMarried || !child.equals(NOT_MARRIED.getLast()))
                        .map(child -> notMarried && child.equals(NOT_MARRIED.getFirst())
                                ? Optional.of("미혼(이혼·사별 포함)") : phrase(child))
                        .toList();
                if (parts.stream().anyMatch(Optional::isEmpty)) {
                    yield Optional.empty();
                }
                String joiner = group.kind() == Combination.Kind.ANY ? " 또는 " : "이면서 ";
                yield Optional.of(parts.stream().map(Optional::get).distinct().collect(Collectors.joining(joiner)));
            }
            case Equals equals -> equal(equals);
            case Range range -> range(range);
            case RegionIn region -> region(region);
            default -> Optional.empty();
        };
    }

    private Optional<String> region(RegionIn rule) {
        if (rule.field() != ProfileField.RESIDENCE_REGION || !regionNames.keySet().containsAll(rule.regions())) {
            return Optional.empty();
        }
        List<String> names = rule.regions().stream().map(regionNames::get).distinct().toList();
        // 구가 나뉜 시는 시와 모든 구의 코드가 함께 온다. 시만 적으면 된다.
        return Optional.of(names.stream()
                .filter(name -> names.stream().noneMatch(wider -> name.startsWith(wider + " ")))
                .collect(Collectors.joining(" 또는 ")) + " 거주");
    }

    private static Optional<String> equal(Equals rule) {
        boolean yes = rule.expected().equals("true");
        return Optional.ofNullable(switch (rule.field()) {
            case FAMILY_TYPE -> switch (rule.expected()) {
                case "UNMARRIED" -> "미혼";
                case "SINGLE_PARENT" -> "한부모가족";
                case "COUPLE_OR_ENGAGED" -> "부부 또는 예비부부";
                default -> null;
            };
            case APPLICANT_OWNS_HOUSE -> yes ? null : "본인 무주택";
            case FAMILY_OWNS_HOUSE -> yes ? null : HOMELESS_HOUSEHOLD;
            case IS_UNIVERSITY_STUDENT -> yes ? "대학생" : "대학생이 아닌 사람";
            case IS_JOB_SEEKER -> yes ? "취업준비생" : null;
            case HAS_CHILDREN_OR_PREGNANCY -> yes ? "자녀가 있거나 임신 중" : null;
            default -> null;
        });
    }

    private static Optional<String> range(Range rule) {
        return Optional.ofNullable(switch (rule.kind()) {
            case AGE -> rule.field() == ProfileField.YOUNGEST_CHILD ? years(rule) + " 자녀가 있는 사람" : years(rule);
            case MONTHS_SINCE -> rule.minimum() == 0 ? "혼인 " + period(rule.maximum()) + " 이내" : null;
            case NUMBER -> rule.field() == ProfileField.CURRENT_REGION_RESIDENCE_MONTHS
                    ? "지금 지역에 " + period(rule.minimum()) + " 이상 거주" : null;
            case DAYS_FROM_REFERENCE -> null;
        });
    }

    private static String years(Range rule) {
        if (rule.maximum() >= 150) {
            return "만 " + rule.minimum() + "세 이상";
        }
        if (rule.minimum() == 0) {
            return "만 " + rule.maximum() + "세 이하";
        }
        return "만 " + rule.minimum() + "~" + rule.maximum() + "세";
    }

    private static String period(long months) {
        return months % 12 == 0 ? months / 12 + "년" : months + "개월";
    }

    private static Kind kind(ProfileField field) {
        return switch (field) {
            case APPLICANT_MONTHLY_INCOME, HOUSEHOLD_MONTHLY_INCOME, PARENTS_MONTHLY_INCOME -> Kind.INCOME;
            case APPLICANT_ASSETS, FAMILY_TOTAL_ASSETS -> Kind.ASSETS;
            default -> Kind.CAR;
        };
    }

    private enum Kind {
        INCOME("월소득"),
        ASSETS("총자산"),
        CAR("자동차");

        private final String label;

        Kind(String label) {
            this.label = label;
        }
    }
}
