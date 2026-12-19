package com.toadzip.backend.notification.delivery.domain;

import java.time.Instant;

public record NotificationSendResult(Status status, String providerMessageId, String errorCode, Instant retryAfter) {
    public enum Status {
        ACCEPTED, RETRYABLE, INVALID_REGISTRATION, PERMANENT_FAILURE, SKIPPED
    }

    /** 발송할 수 있는 시간이 지나 더 보내지 않고 끝낸다. */
    public static NotificationSendResult retryWindowExhausted() {
        return new NotificationSendResult(Status.PERMANENT_FAILURE, null, "RETRY_WINDOW_EXHAUSTED", null);
    }
}
