package com.toadzip.backend.announcement.schedule.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class AnnouncementDDayTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 19);
    private static final LocalDate START = LocalDate.of(2026, 12, 22);
    private static final LocalDate END = LocalDate.of(2026, 12, 29);

    // 접수 상태가 늘거나 이름이 바뀌면 여기서 어긋남을 잡는다.
    @ParameterizedTest
    @EnumSource(ApplicationStatus.class)
    void 공고_접수_상태마다_D_day는_접수_전이면_시작일까지_열린_접수는_마감일까지_조건부와_끝난_접수는_세지_않는다(
            ApplicationStatus status) {
        Integer expected = switch (status) {
            case BEFORE_APPLICATION -> 3;
            case APPLYING -> 10;
            case CONDITIONAL, CLOSED, CANCELLED -> null;
        };

        assertEquals(expected, AnnouncementDDay.of(status, TODAY, START, END));
    }

    @Test
    void 상태를_모르면_마감일까지_센다() {
        assertEquals(10, AnnouncementDDay.of(null, TODAY, START, END));
    }

    @Test
    void 확정_마감일이_없으면_접수_전이라도_세지_않는다() {
        assertNull(AnnouncementDDay.of(ApplicationStatus.BEFORE_APPLICATION, TODAY, START, null));
        assertNull(AnnouncementDDay.of(ApplicationStatus.APPLYING, TODAY, START, null));
    }
}
