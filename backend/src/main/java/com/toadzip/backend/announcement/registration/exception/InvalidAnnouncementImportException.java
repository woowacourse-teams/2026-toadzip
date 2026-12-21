package com.toadzip.backend.announcement.registration.exception;

import com.toadzip.backend.announcement.exception.AnnouncementErrorCode;
import com.toadzip.backend.global.exception.BusinessException;

public class InvalidAnnouncementImportException extends BusinessException {

    public InvalidAnnouncementImportException() {
        super(AnnouncementErrorCode.ANNOUNCEMENT_IMPORT_INVALID, "검토가 완료되지 않은 공고 가져오기 요청입니다.");
    }
}
