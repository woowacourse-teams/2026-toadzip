package com.toadzip.backend.notification.delivery.service;

import com.toadzip.backend.eligibility.domain.RegionalDiscovery;
import com.toadzip.backend.notification.delivery.domain.ClaimedNotificationDelivery;
import com.toadzip.backend.notification.delivery.domain.NotificationRetryPolicy;
import com.toadzip.backend.notification.delivery.domain.NotificationSendResult.Status;
import com.toadzip.backend.notification.delivery.domain.NotificationSendResult;
import com.toadzip.backend.notification.delivery.repository.NotificationAudienceRepository;
import com.toadzip.backend.notification.delivery.repository.NotificationDeliveryRepository;
import com.toadzip.backend.notification.delivery.repository.NotificationPushSender;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Slf4j
public class NotificationDeliveryService {
    private final NotificationDeliveryRepository deliveries;
    private final NotificationAudienceRepository audience;
    private final EligibleNoticeAudience eligibleAudience;
    private final NotificationPushSender sender;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final NotificationRetryPolicy retry = new NotificationRetryPolicy();

    public NotificationDeliveryService(NotificationDeliveryRepository deliveries,
            NotificationAudienceRepository audience, EligibleNoticeAudience eligibleAudience,
            NotificationPushSender sender, PlatformTransactionManager manager, Clock clock) {
        this.deliveries = deliveries;
        this.audience = audience;
        this.eligibleAudience = eligibleAudience;
        this.sender = sender;
        this.transactions = new TransactionTemplate(manager);
        this.clock = clock;
    }

    public int deliverAvailable(int limit) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("FCM 발송을 DB 트랜잭션 내부에서 실행할 수 없습니다.");
        }
        if (limit < 1 || limit > 20) {
            throw new IllegalArgumentException("발송 작업 수는 1~20입니다.");
        }
        int count = 0;
        while (count < limit) {
            var claimed = transactions.execute(status -> deliveries.claimNext(clock.instant(), Duration.ofSeconds(120)));
            if (claimed.isEmpty()) {
                return count;
            }
            deliver(claimed.get());
            count++;
        }
        return count;
    }

    private void deliver(ClaimedNotificationDelivery delivery) {
        var valid = transactions.execute(status -> {
            var members = new ArrayList<ClaimedNotificationDelivery>();
            for (var member : delivery.members()) {
                var skipped = validate(member);
                if (skipped != null) {
                    record(List.of(member), skipped);
                    continue;
                }
                members.add(member);
            }
            return members;
        });
        if (valid.isEmpty()) {
            return;
        }
        NotificationSendResult result = sender.send(valid.getFirst().withMembers(valid));
        try {
            transactions.executeWithoutResult(status -> record(valid, result));
        } catch (RuntimeException exception) {
            log.error("notification_result_not_recorded deliveryId={} providerStatus={}", delivery.id(), result.status());
            throw exception;
        }
    }

    /** 결과마다 기록할 상태를 정책으로 정한다. 함께 보낸 묶음은 재시도 지터 하나를 같이 쓴다. */
    private void record(List<ClaimedNotificationDelivery> members, NotificationSendResult result) {
        Instant now = clock.instant();
        Duration jitter = Duration.ofSeconds(ThreadLocalRandom.current().nextLong(16));
        for (var member : members) {
            deliveries.record(member, result, retry.outcome(member.attempts(), member.occurredAt(), result, now, jitter));
        }
    }

    private NotificationSendResult validate(ClaimedNotificationDelivery delivery) {
        var now = clock.instant();
        if (retry.isExhausted(delivery.attempts() - 1, delivery.occurredAt(), now)) {
            return NotificationSendResult.retryWindowExhausted();
        }
        if (!deliveries.hasCurrentBinding(delivery, now) || audience.visibleTitle(delivery.announcementId(), delivery.snapshot()).isEmpty()
                || delivery.snapshot() == null) {
            return audienceChanged();
        }
        if (delivery.snapshot().eligibleNoticeId() != null) {
            return validateEligible(delivery, now);
        }
        if (!audience.isSubscribed(delivery.userId(), delivery.snapshot(), delivery.content(), delivery.occurredAt(),
                now)) {
            return audienceChanged();
        }
        return null;
    }

    private NotificationSendResult validateEligible(ClaimedNotificationDelivery delivery, Instant now) {
        var discovery = eligibleAudience.find(delivery.userId(), delivery.snapshot().eligibleNoticeId(),
                delivery.occurredAt(), now);
        if (discovery.state() == RegionalDiscovery.State.RECHECKING) {
            return NotificationSendResult.postponed("ELIGIBILITY_RECHECKING");
        }
        if (!discovery.regions().contains(delivery.content().targetId())) {
            return audienceChanged();
        }
        return null;
    }

    private static NotificationSendResult audienceChanged() {
        return new NotificationSendResult(Status.SKIPPED, null, "AUDIENCE_OR_DEVICE_CHANGED", null);
    }
}
