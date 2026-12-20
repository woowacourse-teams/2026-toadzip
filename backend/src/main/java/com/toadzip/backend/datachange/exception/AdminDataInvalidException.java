package com.toadzip.backend.datachange.exception;

import com.toadzip.backend.global.exception.BusinessException;

/** 관리자가 보낸 값이 도메인 값 규칙을 어겼다. 400 INVALID_REQUEST로 응답하고 메시지는 관리자에게 그대로 보인다. */
public class AdminDataInvalidException extends BusinessException {
    public AdminDataInvalidException(String message) { super(DataChangeErrorCode.INVALID_REQUEST, message); }
}
