package com.toadzip.backend.global.config;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

/**
 * 컨텍스트를 나눠 쓰는 테스트가 Clock 빈을 바꾸지 않고 시각만 정하게 하는 시계다. 기본값은 운영 {@link ClockConfig}와 같은 서울 시스템
 * 시각이며, {@link TestClockResetListener}가 테스트 메서드마다 기본값으로 되돌린다.
 */
public final class TestClock extends Clock {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private volatile Clock current = systemClock();

    public void fixAt(Instant instant) {
        fixAt(instant, SEOUL);
    }

    public void fixAt(Instant instant, ZoneId zone) {
        current = Clock.fixed(instant, zone);
    }

    public void advance(Duration duration) {
        current = Clock.offset(current, duration);
    }

    public void reset() {
        current = systemClock();
    }

    @Override
    public ZoneId getZone() {
        return current.getZone();
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return current.withZone(zone);
    }

    @Override
    public Instant instant() {
        return current.instant();
    }

    private static Clock systemClock() {
        return Clock.system(SEOUL);
    }
}
