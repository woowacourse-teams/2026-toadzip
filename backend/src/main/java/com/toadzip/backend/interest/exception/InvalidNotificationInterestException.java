package com.toadzip.backend.interest.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class InvalidNotificationInterestException extends BusinessException {

    public InvalidNotificationInterestException() {
        super(InterestErrorCode.INVALID_NOTIFICATION_INTEREST, "알림 수요 수집 대상이 올바르지 않습니다.");
    }
}
