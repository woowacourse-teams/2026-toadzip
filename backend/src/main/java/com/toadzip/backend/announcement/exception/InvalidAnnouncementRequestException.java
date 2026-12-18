package com.toadzip.backend.announcement.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class InvalidAnnouncementRequestException extends BusinessException {

    public InvalidAnnouncementRequestException() {
        super(AnnouncementErrorCode.INVALID_REQUEST, "요청 값을 확인해 주세요.");
    }
}
