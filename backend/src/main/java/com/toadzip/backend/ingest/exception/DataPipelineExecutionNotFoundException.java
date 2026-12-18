package com.toadzip.backend.ingest.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class DataPipelineExecutionNotFoundException extends BusinessException {

    public DataPipelineExecutionNotFoundException(String message) {
        super(IngestErrorCode.DATA_PIPELINE_EXECUTION_NOT_FOUND, message);
    }
}
