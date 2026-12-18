package com.toadzip.backend.announcement.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class AnnouncementNotFoundException extends BusinessException {

    public AnnouncementNotFoundException() {
        super(AnnouncementErrorCode.ANNOUNCEMENT_NOT_FOUND, "모집 공고를 찾을 수 없습니다.");
    }
}
