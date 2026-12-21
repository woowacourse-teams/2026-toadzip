package com.toadzip.backend.writeownership.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class WriteOwnershipUnavailableException extends BusinessException {

    public WriteOwnershipUnavailableException(String message) {
        super(WriteOwnershipErrorCode.INGEST_ALREADY_RUNNING, message);
    }
}
