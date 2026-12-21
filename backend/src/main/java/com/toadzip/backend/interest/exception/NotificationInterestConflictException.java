package com.toadzip.backend.interest.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class NotificationInterestConflictException extends BusinessException {

    public NotificationInterestConflictException() {
        super(InterestErrorCode.NOTIFICATION_INTEREST_CONFLICT, "동일한 이벤트 식별자를 다른 알림 요청에 사용할 수 없습니다.");
    }
}
