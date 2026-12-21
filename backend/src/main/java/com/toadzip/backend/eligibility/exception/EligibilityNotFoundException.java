package com.toadzip.backend.eligibility.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class EligibilityNotFoundException extends BusinessException {
    public EligibilityNotFoundException() {
        super(EligibilityErrorCode.BASIC_COMPARISON_NOT_FOUND, "요청한 기본 비교 데이터를 찾을 수 없습니다.");
    }
}
