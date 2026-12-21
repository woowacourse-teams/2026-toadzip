package com.toadzip.backend.eligibility.domain;

import static com.toadzip.backend.eligibility.domain.AnnouncementLabels.compact;

import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Adjustment;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Requirement;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.RequirementKind;
import com.toadzip.backend.eligibility.domain.ProfileRule.FieldRule;
import com.toadzip.backend.eligibility.domain.ProfileRule.MoneyCeiling;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 판정하지 않는 요건과 계산하지 못한 가산을 '신청 전에 확인할 자격' 목록에 보일 문구로 쓴다. 관리자 화면은 이 문구로 워커 경고를
 * 요건에 붙인다.
 */
final class ListedRequirementText {
    /**
     * 요건 종류 이름(워커 eligibility.py의 _KIND_NAMES와 같다). 관리자 화면은 워커 경고를 문구와 이 이름으로 요건에 붙이므로,
     * 자산·자동차처럼 같은 원문 문구를 쓰는 요건의 목록 항목은 이 이름을 앞에 붙여 서로 구분한다.
     */
    private static final Map<RequirementKind, String> KIND_NAMES = Map.ofEntries(Map.entry(RequirementKind.AGE, "나이"),
            Map.entry(RequirementKind.NO_HOUSE, "무주택"), Map.entry(RequirementKind.INCOME, "소득"),
            Map.entry(RequirementKind.ASSETS, "자산"), Map.entry(RequirementKind.CAR_VALUE, "자동차가액"),
            Map.entry(RequirementKind.NO_CAR, "자동차 미보유"), Map.entry(RequirementKind.RESIDENCE, "거주"),
            Map.entry(RequirementKind.MARRIAGE_PERIOD, "혼인기간"), Map.entry(RequirementKind.FAMILY_TYPE, "가족 형태"),
            Map.entry(RequirementKind.UNIVERSITY_STUDENT, "대학생"), Map.entry(RequirementKind.JOB_SEEKER, "취업준비생"));

    private ListedRequirementText() {
    }

    /**
     * 목록 문구. 판정 조건으로 바꿀 수 있는 무주택·자동차·자산 요건은 원문 조각 대신 그 조건으로 짧게 쓴다.
     * 원문 대조를 통과하지 못한 값일 수 있어, 금액은 원문에 같은 금액이 적혀 있을 때만 쓰고 가산은 받는 가구를 함께 적는다.
     * 그 밖에는 '종류: 원문'이다. 관리자 화면이 이 꼴로 워커 경고를 항목에 붙인다.
     */
    static String listedText(Requirement requirement, ProfileRule candidate, String text) {
        String raw = text;
        String kindName = KIND_NAMES.get(requirement.kind());
        if (kindName != null) {
            raw = kindName + ": " + text;
        }
        if (!(candidate instanceof FieldRule compared)) {
            return raw;
        }
        return switch (compared.field()) {
            case FAMILY_OWNS_HOUSE -> "세대원 모두 무주택";
            case APPLICANT_OWNS_HOUSE -> "본인 무주택";
            case FAMILY_OWNS_CAR -> "세대원 모두 자동차 없음";
            case APPLICANT_OWNS_CAR -> "본인 자동차 없음";
            case FAMILY_CAR_VALUE, APPLICANT_CAR_VALUE, FAMILY_TOTAL_ASSETS, APPLICANT_ASSETS ->
                    amountText(requirement, compared).orElse(raw);
            default -> raw;
        };
    }

    /** 높아지는 기준을 계산하지 못한 가산 안내. 자산·자동차처럼 같은 원문 문구를 쓰는 요건도 구분되게 어느 기준인지 밝힌다. */
    static String uncomputedAdjustmentText(Requirement requirement, List<Adjustment> uncomputed) {
        return adjustmentNames(uncomputed) + " 가구는 " + KIND_NAMES.getOrDefault(requirement.kind(), "이")
                + " 기준이 더 높아요. 얼마나 높은지는 공고문에서 확인해 주세요.";
    }

    /** 자산·자동차가액 상한을 금액으로 쓴 문구. 원문에 같은 금액(만원 단위)이 적혀 있지 않으면 비어 있다. */
    private static Optional<String> amountText(Requirement requirement, FieldRule compared) {
        if (!(compared instanceof MoneyCeiling ceiling)) {
            return Optional.empty();
        }
        long maximum = ceiling.maximum();
        String written = compact(requirement.asWritten()).replace(",", "");
        if (maximum % 10_000 != 0
                || !Pattern.compile("(?<!\\d)" + maximum / 10_000 + "(?!\\d)").matcher(written).find()) {
            return Optional.empty();
        }
        String limit = won(maximum) + " 이하" + raisedNote(requirement.adjustments());
        ProfileField field = compared.field();
        if (field == ProfileField.FAMILY_TOTAL_ASSETS) {
            return Optional.of("세대원 자산을 모두 합쳐 " + limit);
        }
        if (field == ProfileField.APPLICANT_ASSETS) {
            return Optional.of("본인 자산을 모두 합쳐 " + limit);
        }
        String owner = "본인이";
        if (field == ProfileField.FAMILY_CAR_VALUE) {
            owner = "세대원이";
        }
        // '개별 자동차가액'은 차를 한 대씩 따진다. 합계로 읽히지 않게 풀어 쓴다.
        if (written.contains("개별")) {
            return Optional.of(owner + " 가진 자동차는 한 대씩 따져 모두 가액이 " + limit);
        }
        return Optional.of(owner + " 가진 자동차 가액이 " + limit);
    }

    /** 가산이 있으면 적은 금액은 기본 기준이다. 누가 더 높은 기준을 받는지 함께 적는다. */
    private static String raisedNote(List<Adjustment> adjustments) {
        if (adjustments.isEmpty()) {
            return "";
        }
        return " (" + adjustmentNames(adjustments) + " 가구는 기준이 더 높아요)";
    }

    /** 45,420,000 → "4,542만원", 345,000,000 → "3억 4,500만원". 만원 단위로 떨어지지 않으면 원 단위로 쓴다. */
    private static String won(long krw) {
        if (krw % 10_000 != 0) {
            return String.format("%,d원", krw);
        }
        long man = krw / 10_000;
        if (man < 10_000) {
            return String.format("%,d만원", man);
        }
        if (man % 10_000 == 0) {
            return (man / 10_000) + "억원";
        }
        return String.format("%d억 %,d만원", man / 10_000, man % 10_000);
    }

    private static String adjustmentNames(List<Adjustment> adjustments) {
        List<String> names = adjustments.stream().map(adjustment -> switch (adjustment.kind()) {
            case CHILDBIRTH -> "출산자녀";
            case DUAL_INCOME -> "맞벌이";
            case DISABILITY -> "장애인 등";
            case OTHER, UNKNOWN -> "그 밖의";
        }).distinct().toList();
        return String.join("·", names);
    }
}
