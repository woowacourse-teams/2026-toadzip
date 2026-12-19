package com.toadzip.backend.notification.delivery.service;

import com.toadzip.backend.announcement.domain.AnnouncementPublished;
import com.toadzip.backend.notification.delivery.repository.NotificationOutboxRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** 공개된 공고의 새 공고 알림을 공개한 트랜잭션이 커밋되기 직전에 같은 트랜잭션으로 쌓는다. 공개가 롤백되면 알림도 남지 않는다. */
@Component
@RequiredArgsConstructor
public class NewAnnouncementNotificationListener {
    private final NotificationOutboxRepository outbox;

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void appendNewAnnouncement(AnnouncementPublished event) {
        outbox.appendNewAnnouncement(event.announcement());
    }
}
