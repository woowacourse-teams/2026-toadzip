package com.toadzip.backend.ingest.exception;

import com.toadzip.backend.global.exception.ErrorCode;
import org.springframework.http.HttpStatus;

public enum IngestErrorCode implements ErrorCode {
    INVALID_INGEST_REQUEST(HttpStatus.BAD_REQUEST),
    INGEST_OPERATION_RETIRED(HttpStatus.GONE),
    DATA_PIPELINE_EXECUTION_NOT_FOUND(HttpStatus.NOT_FOUND),
    LH_ANNOUNCEMENT_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE),
    INGEST_SERVICE_KEY_MISSING(HttpStatus.SERVICE_UNAVAILABLE),
    INGEST_FAILURE_REVIEW_NOT_FOUND(HttpStatus.NOT_FOUND),
    COMPLEX_MERGE_CONFLICT(HttpStatus.CONFLICT);

    private final HttpStatus status;

    IngestErrorCode(HttpStatus status) {
        this.status = status;
    }

    @Override
    public HttpStatus status() {
        return status;
    }
}
