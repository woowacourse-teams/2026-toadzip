package com.toadzip.backend.notification.delivery.domain;

import com.toadzip.backend.notification.delivery.domain.NotificationSendResult.Status;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

public class NotificationRetryPolicy {
    public Instant nextAttemptAt(Instant now, int attempts, Instant retryAfter, Duration jitter) {
        long delay = Math.min(3600, 60L << Math.min(6, Math.max(0, attempts - 1)));
        long jitterSeconds = Math.max(0, jitter.toSeconds());
        Instant next = now.plusSeconds(Math.min(3600, delay + Math.min(60, jitterSeconds)));
        if (retryAfter != null && retryAfter.isAfter(next)) {
            return retryAfter;
        }
        return next;
    }

    public boolean isExhausted(int attempts, Instant occurredAt, Instant now) {
        return attempts >= 8 || !new NotificationDeliveryWindow(occurredAt).isOpenAt(now);
    }

    public NotificationDeliveryOutcome outcome(int attempts, Instant occurredAt, NotificationSendResult result,
            Instant now, Duration jitter) {
        Optional<Instant> retryAt = retryAt(attempts, occurredAt, result, now, jitter);
        if (retryAt.isPresent()) {
            return NotificationDeliveryOutcome.retry(retryAt.get());
        }
        return NotificationDeliveryOutcome.finished(result.status(), now);
    }

    private Optional<Instant> retryAt(int attempts, Instant occurredAt, NotificationSendResult result, Instant now,
            Duration jitter) {
        if (result.status() != Status.RETRYABLE || isExhausted(attempts, occurredAt, now)) {
            return Optional.empty();
        }
        Instant candidate = nextAttemptAt(now, attempts, result.retryAfter(), jitter);
        return Optional.of(candidate).filter(new NotificationDeliveryWindow(occurredAt)::isOpenAt);
    }
}
