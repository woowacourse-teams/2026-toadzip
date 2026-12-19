package com.toadzip.backend.announcement.attachment.exception;

import com.toadzip.backend.announcement.exception.AnnouncementErrorCode;
import com.toadzip.backend.global.exception.BusinessException;
import org.springframework.http.HttpHeaders;

public class AttachmentUnavailableException extends BusinessException {

    public enum Reason {
        NOT_FOUND, UNSUPPORTED_SOURCE, NOT_PDF, TOO_LARGE, UPSTREAM_FAILURE, BUSY
    }

    private final Reason reason;

    public AttachmentUnavailableException(Reason reason) {
        super(errorCodeOf(reason), "첨부파일을 불러오지 못했습니다.");
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }

    @Override
    public HttpHeaders headers() {
        return noStoreHeaders();
    }

    private static AnnouncementErrorCode errorCodeOf(Reason reason) {
        return switch (reason) {
            case NOT_FOUND -> AnnouncementErrorCode.ATTACHMENT_NOT_FOUND;
            case UNSUPPORTED_SOURCE -> AnnouncementErrorCode.ATTACHMENT_UNSUPPORTED_SOURCE;
            case NOT_PDF -> AnnouncementErrorCode.ATTACHMENT_NOT_PDF;
            case TOO_LARGE -> AnnouncementErrorCode.ATTACHMENT_TOO_LARGE;
            case UPSTREAM_FAILURE -> AnnouncementErrorCode.ATTACHMENT_UPSTREAM_FAILURE;
            case BUSY -> AnnouncementErrorCode.ATTACHMENT_BUSY;
        };
    }
}
