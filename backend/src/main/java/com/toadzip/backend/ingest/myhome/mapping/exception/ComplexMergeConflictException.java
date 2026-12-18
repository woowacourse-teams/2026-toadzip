package com.toadzip.backend.ingest.myhome.mapping.exception;

import com.toadzip.backend.global.exception.BusinessException;
import com.toadzip.backend.ingest.exception.IngestErrorCode;

public class ComplexMergeConflictException extends BusinessException {

    public ComplexMergeConflictException(String message) {
        super(IngestErrorCode.COMPLEX_MERGE_CONFLICT, message);
    }
}
