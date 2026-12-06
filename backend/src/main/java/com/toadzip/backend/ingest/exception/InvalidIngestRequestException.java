package com.toadzip.backend.ingest.exception;

public class InvalidIngestRequestException extends RuntimeException {

    public InvalidIngestRequestException(String message) {
        super(message);
    }

    public InvalidIngestRequestException(String message, Throwable cause) {
        super(message, cause);
    }
}
