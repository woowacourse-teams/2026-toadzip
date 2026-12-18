package com.toadzip.backend.housing.exception;

import com.toadzip.backend.global.exception.ErrorCode;
import org.springframework.http.HttpStatus;

public enum HousingErrorCode implements ErrorCode {
    INVALID_MAP_BOUNDS(HttpStatus.BAD_REQUEST),
    INVALID_CURSOR(HttpStatus.BAD_REQUEST),
    INVALID_REQUEST(HttpStatus.BAD_REQUEST),
    COMPLEX_NOT_FOUND(HttpStatus.NOT_FOUND),
    HOUSING_COMPLEX_NOT_FOUND(HttpStatus.NOT_FOUND);

    private final HttpStatus status;

    HousingErrorCode(HttpStatus status) {
        this.status = status;
    }

    @Override
    public HttpStatus status() {
        return status;
    }
}
