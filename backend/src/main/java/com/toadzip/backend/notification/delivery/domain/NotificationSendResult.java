package com.toadzip.backend.notification.delivery.domain;

import java.time.Instant;

public record NotificationSendResult(Status status, String providerMessageId, String errorCode, Instant retryAfter) {
    public enum Status {
        ACCEPTED, RETRYABLE, INVALID_REGISTRATION, PERMANENT_FAILURE, SKIPPED
    }

    /** 지금은 보낼 수 있는지 알 수 없어 잠시 뒤에 다시 본다. */
    public static NotificationSendResult postponed(String reason) {
        return new NotificationSendResult(Status.RETRYABLE, null, reason, null);
    }

    /** 발송할 수 있는 시간이 지나 더 보내지 않고 끝낸다. */
    public static NotificationSendResult retryWindowExhausted() {
        return new NotificationSendResult(Status.PERMANENT_FAILURE, null, "RETRY_WINDOW_EXHAUSTED", null);
    }
}
