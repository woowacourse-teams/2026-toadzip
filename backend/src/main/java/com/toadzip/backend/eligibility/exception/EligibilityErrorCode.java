package com.toadzip.backend.eligibility.exception;

import com.toadzip.backend.global.exception.ErrorCode;
import org.springframework.http.HttpStatus;

public enum EligibilityErrorCode implements ErrorCode {
    BASIC_COMPARISON_INVALID(HttpStatus.BAD_REQUEST),
    BASIC_COMPARISON_CONFLICT(HttpStatus.CONFLICT),
    BASIC_COMPARISON_NOT_FOUND(HttpStatus.NOT_FOUND);

    private final HttpStatus status;

    EligibilityErrorCode(HttpStatus status) {
        this.status = status;
    }

    @Override
    public HttpStatus status() {
        return status;
    }
}
