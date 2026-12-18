package com.toadzip.backend.announcement.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class InvalidAnnouncementCursorException extends BusinessException {

    public InvalidAnnouncementCursorException() {
        super(AnnouncementErrorCode.INVALID_CURSOR, "커서 값을 확인해 주세요.");
    }
}
