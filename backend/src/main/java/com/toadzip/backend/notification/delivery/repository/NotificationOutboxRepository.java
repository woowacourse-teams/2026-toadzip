package com.toadzip.backend.notification.delivery.repository;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.eligibility.domain.EligibleNoticeDiscovered;
import com.toadzip.backend.notification.delivery.configuration.NotificationProperties;
import com.toadzip.backend.notification.delivery.domain.NewAnnouncementNotificationPolicy;
import com.toadzip.backend.notification.delivery.domain.NotificationAudienceSnapshot;
import com.toadzip.backend.notification.delivery.domain.NotificationOutboxStatus;
import com.toadzip.backend.notification.delivery.domain.PendingNotificationEvent;
import com.toadzip.backend.notification.domain.ScheduleReminder;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Repository
@RequiredArgsConstructor
public class NotificationOutboxRepository {
    private static final int EVENT_KEY_BATCH_SIZE = 500;
    private final JdbcTemplate jdbc;
    private final NotificationProperties properties;
    private final Clock clock;
    private final ObjectMapper json;
    private final NewAnnouncementNotificationPolicy policy = new NewAnnouncementNotificationPolicy();

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean appendNewAnnouncement(Announcement announcement) {
        // 미확정 공고로 쌓으면 발송 때 건너뛰고, 같은 이벤트 키 때문에 공개된 뒤에도 다시 쌓이지 않는다.
        if (!announcement.isPublished() || !properties.publisherEnabled() || !policy.isCandidate(announcement.getCreatedAt(),
                announcement.getPostedDate(), announcement.getStatus(), properties.activationAt())) {
            return false;
        }
        return appendNewAnnouncement(announcement.getId(), announcement.getSourceAnnouncementIdentifier(), clock.instant());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean appendNewAnnouncement(long announcementId, String sourceIdentifier, Instant occurredAt) {
        return jdbc.update("""
                INSERT INTO notification_outbox_events
                    (event_key, announcement_id, source_identifier, occurred_at, status, attempts,
                     next_attempt_at, recipient_cursor)
                VALUES (?, ?, ?, ?, 'PENDING', 0, ?, 0)
                ON CONFLICT (event_key) DO NOTHING
                """, "ANNOUNCEMENT_CREATED:" + sourceIdentifier, announcementId, sourceIdentifier,
                Timestamp.from(occurredAt), Timestamp.from(occurredAt)) == 1;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean appendSchedule(ScheduleReminder reminder, NotificationAudienceSnapshot snapshot) {
        return jdbc.update("""
                INSERT INTO notification_outbox_events(event_key,announcement_id,source_identifier,occurred_at,
                    status,attempts,next_attempt_at,recipient_cursor,target_snapshot)
                VALUES(?,?,?,?,'PENDING',0,?,0,?) ON CONFLICT(event_key) DO NOTHING
                """, reminder.key(), reminder.announcementId(), "schedule:" + reminder.announcementId(),
                Timestamp.from(reminder.dueAt()), Timestamp.from(reminder.dueAt()), json.writeValueAsString(snapshot)) == 1;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean appendEligibleNotice(EligibleNoticeDiscovered event) {
        if (!properties.publisherEnabled() || event.discoveredAt().isBefore(properties.activationAt())) {
            return false;
        }
        return jdbc.update("""
                INSERT INTO notification_outbox_events(event_key,announcement_id,source_identifier,occurred_at,
                    status,attempts,next_attempt_at,recipient_cursor,target_snapshot,recipient_user_id)
                VALUES(?,?,?,?,'PENDING',0,?,0,?,?) ON CONFLICT(event_key) DO NOTHING
                """, "ELIGIBLE_DISCOVERY:" + event.discoveryId(), event.announcementId(),
                "eligible:" + event.announcementId(), Timestamp.from(event.discoveredAt()),
                Timestamp.from(event.discoveredAt()),
                json.writeValueAsString(NotificationAudienceSnapshot.eligibleNotice(event.rootAnnouncementId())),
                event.userId()) == 1;
    }

    public Set<String> existingEventKeys(List<String> eventKeys) {
        Set<String> existing = new HashSet<>();
        for (int offset = 0; offset < eventKeys.size(); offset += EVENT_KEY_BATCH_SIZE) {
            var batch = eventKeys.subList(offset, Math.min(offset + EVENT_KEY_BATCH_SIZE, eventKeys.size()));
            String placeholders = String.join(",", Collections.nCopies(batch.size(), "?"));
            existing.addAll(jdbc.queryForList(
                    "SELECT event_key FROM notification_outbox_events WHERE event_key IN (" + placeholders + ")",
                    String.class, batch.toArray()));
        }
        return existing;
    }

    public Optional<PendingNotificationEvent> claimNext(Instant now) {
        return jdbc.query("""
                SELECT * FROM notification_outbox_events WHERE status='PENDING' AND next_attempt_at<=?
                ORDER BY next_attempt_at,id LIMIT 1 FOR UPDATE SKIP LOCKED
                """, (row, number) -> new PendingNotificationEvent(row.getLong("id"), row.getLong("announcement_id"),
                row.getTimestamp("occurred_at").toInstant(), decodeSnapshot(row.getString("target_snapshot")),
                row.getLong("recipient_cursor"), row.getObject("recipient_upper_bound", Long.class),
                row.getObject("recipient_user_id", Long.class)),
                Timestamp.from(now)).stream().findFirst();
    }

    public NotificationAudienceSnapshot decodeSnapshot(String value) {
        if (value == null) {
            return null;
        }
        return json.readValue(value, NotificationAudienceSnapshot.class);
    }

    public void saveSnapshot(long eventId, NotificationAudienceSnapshot snapshot, long upper, Instant now) {
        jdbc.update("""
                UPDATE notification_outbox_events SET target_snapshot=?,snapshot_at=?,recipient_upper_bound=? WHERE id=?
                """, json.writeValueAsString(snapshot), Timestamp.from(now), upper, eventId);
    }

    public void advance(long eventId, long cursor, NotificationOutboxStatus status) {
        jdbc.update("UPDATE notification_outbox_events SET recipient_cursor=?,status=?,last_error_code=NULL WHERE id=?",
                cursor, status.name(), eventId);
    }

    public void skip(long eventId) {
        jdbc.update("UPDATE notification_outbox_events SET status='SKIPPED',last_error_code='TARGET_UNAVAILABLE' WHERE id=?",
                eventId);
    }

    /** 아직 보낼 수 없는 이유를 남기고 1분 뒤에 다시 본다. */
    public void postpone(PendingNotificationEvent event, String reason, Instant now) {
        jdbc.update("""
                UPDATE notification_outbox_events SET status=?,next_attempt_at=?,attempts=attempts+1,
                    last_error_code=? WHERE id=?
                """, event.postponedStatus(now).name(), Timestamp.from(now.plusSeconds(60)), reason, event.id());
    }
}
