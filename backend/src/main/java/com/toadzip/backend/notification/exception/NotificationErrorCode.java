package com.toadzip.backend.notification.exception;

import com.toadzip.backend.global.exception.ErrorCode;
import org.springframework.http.HttpStatus;

public enum NotificationErrorCode implements ErrorCode {
    NOTIFICATION_DEVICE_CONFLICT(HttpStatus.CONFLICT),
    INVALID_NOTIFICATION_REQUEST(HttpStatus.BAD_REQUEST),
    NOTIFICATION_NOT_FOUND(HttpStatus.NOT_FOUND);

    private final HttpStatus status;

    NotificationErrorCode(HttpStatus status) {
        this.status = status;
    }

    @Override
    public HttpStatus status() {
        return status;
    }
}
