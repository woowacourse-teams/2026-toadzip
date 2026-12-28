package com.toadzip.backend.announcement.dto.response;

import com.toadzip.backend.announcement.schedule.domain.CalendarEvent;
import com.toadzip.backend.announcement.schedule.domain.CalendarEventKind;
import java.time.LocalDateTime;

/**
 * 공고 목록 달력에 놓는 일정. 단지나 순위마다 날짜가 다르면 이름으로 누구의 일정인지 가른다. 자정은 시각을 모르는 날짜다.
 */
public record CalendarEventResponse(CalendarEventKind kind, String name, LocalDateTime startAt, LocalDateTime endAt) {

    public static CalendarEventResponse from(CalendarEvent event) {
        return new CalendarEventResponse(event.kind(), event.name(), event.startAt(), event.endAt());
    }
}
