package com.toadzip.backend.announcement.exception;

import com.toadzip.backend.global.exception.ErrorCode;
import org.springframework.http.HttpStatus;

public enum AnnouncementErrorCode implements ErrorCode {
    INVALID_REQUEST(HttpStatus.BAD_REQUEST),
    INVALID_CURSOR(HttpStatus.BAD_REQUEST),
    ANNOUNCEMENT_NOT_FOUND(HttpStatus.NOT_FOUND),
    ANNOUNCEMENT_CALENDAR_EMPTY(HttpStatus.NOT_FOUND),
    ANNOUNCEMENT_IMPORT_INVALID(HttpStatus.BAD_REQUEST),
    ANNOUNCEMENT_IMPORT_DUPLICATED(HttpStatus.CONFLICT),
    ANNOUNCEMENT_PDF_INVALID(HttpStatus.BAD_REQUEST),
    ANNOUNCEMENT_PDF_EXTRACTION_IN_PROGRESS(HttpStatus.CONFLICT),
    /** 화면은 이 코드를 받으면 이유를 보이고 신청자격 없이 공개할지 묻는다. */
    ANNOUNCEMENT_ELIGIBILITY_UNAVAILABLE(HttpStatus.CONFLICT),
    ANNOUNCEMENT_PDF_EXTRACTION_JOB_NOT_FOUND(HttpStatus.NOT_FOUND),
    ANNOUNCEMENT_CORRECTION_DRAFT_CONFLICT(HttpStatus.CONFLICT),
    ANNOUNCEMENT_CORRECTION_DRAFT_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE),
    ATTACHMENT_NOT_FOUND(HttpStatus.NOT_FOUND),
    ATTACHMENT_UNSUPPORTED_SOURCE(HttpStatus.UNPROCESSABLE_CONTENT),
    ATTACHMENT_NOT_PDF(HttpStatus.UNPROCESSABLE_CONTENT),
    ATTACHMENT_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE),
    ATTACHMENT_BUSY(HttpStatus.SERVICE_UNAVAILABLE),
    ATTACHMENT_UPSTREAM_FAILURE(HttpStatus.BAD_GATEWAY);

    private final HttpStatus status;

    AnnouncementErrorCode(HttpStatus status) {
        this.status = status;
    }

    @Override
    public HttpStatus status() {
        return status;
    }
}
