package com.toadzip.backend.notification.delivery.service;

import com.toadzip.backend.notification.delivery.domain.PendingNotificationEvent;

/** 이벤트 하나로 알림을 만들지 못했다. 어느 이벤트인지 알려 그 이벤트만 미루게 한다. */
public class NotificationMaterializationFailure extends RuntimeException {

    private final transient PendingNotificationEvent event;

    NotificationMaterializationFailure(PendingNotificationEvent event, RuntimeException cause) {
        super("알림을 만들지 못했습니다. eventId=" + event.id(), cause);
        this.event = event;
    }

    public PendingNotificationEvent event() {
        return event;
    }
}
