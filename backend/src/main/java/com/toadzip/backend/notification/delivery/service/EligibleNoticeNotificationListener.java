package com.toadzip.backend.notification.delivery.service;

import com.toadzip.backend.eligibility.domain.EligibleNoticeDiscovered;
import com.toadzip.backend.notification.delivery.repository.NotificationOutboxRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** 관심 지역에서 새로 지원 가능해진 공고의 알림을 판정을 저장한 트랜잭션에서 함께 쌓는다. 판정이 롤백되면 알림도 남지 않는다. */
@Component
@RequiredArgsConstructor
public class EligibleNoticeNotificationListener {
    private final NotificationOutboxRepository outbox;
    private final EligibleNoticeAudience audience;

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void appendEligibleNotice(EligibleNoticeDiscovered event) {
        var discovery = audience.find(event.userId(), event.rootAnnouncementId(), event.discoveredAt(),
                event.discoveredAt());
        if (discovery.regions().isEmpty()) {
            return;
        }
        outbox.appendEligibleNotice(event);
    }
}
