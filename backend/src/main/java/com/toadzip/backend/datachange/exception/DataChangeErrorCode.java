package com.toadzip.backend.datachange.exception;

import com.toadzip.backend.global.exception.ErrorCode;
import org.springframework.http.HttpStatus;

public enum DataChangeErrorCode implements ErrorCode {
    INVALID_REQUEST(HttpStatus.BAD_REQUEST),
    ADMIN_DATA_CONFLICT(HttpStatus.CONFLICT),
    ADMIN_DATA_STALE(HttpStatus.CONFLICT),
    ADMIN_DATA_TRASHED(HttpStatus.CONFLICT);

    private final HttpStatus status;

    DataChangeErrorCode(HttpStatus status) {
        this.status = status;
    }

    @Override
    public HttpStatus status() {
        return status;
    }
}
