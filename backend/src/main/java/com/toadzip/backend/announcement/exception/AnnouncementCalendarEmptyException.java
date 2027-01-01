package com.toadzip.backend.announcement.exception;

import com.toadzip.backend.global.exception.BusinessException;

/** 취소됐거나 모든 일정이 끝나 캘린더에 넣을 것이 없는 공고다. */
public class AnnouncementCalendarEmptyException extends BusinessException {

    public AnnouncementCalendarEmptyException() {
        super(AnnouncementErrorCode.ANNOUNCEMENT_CALENDAR_EMPTY, "남은 일정이 없습니다.");
    }
}
