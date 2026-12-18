package com.toadzip.backend.housing.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class AdminHousingComplexNotFoundException extends BusinessException {

    public AdminHousingComplexNotFoundException() {
        super(HousingErrorCode.HOUSING_COMPLEX_NOT_FOUND, "단지를 찾을 수 없습니다.");
    }
}
