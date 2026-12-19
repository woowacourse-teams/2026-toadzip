package com.toadzip.backend.correction.apply.domain;

import java.time.LocalDateTime;

/** 보정으로 쓸 일반 일정은 종료가 시작보다 빠를 수 없다. */
public final class SchedulePeriodRule {

    private SchedulePeriodRule() {
    }

    public static void verify(LocalDateTime startAt, LocalDateTime endAt) {
        if (endAt.isBefore(startAt)) {
            throw new IllegalArgumentException("일정 종료가 시작보다 빠릅니다.");
        }
    }
}
