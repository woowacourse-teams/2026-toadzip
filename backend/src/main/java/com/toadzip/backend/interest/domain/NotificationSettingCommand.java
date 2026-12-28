package com.toadzip.backend.interest.domain;

import com.toadzip.backend.interest.exception.InvalidNotificationInterestException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

public record NotificationSettingCommand(UUID eventId, long userId, long expectedRevision,
        NotificationEventType eventType, NotificationEventSource source, NotificationTargetType targetType,
        String targetId, String noticeVersion, Boolean eligibleOnly) {

    public NotificationSettingCommand {
        if (eventId == null || userId <= 0 || expectedRevision < 0 || eventType == null || source == null
                || targetType == null || targetId == null || !targetId.matches("[0-9]{1,19}")) {
            throw new InvalidNotificationInterestException();
        }
        if (eventType != NotificationEventType.CONFIRMED && eventType != NotificationEventType.CANCELLED) {
            throw new InvalidNotificationInterestException();
        }
        if (source != NotificationEventSource.SETTING && !source.supports(targetType)) {
            throw new InvalidNotificationInterestException();
        }
        if (eligibleOnly != null && (eventType != NotificationEventType.CONFIRMED
                || targetType != NotificationTargetType.REGION)) {
            throw new InvalidNotificationInterestException();
        }
    }

    /** 내 조건에 맞는 공고만 받겠다고 했는지. 고르지 않은 요청(null)은 켜지 않은 것으로 본다. */
    public boolean wantsEligibleOnly() {
        return Boolean.TRUE.equals(eligibleOnly);
    }

    /** 이미 받고 있는 알림의 받는 범위를 바꾸는 요청인지. 고르지 않은 요청은 지금 범위를 그대로 둔다. */
    public boolean changesEligibleOnly(boolean current) {
        return eligibleOnly != null && eligibleOnly != current;
    }

    public String fingerprint() {
        String content = String.join("|", eventId.toString(), Long.toString(userId),
                Long.toString(expectedRevision), eventType.name(), source.name(), targetType.name(), targetId,
                String.valueOf(noticeVersion));
        if (eligibleOnly != null) {
            content += "|eligibleOnly=" + eligibleOnly;
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("알림 요청 식별자를 생성할 수 없습니다.", exception);
        }
    }
}
