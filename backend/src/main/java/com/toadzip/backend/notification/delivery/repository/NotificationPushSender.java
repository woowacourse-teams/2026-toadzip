package com.toadzip.backend.notification.delivery.repository;

import com.toadzip.backend.notification.delivery.domain.ClaimedNotificationDelivery;
import com.toadzip.backend.notification.delivery.domain.NotificationSendResult;

@FunctionalInterface
public interface NotificationPushSender {
    NotificationSendResult send(ClaimedNotificationDelivery delivery);
}
