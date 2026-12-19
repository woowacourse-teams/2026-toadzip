package com.toadzip.backend.notification.delivery.domain;

import com.toadzip.backend.notification.domain.NotificationContent;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

public record ClaimedNotificationDelivery(long id, UUID leaseToken, long notificationId, UUID deviceId,
        long bindingVersion, String fid, long userId, long announcementId, int attempts,
        Instant occurredAt, NotificationAudienceSnapshot snapshot, NotificationContent content, Long groupId,
        List<ClaimedNotificationDelivery> batch) {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    public ClaimedNotificationDelivery {
        batch = List.copyOf(batch);
    }
    public List<ClaimedNotificationDelivery> members() {
        if (batch.isEmpty()) {
            return List.of(this);
        }
        return batch;
    }
    public ClaimedNotificationDelivery claimed(UUID token, long group, List<ClaimedNotificationDelivery> members) {
        return new ClaimedNotificationDelivery(id, token, notificationId, deviceId, bindingVersion, fid, userId,
                announcementId, attempts, occurredAt, snapshot, content, group, members);
    }
    public ClaimedNotificationDelivery withMembers(List<ClaimedNotificationDelivery> members) {
        long group = id;
        if (groupId != null) {
            group = groupId;
        }
        return claimed(leaseToken, group, members);
    }

    /** 묶인 알림의 발송 창 중 가장 먼저 닫히는 시각. 일정 알림은 일정 당일 한국시간 자정을 넘기지 않는다. */
    public Instant expiresAt() {
        Instant expires = members().stream()
                .map(member -> new NotificationDeliveryWindow(member.occurredAt()).closesAt())
                .min(Instant::compareTo).orElseThrow();
        if (content == null || content.schedule() == null) {
            return expires;
        }
        Instant dayEnd = content.schedule().dueAt().atZone(SEOUL).toLocalDate().plusDays(1).atStartOfDay(SEOUL)
                .toInstant();
        if (dayEnd.isBefore(expires)) {
            return dayEnd;
        }
        return expires;
    }

    /** 남은 시간이 1초 미만이면 초 단위 푸시 TTL로 보낼 수 없어 만료로 본다. */
    public boolean isExpiredAt(Instant now) {
        return Duration.between(now, expiresAt()).toSeconds() <= 0;
    }

    public boolean targetsRegion() {
        return content != null && content.targetsRegion();
    }

    public String pushBody() {
        if (content == null) {
            return NotificationContent.defaultPushBody();
        }
        return content.pushBody(members().stream().map(ClaimedNotificationDelivery::announcementId).distinct().count());
    }
}
