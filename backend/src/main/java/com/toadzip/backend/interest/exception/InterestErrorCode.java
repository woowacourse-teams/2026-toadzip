package com.toadzip.backend.interest.exception;

import com.toadzip.backend.global.exception.ErrorCode;
import org.springframework.http.HttpStatus;

public enum InterestErrorCode implements ErrorCode {
    BOOKMARK_TARGET_UNAVAILABLE(HttpStatus.NOT_FOUND),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED),
    NOTIFICATION_SETTINGS_CONFLICT(HttpStatus.CONFLICT),
    NOTIFICATION_INTEREST_CONFLICT(HttpStatus.CONFLICT),
    INVALID_NOTIFICATION_INTEREST(HttpStatus.BAD_REQUEST);

    private final HttpStatus status;

    InterestErrorCode(HttpStatus status) {
        this.status = status;
    }

    @Override
    public HttpStatus status() {
        return status;
    }
}
