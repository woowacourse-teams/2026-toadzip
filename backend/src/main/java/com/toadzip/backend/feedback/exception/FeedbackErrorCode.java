package com.toadzip.backend.feedback.exception;

import com.toadzip.backend.global.exception.ErrorCode;
import org.springframework.http.HttpStatus;

public enum FeedbackErrorCode implements ErrorCode {
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST);

    private final HttpStatus status;

    FeedbackErrorCode(HttpStatus status) {
        this.status = status;
    }

    @Override
    public HttpStatus status() {
        return status;
    }
}
