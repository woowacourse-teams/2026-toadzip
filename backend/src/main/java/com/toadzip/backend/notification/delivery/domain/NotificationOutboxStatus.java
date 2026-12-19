package com.toadzip.backend.notification.delivery.domain;

public enum NotificationOutboxStatus {
    PENDING, COMPLETED, SKIPPED, FAILED;

    /** 한 페이지를 다 채우지 못하면 마지막 수신자까지 만든 것으로 본다. */
    public static NotificationOutboxStatus afterPage(int recipientCount, int pageSize) {
        if (recipientCount < pageSize) {
            return COMPLETED;
        }
        return PENDING;
    }
}
