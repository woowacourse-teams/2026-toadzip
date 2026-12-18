package com.toadzip.backend.eligibility.domain;

import com.toadzip.backend.eligibility.domain.ProfileRule.Combination;
import com.toadzip.backend.eligibility.domain.ProfileRule.Equals;
import com.toadzip.backend.eligibility.domain.ProfileRule.IncomeCeiling;
import com.toadzip.backend.eligibility.domain.ProfileRule.MoneyCeiling;
import com.toadzip.backend.eligibility.domain.ProfileRule.Range;
import com.toadzip.backend.eligibility.domain.ProfileRule.RegionIn;
import com.toadzip.backend.eligibility.exception.InvalidEligibilityException;

import java.util.Set;

public final class ProfileRuleValidator {
    private final Set<Long> standardIds;

    public ProfileRuleValidator(Set<Long> standardIds) {
        this.standardIds = Set.copyOf(standardIds);
    }

    public void validate(ProfileRule rule) {
        validate(rule, 0, new NodeBudget());
    }

    private void validate(ProfileRule rule, int depth, NodeBudget count) {
        require(rule != null, "기본 조건의 연산이 필요합니다.");
        require(depth <= 8 && count.next() <= 256, "기본 조건의 크기 또는 깊이를 초과했습니다.");
        switch (rule) {
            case Combination combination -> {
                require(
                        !combination.children().isEmpty() && combination.children().size() <= 32,
                        "조건 조합은 비어 있을 수 없습니다.");
                for (ProfileRule child : combination.children()) {
                    validate(child, depth + 1, count);
                }
            }
            case Equals equals -> equality(equals);
            case Range range -> range(range);
            case RegionIn regionIn ->
                    require(
                            regionIn.field() == ProfileField.RESIDENCE_REGION && !regionIn.regions().isEmpty(),
                            "거주지역 목록이 필요합니다.");
            case MoneyCeiling ceiling ->
                    require(
                            ceiling.field().type() == ProfileField.Type.MONEY && ceiling.maximum() >= 0,
                            "금액 상한이 필요합니다.");
            case IncomeCeiling ceiling -> income(ceiling);
        }
    }

    private void equality(Equals rule) {
        if (rule.field().type() == ProfileField.Type.BOOLEAN) {
            require(Set.of("true", "false").contains(rule.expected()), "불리언 기준이 올바르지 않습니다.");
            return;
        }
        if (rule.field() == ProfileField.FAMILY_TYPE) {
            require(
                    Set.of("UNMARRIED", "SINGLE_PARENT", "COUPLE_OR_ENGAGED")
                            .contains(rule.expected()),
                    "가족 형태 기준이 올바르지 않습니다.");
            return;
        }
        require(
                rule.field().type() == ProfileField.Type.COUNT
                        && rule.expected().matches("[0-9]{1,3}"),
                "일치 비교에 지원하지 않는 입력입니다.");
    }

    private void range(Range rule) {
        switch (rule.kind()) {
            case AGE -> {
                require(
                        Set.of(ProfileField.BIRTH_DATE, ProfileField.YOUNGEST_CHILD)
                                .contains(rule.field()),
                        "나이 비교 항목이 아닙니다.");
                bounds(rule, 150);
            }
            case NUMBER -> {
                require(Set.of(ProfileField.Type.COUNT, ProfileField.Type.MONTHS).contains(rule.field().type()),
                        "인원 또는 거주기간만 수치 범위로 비교합니다.");
                bounds(rule, 1800);
            }
            case DAYS_FROM_REFERENCE -> {
                require(rule.field() == ProfileField.CURRENT_LEASE_END_DATE, "계약 종료일 비교 항목이 아닙니다.");
                require(rule.minimum() >= -36525 && rule.maximum() <= 36525
                                && rule.minimum() <= rule.maximum(), "기준일 전후 일수 범위가 올바르지 않습니다.");
            }
            case MONTHS_SINCE -> {
                require(rule.field() == ProfileField.MARRIAGE_EVENT, "혼인신고일만 혼인기간으로 비교합니다.");
                bounds(rule, 1800);
            }
        }
    }

    private void bounds(Range rule, long limit) {
        require(
                rule.minimum() >= 0
                        && rule.maximum() >= rule.minimum()
                        && rule.maximum() <= limit,
                "기간 범위가 올바르지 않습니다.");
    }

    private void income(IncomeCeiling rule) {
        require(
                Set.of(
                                ProfileField.APPLICANT_MONTHLY_INCOME,
                                ProfileField.HOUSEHOLD_MONTHLY_INCOME,
                                ProfileField.PARENTS_MONTHLY_INCOME)
                        .contains(rule.field()),
                "소득 입력만 소득표와 비교할 수 있습니다.");
        var limit = rule.limit();
        require(standardIds.contains(limit.standardTableId()), "소득 기준표를 찾을 수 없습니다.");
        require(limit.percent() > 0 && limit.percent() <= 1000, "소득 비율이 올바르지 않습니다.");
        require(
                (limit.fixedFamilyCount() == null) != (limit.familyCountField() == null),
                "가구원수 기준을 하나만 선택해야 합니다.");
        if (limit.familyCountField() != null) {
            require(
                    limit.familyCountField() == ProfileField.REGISTERED_FAMILY_COUNT,
                    "현재 수집하지 않는 가구원수를 사용할 수 없습니다.");
        }
        if (limit.fixedFamilyCount() != null) {
            require(
                    limit.fixedFamilyCount() > 0 && limit.fixedFamilyCount() <= 100,
                    "고정 가구원수가 올바르지 않습니다.");
        }
        require(
                limit.sizeExtraPercent().entrySet().stream()
                        .allMatch(
                                entry ->
                                        entry.getKey() > 0
                                                && entry.getKey() <= 100
                                                && entry.getValue() >= 0
                                                && entry.getValue() <= 1000),
                "가구원수 가산이 올바르지 않습니다.");
    }

    private static final class NodeBudget {
        private int count;

        int next() {
            return ++count;
        }
    }

    static void require(boolean condition, String message) {
        if (!condition) {
            throw new InvalidEligibilityException(message);
        }
    }
}
