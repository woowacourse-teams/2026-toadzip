package com.toadzip.backend.notification.exception;

import com.toadzip.backend.global.exception.BusinessException;
import org.springframework.http.HttpHeaders;

public class InvalidNotificationRequestException extends BusinessException {
    public InvalidNotificationRequestException() {
        super(NotificationErrorCode.INVALID_NOTIFICATION_REQUEST, "알림 요청을 확인해 주세요.");
    }

    @Override
    public HttpHeaders headers() {
        return noStoreHeaders();
    }
}
