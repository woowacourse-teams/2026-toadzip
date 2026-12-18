package com.toadzip.backend.datachange.exception;

import com.toadzip.backend.global.exception.BusinessException;
import com.toadzip.backend.global.exception.ErrorCode;

public class AdminDataConflictException extends BusinessException {
    public AdminDataConflictException(String message) { this(DataChangeErrorCode.ADMIN_DATA_CONFLICT, message); }

    protected AdminDataConflictException(ErrorCode errorCode, String message) { super(errorCode, message); }
}
