package com.toadzip.backend.announcement.registration.exception;

import com.toadzip.backend.announcement.exception.AnnouncementErrorCode;
import com.toadzip.backend.global.exception.BusinessException;

public class AnnouncementImportDuplicatedException extends BusinessException {

    public AnnouncementImportDuplicatedException() {
        super(AnnouncementErrorCode.ANNOUNCEMENT_IMPORT_DUPLICATED, "이미 등록된 공고 가져오기 요청입니다.");
    }
}
