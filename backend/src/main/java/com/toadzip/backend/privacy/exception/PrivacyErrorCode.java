package com.toadzip.backend.privacy.exception;

import com.toadzip.backend.global.exception.ErrorCode;
import org.springframework.http.HttpStatus;

public enum PrivacyErrorCode implements ErrorCode {
    INVALID_PRIVACY_CHOICE(HttpStatus.BAD_REQUEST),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED),
    FORBIDDEN(HttpStatus.FORBIDDEN),
    ANALYTICS_CONSENT_REQUIRED(HttpStatus.FORBIDDEN),
    PRIVACY_NOTICE_NOT_FOUND(HttpStatus.NOT_FOUND),
    PRIVACY_COMMAND_CONFLICT(HttpStatus.CONFLICT),
    PRIVACY_CONTEXT_REQUIRED(HttpStatus.CONFLICT),
    PRIVACY_NOTICE_CHANGED(HttpStatus.CONFLICT),
    PRIVACY_REVISION_CONFLICT(HttpStatus.CONFLICT),
    PRIVACY_SUBJECT_CHANGED(HttpStatus.CONFLICT);

    private final HttpStatus status;

    PrivacyErrorCode(HttpStatus status) {
        this.status = status;
    }

    @Override
    public HttpStatus status() {
        return status;
    }
}
