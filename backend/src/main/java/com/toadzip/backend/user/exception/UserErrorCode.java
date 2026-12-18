package com.toadzip.backend.user.exception;

import com.toadzip.backend.global.exception.ErrorCode;
import org.springframework.http.HttpStatus;

public enum UserErrorCode implements ErrorCode {
    USER_NOT_FOUND(HttpStatus.NOT_FOUND),
    SELF_ADMIN_REVOKE(HttpStatus.CONFLICT),
    ACCESS_DENIED(HttpStatus.FORBIDDEN);

    private final HttpStatus status;

    UserErrorCode(HttpStatus status) {
        this.status = status;
    }

    @Override
    public HttpStatus status() {
        return status;
    }
}
