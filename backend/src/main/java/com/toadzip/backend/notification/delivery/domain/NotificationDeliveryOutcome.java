package com.toadzip.backend.notification.delivery.domain;

import com.toadzip.backend.notification.delivery.domain.NotificationSendResult.Status;
import java.time.Instant;

/** 발송 결과를 기록할 상태. status는 저장할 상태 이름이고, 재시도면 finishedAt이 없다. */
public record NotificationDeliveryOutcome(String status, Instant nextAttemptAt, Instant finishedAt,
        boolean disablesDevice) {

    static NotificationDeliveryOutcome retry(Instant nextAttemptAt) {
        return new NotificationDeliveryOutcome(NotificationDeliveryStatus.RETRY.name(), nextAttemptAt, null, false);
    }

    static NotificationDeliveryOutcome finished(Status result, Instant now) {
        return new NotificationDeliveryOutcome(NotificationDeliveryStatus.finishedBy(result).name(), now, now,
                result == Status.INVALID_REGISTRATION);
    }
}
