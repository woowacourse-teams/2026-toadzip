package com.toadzip.backend.notification.delivery.service;

import com.toadzip.backend.notification.delivery.domain.NotificationAudienceSnapshot;
import com.toadzip.backend.notification.delivery.domain.NotificationOutboxStatus;
import com.toadzip.backend.notification.delivery.domain.PendingNotificationEvent;
import com.toadzip.backend.notification.delivery.repository.NotificationAudienceRepository;
import com.toadzip.backend.notification.delivery.repository.NotificationDeliveryRepository;
import com.toadzip.backend.notification.delivery.repository.NotificationOutboxRepository;
import com.toadzip.backend.notification.delivery.repository.NotificationScheduleRepository;
import com.toadzip.backend.notification.domain.NotificationRecipient;
import com.toadzip.backend.notification.repository.UserNotificationRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class NotificationMaterializationService {
    private final NotificationOutboxRepository outbox;
    private final NotificationAudienceRepository audience;
    private final UserNotificationRepository notifications;
    private final NotificationDeliveryRepository deliveries;
    private final NotificationScheduleRepository schedules;

    @Transactional
    public int materializeNextPage(Instant now, int pageSize) {
        if (pageSize < 1 || pageSize > 200) {
            throw new IllegalArgumentException("알림 생성 페이지 크기는 1~200입니다.");
        }
        Optional<PendingNotificationEvent> claimed = outbox.claimNext(now);
        if (claimed.isEmpty()) {
            return 0;
        }
        return materialize(claimed.get(), now, pageSize);
    }

    private int materialize(PendingNotificationEvent event, Instant now, int pageSize) {
        if (event.isScheduleReminder() && !schedules.isCurrent(event.scheduleReminder(), now)) {
            outbox.skip(event.id());
            return 0;
        }
        Optional<String> title = audience.visibleTitle(event.announcementId(), event.snapshot());
        if (title.isEmpty()) {
            outbox.skip(event.id());
            return 0;
        }
        Optional<PendingNotificationEvent> targeted = withTargets(event, title.get(), now);
        if (targeted.isEmpty()) {
            outbox.awaitLinks(event, now);
            return 0;
        }
        return materializeRecipients(targeted.get(), now, pageSize);
    }

    private Optional<PendingNotificationEvent> withTargets(PendingNotificationEvent event, String title, Instant now) {
        if (!event.needsSnapshot()) {
            return Optional.of(event);
        }
        NotificationAudienceSnapshot snapshot = event.scheduleSnapshot(title)
                .orElseGet(() -> audience.snapshot(event.announcementId(), title));
        if (snapshot.hasNoTarget()) {
            return Optional.empty();
        }
        long upper = audience.upperUserId();
        outbox.saveSnapshot(event.id(), snapshot, upper, now);
        return Optional.of(event.withSnapshot(snapshot, upper));
    }

    private int materializeRecipients(PendingNotificationEvent event, Instant now, int pageSize) {
        List<NotificationRecipient> recipients = audience.findRecipients(event.snapshot(), event.occurredAt(),
                event.recipientCursor(), event.recipientUpperBound(), pageSize, now);
        List<Long> created = notifications.insertAllIfAbsent(event.id(), event.announcementId(), event.title(),
                recipients, now);
        deliveries.enqueueForCurrentDevices(created, now);
        outbox.advance(event.id(), event.nextCursor(recipients),
                NotificationOutboxStatus.afterPage(recipients.size(), pageSize));
        return recipients.size();
    }
}
