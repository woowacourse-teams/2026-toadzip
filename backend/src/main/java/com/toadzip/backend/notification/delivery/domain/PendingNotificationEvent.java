package com.toadzip.backend.notification.delivery.domain;

import com.toadzip.backend.notification.domain.NotificationRecipient;
import com.toadzip.backend.notification.domain.ScheduleReminder;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public record PendingNotificationEvent(long id, long announcementId, Instant occurredAt,
        NotificationAudienceSnapshot snapshot, long recipientCursor, Long recipientUpperBound) {

    public boolean isScheduleReminder() {
        return snapshot != null && snapshot.schedule() != null;
    }

    public ScheduleReminder scheduleReminder() {
        return snapshot.schedule();
    }

    /** 수신 대상과 수신자 상한을 아직 정하지 않았으면 이번에 정해야 한다. */
    public boolean needsSnapshot() {
        return snapshot == null || recipientUpperBound == null;
    }

    /** 일정 알림은 단지·지역 대상 없이 공고 제목과 일정만 담는다. 일정 알림이 아니면 비어 있다. */
    public Optional<NotificationAudienceSnapshot> scheduleSnapshot(String title) {
        if (!isScheduleReminder()) {
            return Optional.empty();
        }
        return Optional.of(new NotificationAudienceSnapshot(title, List.of(), List.of(), snapshot.schedule()));
    }

    public PendingNotificationEvent withSnapshot(NotificationAudienceSnapshot targets, long upperBound) {
        return new PendingNotificationEvent(id, announcementId, occurredAt, targets, recipientCursor, upperBound);
    }

    public String title() {
        return snapshot.title();
    }

    public long nextCursor(List<NotificationRecipient> recipients) {
        if (recipients.isEmpty()) {
            return recipientCursor;
        }
        return recipients.getLast().userId();
    }

    /** 단지 연결을 기다리는 동안 발송 창이 닫히면 실패로 끝낸다. */
    public NotificationOutboxStatus awaitingLinksStatus(Instant now) {
        if (new NotificationDeliveryWindow(occurredAt).isOpenAt(now)) {
            return NotificationOutboxStatus.PENDING;
        }
        return NotificationOutboxStatus.FAILED;
    }
}
