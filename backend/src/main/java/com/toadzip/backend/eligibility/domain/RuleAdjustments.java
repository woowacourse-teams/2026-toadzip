package com.toadzip.backend.eligibility.domain;

import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Adjustment;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.AdjustmentKind;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Requirement;
import com.toadzip.backend.eligibility.domain.ProfileRule.Combination;
import com.toadzip.backend.eligibility.domain.ProfileRule.Equals;
import com.toadzip.backend.eligibility.domain.ProfileRule.IncomeCeiling;
import com.toadzip.backend.eligibility.domain.ProfileRule.IncomeLimit;
import com.toadzip.backend.eligibility.domain.ProfileRule.MoneyCeiling;
import com.toadzip.backend.eligibility.domain.ProfileRule.Range;
import com.toadzip.backend.eligibility.domain.ProfileRule.RegionIn;
import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 추출 요건의 가산(출산자녀·맞벌이 등)을 판정 조건에 넣는다. 원문의 가산 비율을 읽어 높아진 기준을 만들고, 계산하지 못한 가산은
 * 호출한 쪽이 목록으로 알리게 돌려준다.
 */
final class RuleAdjustments {
    /** 공공임대 출산가구 가산의 출산자녀 기준일. 이날 이후 출산한 미성년자녀(태아 포함)를 출산자녀로 센다. */
    private static final LocalDate CHILDBIRTH_SINCE = LocalDate.of(2023, 3, 28);
    // "맞벌이 부부 120퍼센트 이하", "맞벌이 2인 가구의 경우 130퍼센트 이하", "맞벌이 가구 20%p 가산".
    // 그룹 1은 가구원 수, 그룹 3이 있으면 기본 비율에 더하는 값이다.
    private static final Pattern DUAL_INCOME_PERCENT = Pattern.compile(
            "맞벌이[^\\d%]{0,15}?(?:(\\d)\\s*인[^\\d%]{0,15}?)?(\\d{1,3})\\s*(?:%|퍼센트)\\s*(p|포인트)?");
    /** 출산자녀 수별 가산 비율: "2인 이상 20%", "1인 10% 가산", "1명당 10%p". */
    private static final Pattern CHILDBIRTH_TIER = Pattern.compile(
            "(\\d)\\s*(?:인|명)\\s*(당)?\\s*(이상)?[^\\d%]{0,10}?(\\d{1,3})\\s*(?:%|퍼센트)");

    /** 신청자격 기준일. 출산자녀 기준일 이후 태어난 막내를 막내 나이로 가린다. */
    private final LocalDate referenceDate;

    RuleAdjustments(LocalDate referenceDate) {
        this.referenceDate = referenceDate;
    }

    /**
     * 가산을 판정에 넣는다. 출산자녀 가산은 원문의 비율("출산자녀 2인 이상 20% 가산, 출산자녀 1인 10% 가산")을 읽어
     * 출산자녀 수별 높아진 기준(금액은 비율만큼 올려 만원 단위 올림, 소득은 비율 %p를 더함)으로 판정한다.
     * 비율을 읽지 못한 출산자녀 가산과 맞벌이 가산은 가산을 받을 수 있는 사람(자녀가 있는 한부모·부부, 맞벌이 부부)을
     * 기본 기준을 넘어도 충족으로 본다. 지원해 볼 만한 사람을 미충족으로 돌려보내지 않기 위해서다. 알아볼 입력이 없는 가산(장애인 등)은
     * 기본 기준으로 판정한다. 계산하지 못한 가산은 uncomputed에 모아 목록으로 알린다.
     */
    ProfileRule withAdjustments(ProfileRule rule, List<Adjustment> adjustments, List<Adjustment> uncomputed) {
        List<ProfileRule> alternatives = new ArrayList<>(List.of(rule));
        for (Adjustment adjustment : adjustments) {
            if (adjustment.kind() == AdjustmentKind.CHILDBIRTH) {
                List<ProfileRule> tiers = childbirthTiers(rule, adjustment.asWritten());
                if (!tiers.isEmpty()) {
                    alternatives.addAll(tiers);
                    continue;
                }
                alternatives.add(group(Combination.Kind.ALL, List.of(group(Combination.Kind.ANY, List.of(
                        equal(ProfileField.FAMILY_TYPE, "SINGLE_PARENT"),
                        equal(ProfileField.FAMILY_TYPE, "COUPLE_OR_ENGAGED"))),
                        equal(ProfileField.HAS_CHILDREN_OR_PREGNANCY, "true"))));
            } else if (adjustment.kind() == AdjustmentKind.DUAL_INCOME) {
                Optional<Integer> extra = dualIncomeExtra(rule, adjustment.asWritten());
                List<ProfileRule> dual = new ArrayList<>(List.of(equal(ProfileField.FAMILY_TYPE, "COUPLE_OR_ENGAGED"),
                        equal(ProfileField.IS_DUAL_INCOME, "true")));
                extra.ifPresent(percent -> dual.add(raised(rule, percent)));
                alternatives.add(group(Combination.Kind.ALL, dual));
                if (extra.isPresent()) {
                    continue;
                }
            }
            uncomputed.add(adjustment);
        }
        if (alternatives.size() == 1) {
            return rule;
        }
        return group(Combination.Kind.ANY, alternatives);
    }

    /**
     * 출산자녀 수별 가산 기준. 출산자녀는 정책 기준일(2023.3.28.) 이후 출산한 미성년자녀(태아 포함)이고, 그런 자녀가 있으면
     * 기존 미성년자녀도 최대 2자녀까지 센다(공공임대 공고 공통 문구). 막내가 기준일 이후 태어났는지는 막내 나이로 본다.
     * 나이는 만 나이라 기준일보다 최대 1년 일찍 태어난 막내도 출산자녀로 볼 수 있다(넓게 보는 쪽이다).
     * 비율을 읽지 못했거나 금액·소득 기준이 아니면 빈 목록이다.
     */
    private List<ProfileRule> childbirthTiers(ProfileRule rule, String asWritten) {
        Map<Integer, Integer> percents = childbirthPercents(asWritten);
        boolean scalable = rule instanceof MoneyCeiling || rule instanceof IncomeCeiling;
        if (percents.isEmpty() || !scalable) {
            return List.of();
        }
        ProfileRule born = born();
        List<Integer> counts = new ArrayList<>(percents.keySet());
        List<ProfileRule> tiers = new ArrayList<>();
        for (int index = 0; index < counts.size(); index++) {
            int count = counts.get(index);
            long until = lastCount(counts, index);
            tiers.add(group(Combination.Kind.ALL, List.of(born,
                    range(Range.Kind.NUMBER, ProfileField.CHILDREN_COUNT_INCLUDING_FETUS, count, until),
                    raised(rule, percents.get(count)))));
        }
        return tiers;
    }

    /** 출산자녀가 있는지. 기준일을 모르거나 출산자녀 기준일 전이면 자녀(태아 포함)가 있는지로 본다. */
    private ProfileRule born() {
        if (referenceDate == null || referenceDate.isBefore(CHILDBIRTH_SINCE)) {
            return equal(ProfileField.HAS_CHILDREN_OR_PREGNANCY, "true");
        }
        return range(Range.Kind.AGE, ProfileField.YOUNGEST_CHILD, 0L,
                Period.between(CHILDBIRTH_SINCE, referenceDate).getYears());
    }

    /** 이 가산 구간이 받는 가장 많은 자녀 수. 다음 구간의 자녀 수 바로 앞까지이고, 마지막 구간은 끝이 없다. */
    private static long lastCount(List<Integer> counts, int index) {
        if (index + 1 < counts.size()) {
            return counts.get(index + 1) - 1L;
        }
        return Requirement.MAXIMUM_MONTHS;
    }

    /**
     * "출산자녀 2인 이상 20% 가산, 출산자녀 1인 10% 가산" → {1:10, 2:20}(자녀 수 오름차순). "자녀 1명당 10%"처럼 한 명당 비율만 있으면
     * 최대 2자녀까지 센다는 기준대로 {1:10, 2:20}이다. 읽지 못하면 빈 지도다.
     */
    static Map<Integer, Integer> childbirthPercents(String asWritten) {
        Map<Integer, Integer> percents = new TreeMap<>();
        if (asWritten == null || !(asWritten.contains("자녀") || asWritten.contains("출산"))) {
            return percents;
        }
        boolean perChild = false;
        // 가구원 수 가산("1인 가구 20%")과 섞여 있어도 출산자녀 비율만 읽는다. 쉼표 뒤 칸에 '자녀'가 다시 적히지 않는 표기도 있다.
        for (String part : asWritten.split("[,;\\n]")) {
            if (part.contains("가구") && !part.contains("자녀") && !part.contains("출산")) {
                continue;
            }
            Matcher matcher = CHILDBIRTH_TIER.matcher(part);
            while (matcher.find()) {
                int count = Integer.parseInt(matcher.group(1));
                int percent = Integer.parseInt(matcher.group(4));
                if (count < 1 || percent < 1 || percent > 100) {
                    return new TreeMap<>();
                }
                perChild |= matcher.group(2) != null;
                percents.putIfAbsent(count, percent);
            }
        }
        if (perChild && percents.size() == 1 && percents.containsKey(1)) {
            percents.put(2, percents.get(1) * 2);
        }
        return percents;
    }

    /**
     * 맞벌이 소득 상한이 기본 비율보다 몇 %p 높은지. "맞벌이 부부 120퍼센트 이하"는 기본 100%에서 20, "맞벌이 20%p 가산"은 20이다.
     * 가구원 수를 적은 비율("맞벌이 2인 가구의 경우 130퍼센트 이하")은 그 가구원 수의 기준(기본 100% + 2인 가산 10%p)에서 센다.
     * 소득 기준이 아니거나 비율을 읽지 못하면 비어 있다.
     */
    private static Optional<Integer> dualIncomeExtra(ProfileRule rule, String asWritten) {
        if (!(rule instanceof IncomeCeiling income) || asWritten == null) {
            return Optional.empty();
        }
        Matcher matcher = DUAL_INCOME_PERCENT.matcher(asWritten);
        if (!matcher.find()) {
            return Optional.empty();
        }
        int percent = Integer.parseInt(matcher.group(2));
        IncomeLimit limit = income.limit();
        int sizeExtra = 0;
        if (matcher.group(1) != null) {
            sizeExtra = limit.sizeExtraPercent().getOrDefault(Long.parseLong(matcher.group(1)), 0);
        }
        int extra = percent;
        if (matcher.group(3) == null) {
            extra = percent - limit.percent() - sizeExtra;
        }
        if (extra <= 0 || extra > 100) {
            return Optional.empty();
        }
        return Optional.of(extra);
    }

    /** 가산 비율만큼 높인 기준. 금액은 비율만큼 올려 만원 단위로 올림하고, 소득은 비율 %p를 더한다. */
    private static ProfileRule raised(ProfileRule rule, int percent) {
        return switch (rule) {
            case IncomeCeiling income -> {
                IncomeLimit limit = income.limit();
                yield new IncomeCeiling(income.field(), new IncomeLimit(limit.standardTableId(),
                        limit.percent() + percent, limit.sizeExtraPercent(), limit.familyCountField(),
                        limit.fixedFamilyCount()));
            }
            case MoneyCeiling money -> new MoneyCeiling(money.field(),
                    Math.ceilDiv(money.maximum() * (100 + percent), 100L * 10_000) * 10_000);
            case Combination _, Equals _, Range _, RegionIn _ ->
                    throw new IllegalStateException("금액·소득 기준만 가산으로 높일 수 있습니다.");
        };
    }

    private static ProfileRule equal(ProfileField field, String value) {
        return new ProfileRule.Equals(field, value);
    }

    private static ProfileRule range(Range.Kind kind, ProfileField field, long minimum, long maximum) {
        return new Range(kind, field, minimum, maximum);
    }

    private static ProfileRule group(Combination.Kind kind, List<ProfileRule> children) {
        return new Combination(kind, children);
    }
}
