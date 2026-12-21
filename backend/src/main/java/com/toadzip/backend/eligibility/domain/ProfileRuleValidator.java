package com.toadzip.backend.eligibility.domain;

import com.toadzip.backend.eligibility.exception.InvalidEligibilityException;

import java.util.Set;

/** 저장할 판정 조건의 크기(256개)와 깊이(8단계)를 제한하고, 조건마다 종류가 아는 모양과 범위를 검증한다. */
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
        rule.validate(standardIds);
        for (ProfileRule child : rule.children()) {
            validate(child, depth + 1, count);
        }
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
