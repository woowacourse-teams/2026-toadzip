package com.toadzip.backend.search.exception;

import com.toadzip.backend.global.exception.ErrorCode;
import org.springframework.http.HttpStatus;

public enum SearchErrorCode implements ErrorCode {
    LOCATION_SEARCH_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE),
    INVALID_SEARCH_REQUEST(HttpStatus.BAD_REQUEST);

    private final HttpStatus status;

    SearchErrorCode(HttpStatus status) {
        this.status = status;
    }

    @Override
    public HttpStatus status() {
        return status;
    }
}
