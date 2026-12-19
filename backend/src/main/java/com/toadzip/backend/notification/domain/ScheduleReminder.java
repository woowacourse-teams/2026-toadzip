package com.toadzip.backend.notification.domain;

import com.toadzip.backend.announcement.schedule.domain.ScheduleType;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HexFormat;

public record ScheduleReminder(long announcementId, ScheduleType kind, String name, LocalDate startDate,
        LocalDate endDate, LocalTime startTime, LocalTime endTime, String scope, String condition,
        String sourceUrl, Integer sourcePage, ReminderPhase phase, Instant dueAt) {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    public String key() {
        String value = String.join("|", Long.toString(announcementId), kind.name(), name, startDate.toString(),
                endDate.toString(), String.valueOf(startTime), String.valueOf(endTime), String.valueOf(scope),
                String.valueOf(condition), phase.name(), dueAt.toString());
        try {
            return "SCHEDULE_REMINDER:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("일정 알림 키를 생성하지 못했습니다.", exception);
        }
    }

    /** 알림이 유효한 마지막 순간 바로 다음 시각. 알림 예정일(dueAt) 한국시간 자정부터는 지난 알림이다. */
    public Instant validUntil() {
        return dueAt.atZone(SEOUL).toLocalDate().plusDays(1).atStartOfDay(SEOUL).toInstant();
    }

    public String message() {
        String label = label();
        if (kind == ScheduleType.WINNER_ANNOUNCEMENT) {
            return "내일 당첨자 발표가 예정되어 있어요.";
        }
        return phase.message(label);
    }

    private String label() {
        return switch (kind) {
            case APPLICATION -> "접수";
            case DOCUMENT_SUBMISSION -> "서류 제출";
            case WINNER_ANNOUNCEMENT -> "당첨자 발표";
            case CONTRACT -> "계약";
            default -> throw new IllegalArgumentException("지원하지 않는 알림 일정입니다.");
        };
    }
}
