package com.toadzip.backend.notification.device.exception;

import com.toadzip.backend.global.exception.BusinessException;
import com.toadzip.backend.notification.exception.NotificationErrorCode;
import org.springframework.http.HttpHeaders;

public class NotificationDeviceConflictException extends BusinessException {
    public NotificationDeviceConflictException() {
        super(NotificationErrorCode.NOTIFICATION_DEVICE_CONFLICT, "기기 또는 계정 상태가 변경되었습니다. 다시 확인해 주세요.");
    }

    @Override
    public HttpHeaders headers() {
        return noStoreHeaders();
    }
}
