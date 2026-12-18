package com.toadzip.backend.eligibility.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class InvalidEligibilityException extends BusinessException {
    public InvalidEligibilityException(String message) {
        super(EligibilityErrorCode.BASIC_COMPARISON_INVALID, message);
    }
}
