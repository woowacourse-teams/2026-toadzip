package com.toadzip.backend.region.exception;

import com.toadzip.backend.global.exception.ErrorCode;
import org.springframework.http.HttpStatus;

public enum RegionErrorCode implements ErrorCode {
    INVALID_REGION_CODE(HttpStatus.BAD_REQUEST);

    private final HttpStatus status;

    RegionErrorCode(HttpStatus status) {
        this.status = status;
    }

    @Override
    public HttpStatus status() {
        return status;
    }
}
