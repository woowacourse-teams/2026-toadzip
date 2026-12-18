package com.toadzip.backend.housing.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class InvalidComplexCursorException extends BusinessException {

    public InvalidComplexCursorException() {
        super(HousingErrorCode.INVALID_CURSOR, "단지 조회 커서가 올바르지 않습니다.");
    }
}
