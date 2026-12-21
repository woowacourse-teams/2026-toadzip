package com.toadzip.backend.region.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class InvalidRegionCodeException extends BusinessException {

    public InvalidRegionCodeException() {
        super(RegionErrorCode.INVALID_REGION_CODE, "지역 코드를 확인해 주세요.");
    }
}
