package com.toadzip.backend.announcement.schedule.domain;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * 사용자가 자기 캘린더에 넣는 일정 하나. 자정은 시각을 모르는 날짜라서, 시작과 끝의 시각을 모두 알 때만 시각이 있는 일정이다.
 *
 * @param id 같은 일정을 다시 저장해도 겹치지 않게 하는 이름
 * @param complexNames 이 일정이 적용되는 단지. 공고 전체의 일정이거나 단지를 모르면 비어 있다.
 * @param note 접수 조건. 없으면 null
 */
public record CalendarEvent(String id, CalendarEventKind kind, String name, LocalDateTime startAt, LocalDateTime endAt,
        List<String> complexNames, String note) {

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
        return !at.toLocalTime().equals(LocalTime.MIDNIGHT);
    }
}
