package com.toadzip.backend.ingest.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class InvalidIngestRequestException extends BusinessException {

    public InvalidIngestRequestException(String message) {
        super(IngestErrorCode.INVALID_INGEST_REQUEST, message);
    }

    public InvalidIngestRequestException(String message, Throwable cause) {
        super(IngestErrorCode.INVALID_INGEST_REQUEST, message, cause);
    }
}
