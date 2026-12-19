package com.toadzip.backend.correction.extraction.exception;

import com.toadzip.backend.announcement.exception.AnnouncementErrorCode;
import com.toadzip.backend.global.exception.BusinessException;

public class InvalidAnnouncementPdfException extends BusinessException {

    public InvalidAnnouncementPdfException(String message) {
        super(AnnouncementErrorCode.ANNOUNCEMENT_PDF_INVALID, message);
    }

    public InvalidAnnouncementPdfException(String message, Throwable cause) {
        super(AnnouncementErrorCode.ANNOUNCEMENT_PDF_INVALID, message, cause);
    }
}
