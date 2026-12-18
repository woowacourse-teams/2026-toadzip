package com.toadzip.backend.interest.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class NotificationSettingsConflictException extends BusinessException {

    public NotificationSettingsConflictException() {
        super(InterestErrorCode.NOTIFICATION_SETTINGS_CONFLICT, "회원 또는 알림 설정이 변경되었습니다. 현재 설정을 확인해 주세요.");
    }
}
