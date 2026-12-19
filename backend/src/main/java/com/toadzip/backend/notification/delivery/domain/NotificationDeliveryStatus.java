package com.toadzip.backend.notification.delivery.domain;

import com.toadzip.backend.notification.delivery.domain.NotificationSendResult.Status;

public enum NotificationDeliveryStatus {
    PENDING, SENDING, RETRY, SENT, SKIPPED, FAILED;

    static NotificationDeliveryStatus finishedBy(Status result) {
        return switch (result) {
            case ACCEPTED -> SENT;
            case SKIPPED, INVALID_REGISTRATION -> SKIPPED;
            case RETRYABLE, PERMANENT_FAILURE -> FAILED;
        };
    }
}
