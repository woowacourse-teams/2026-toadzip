package com.toadzip.backend.interest.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class NotificationMemberMissingException extends BusinessException {

    public NotificationMemberMissingException() {
        super(InterestErrorCode.UNAUTHORIZED, "로그인이 필요합니다.");
    }
}
