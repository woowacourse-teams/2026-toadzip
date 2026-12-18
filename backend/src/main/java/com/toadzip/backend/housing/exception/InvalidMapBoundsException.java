package com.toadzip.backend.housing.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class InvalidMapBoundsException extends BusinessException {

    public InvalidMapBoundsException() {
        super(HousingErrorCode.INVALID_MAP_BOUNDS, "지도 범위 좌표가 올바르지 않습니다.");
    }
}
