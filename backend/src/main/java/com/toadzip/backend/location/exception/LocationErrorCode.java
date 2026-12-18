package com.toadzip.backend.location.exception;

import com.toadzip.backend.global.exception.ErrorCode;
import org.springframework.http.HttpStatus;

public enum LocationErrorCode implements ErrorCode {
    ADDRESS_LOOKUP_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE),
    INVALID_ADDRESS_KEYWORD(HttpStatus.BAD_REQUEST);

    private final HttpStatus status;

    LocationErrorCode(HttpStatus status) {
        this.status = status;
    }

    @Override
    public HttpStatus status() {
        return status;
    }
}
