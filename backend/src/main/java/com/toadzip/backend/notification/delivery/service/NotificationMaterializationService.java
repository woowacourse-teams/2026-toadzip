package com.toadzip.backend.notification.delivery.service;

import com.toadzip.backend.eligibility.domain.RegionalDiscovery;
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
import java.util.OptionalInt;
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
    private final EligibleNoticeAudience eligibleAudience;

    /**
     * 만든 알림 수. 처리한 이벤트에서 알릴 회원이 없으면 0이고, 처리할 이벤트가 없으면 비어 있다.
     *
     * @throws NotificationMaterializationFailure 이벤트 하나를 처리하지 못했다. 되돌린 뒤 {@link #postponeFailed}로 미룬다.
     */
    @Transactional
    public OptionalInt materializeNextPage(Instant now, int pageSize) {
        if (pageSize < 1 || pageSize > 200) {
            throw new IllegalArgumentException("알림 생성 페이지 크기는 1~200입니다.");
        }
        Optional<PendingNotificationEvent> claimed = outbox.claimNext(now);
        if (claimed.isEmpty()) {
            return OptionalInt.empty();
        }
        try {
            return OptionalInt.of(materialize(claimed.get(), now, pageSize));
        }
        catch (RuntimeException exception) {
            throw new NotificationMaterializationFailure(claimed.get(), exception);
        }
    }

    /** 처리하지 못한 이벤트를 미뤄 뒤에 쌓인 이벤트가 막히지 않게 한다. */
    @Transactional
    public void postponeFailed(PendingNotificationEvent event, Instant now) {
        outbox.postpone(event, "MATERIALIZATION_FAILED", now);
    }

    private int materialize(PendingNotificationEvent event, Instant now, int pageSize) {
        if (event.isScheduleReminder() && !schedules.isCurrent(event.scheduleReminder(), now)) {
            outbox.skip(event.id());
            return 0;
        }
        if (event.isEligibleNotice()) {
            return materializeEligible(event, now);
        }
        Optional<String> title = audience.visibleTitle(event.announcementId(), event.snapshot());
        if (title.isEmpty()) {
            outbox.skip(event.id());
            return 0;
        }
        Optional<PendingNotificationEvent> targeted = withTargets(event, title.get(), now);
        if (targeted.isEmpty()) {
            outbox.postpone(event, "COMPLEX_LINK_PENDING", now);
            return 0;
        }
        return materializeRecipients(targeted.get(), now, pageSize);
    }

    /** 쌓인 뒤에 정정됐으면 다시 판정한 최신 정정본으로 알린다. */
    private int materializeEligible(PendingNotificationEvent event, Instant now) {
        var discovery = eligibleAudience.find(event.recipientUserId(), event.snapshot().eligibleNoticeId(),
                event.occurredAt(), now);
        if (discovery.state() == RegionalDiscovery.State.RECHECKING) {
            outbox.postpone(event, "ELIGIBILITY_RECHECKING", now);
            return 0;
        }
        Optional<String> title = audience.visibleTitle(discovery.announcementId(), event.snapshot());
        if (title.isEmpty() || discovery.regions().isEmpty()) {
            outbox.skip(event.id());
            return 0;
        }
        var recipient = new NotificationRecipient(event.recipientUserId(),
                audience.eligibleContent(discovery.regions().getFirst()));
        List<Long> created = notifications.insertAllIfAbsent(event.id(), discovery.announcementId(), title.get(),
                List.of(recipient), now);
        deliveries.enqueueForCurrentDevices(created, now);
        outbox.advance(event.id(), event.recipientUserId(), NotificationOutboxStatus.COMPLETED);
        return 1;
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
