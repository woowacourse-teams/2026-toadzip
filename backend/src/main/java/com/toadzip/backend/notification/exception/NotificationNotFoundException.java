package com.toadzip.backend.notification.exception;

import com.toadzip.backend.global.exception.BusinessException;
import org.springframework.http.HttpHeaders;

public class NotificationNotFoundException extends BusinessException {
    public NotificationNotFoundException() {
        super(NotificationErrorCode.NOTIFICATION_NOT_FOUND, "알림을 찾을 수 없습니다.");
    }

    @Override
    public HttpHeaders headers() {
        return noStoreHeaders();
    }
}
