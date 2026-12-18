package com.toadzip.backend.announcement.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class InvalidAnnouncementPdfException extends BusinessException {

    public InvalidAnnouncementPdfException(String message) {
        super(AnnouncementErrorCode.ANNOUNCEMENT_PDF_INVALID, message);
    }

    public InvalidAnnouncementPdfException(String message, Throwable cause) {
        super(AnnouncementErrorCode.ANNOUNCEMENT_PDF_INVALID, message, cause);
    }
}
