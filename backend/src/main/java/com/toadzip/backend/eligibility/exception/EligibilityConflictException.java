package com.toadzip.backend.eligibility.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class EligibilityConflictException extends BusinessException {
    public EligibilityConflictException() {
        super(EligibilityErrorCode.BASIC_COMPARISON_CONFLICT, "데이터가 변경되었습니다. 최신 정보를 다시 조회해 주세요.");
    }

    protected EligibilityConflictException(String message) {
        super(EligibilityErrorCode.BASIC_COMPARISON_CONFLICT, message);
    }
}
