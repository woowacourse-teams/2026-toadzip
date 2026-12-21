package com.toadzip.backend.streetview.exception;

import com.toadzip.backend.global.exception.ErrorCode;
import org.springframework.http.HttpStatus;

public enum StreetViewErrorCode implements ErrorCode {
    STREET_VIEW_POLICY_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE),
    STREET_VIEW_EVENT_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS),
    STREET_VIEW_EVENT_PAYLOAD_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE),
    STREET_VIEW_EVENT_COLLECTION_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE),
    STREET_VIEW_EVENT_ATTEMPT_CONFLICT(HttpStatus.CONFLICT),
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST);

    private final HttpStatus status;

    StreetViewErrorCode(HttpStatus status) {
        this.status = status;
    }

    @Override
    public HttpStatus status() {
        return status;
    }
}
