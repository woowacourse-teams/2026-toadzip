package com.toadzip.backend.announcement.schedule.domain;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * 사용자가 자기 캘린더에 넣는 일정 하나. 자정과 23시 59분 59초는 기관이 시각 없이 날짜만 준 값이라서, 시작과 끝의 시각을 모두 알 때만 시각이 있는 일정이다.
 *
 * @param id 같은 일정을 다시 저장해도 겹치지 않게 하는 이름
 * @param complexNames 이 일정이 적용되는 단지. 공고 전체의 일정이거나 단지를 모르면 비어 있다.
 * @param note 접수 조건. 없으면 null
 */
public record CalendarEvent(String id, CalendarEventKind kind, String name, LocalDateTime startAt, LocalDateTime endAt,
        List<String> complexNames, String note) {

    private static final LocalTime END_OF_DAY = LocalTime.of(23, 59, 59);

    public CalendarEvent {
        complexNames = List.copyOf(complexNames);
    }

    public boolean allDay() {
        return !hasTime(startAt) || !hasTime(endAt);
    }

    boolean endedBefore(LocalDateTime now) {
        if (hasTime(endAt)) {
            return endAt.isBefore(now);
        }
        return endAt.toLocalDate().isBefore(now.toLocalDate());
    }

    static boolean hasTime(LocalDateTime at) {
        LocalTime time = at.toLocalTime();
        return !time.equals(LocalTime.MIDNIGHT) && !time.equals(END_OF_DAY);
    }
}
