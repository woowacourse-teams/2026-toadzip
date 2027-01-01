package com.toadzip.backend.interest.dto;

import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import com.toadzip.backend.interest.domain.NotificationTargetType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record MemberNotificationSettingsResponse(String userId, long settingsRevision, List<Target> targets) {
    public record Target(NotificationTargetType targetType, String targetId, String targetName,
                         String noticeVersion, Instant requestedAt, Instant expiresAt,
                         ApplicationStatus status, LocalDate applicationStartDate, LocalDate applicationEndDate,
                         boolean eligibleOnly) {
    }
}
