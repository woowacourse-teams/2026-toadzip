package com.toadzip.backend.housing.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class InvalidComplexRequestException extends BusinessException {

    public InvalidComplexRequestException() {
        super(HousingErrorCode.INVALID_REQUEST, "단지 조회 요청값이 올바르지 않습니다.");
    }
}
