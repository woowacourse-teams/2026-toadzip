package com.toadzip.backend.correction.apply.domain;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class SchedulePeriodRuleTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 10, 10, 9, 0);

    @Test
    void 종료가_시작과_같거나_늦으면_통과한다() {
        assertThatCode(() -> SchedulePeriodRule.verify(START, START)).doesNotThrowAnyException();
        assertThatCode(() -> SchedulePeriodRule.verify(START, START.plusDays(1))).doesNotThrowAnyException();
    }

    @Test
    void 종료가_시작보다_빠르면_거절한다() {
        assertThatThrownBy(() -> SchedulePeriodRule.verify(START, START.minusMinutes(1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("일정 종료가 시작보다 빠릅니다.");
    }
}
