package com.toadzip.backend.notification.delivery.domain;

import java.time.Duration;
import java.time.Instant;

/** 사건이 일어난 뒤 알림을 보낼 수 있는 24시간 창. 닫히는 시각부터는 창 밖이다. */
public record NotificationDeliveryWindow(Instant occurredAt) {
    private static final Duration LENGTH = Duration.ofHours(24);

    public Instant closesAt() {
        return occurredAt.plus(LENGTH);
    }

    public boolean isOpenAt(Instant moment) {
        return moment.isBefore(closesAt());
    }
}
