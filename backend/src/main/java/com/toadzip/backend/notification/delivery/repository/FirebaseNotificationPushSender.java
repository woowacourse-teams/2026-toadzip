package com.toadzip.backend.notification.delivery.repository;

import com.google.api.core.ApiFuture;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingException;
import com.google.firebase.messaging.Message;
import com.google.firebase.messaging.Notification;
import com.google.firebase.messaging.WebpushConfig;
import com.google.firebase.messaging.WebpushFcmOptions;
import com.google.firebase.messaging.WebpushNotification;
import com.toadzip.backend.notification.delivery.domain.ClaimedNotificationDelivery;
import com.toadzip.backend.notification.delivery.domain.NotificationDeliveryWindow;
import com.toadzip.backend.notification.delivery.domain.NotificationSendResult.Status;
import com.toadzip.backend.notification.delivery.domain.NotificationSendResult;
import java.net.URI;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class FirebaseNotificationPushSender implements NotificationPushSender {
    private final FirebaseMessaging messaging;
    private final String notificationLink;
    private final String icon;
    private final String badge;
    private final Clock clock;
    private final Duration deadline;

    public FirebaseNotificationPushSender(FirebaseMessaging messaging, String origin, Clock clock, Duration deadline) {
        this.messaging = messaging;
        this.notificationLink = notificationLink(origin);
        this.icon = URI.create(notificationLink).resolve("/brand/favicon-mark.png").toString();
        this.badge = URI.create(notificationLink).resolve("/brand/notification-badge.svg").toString();
        this.clock = clock;
        if (deadline.isNegative() || deadline.isZero() || deadline.compareTo(Duration.ofSeconds(30)) > 0) {
            throw new IllegalArgumentException("FCM 호출 제한시간은 30초 이하여야 합니다.");
        }
        this.deadline = deadline;
    }

    @Override
    public NotificationSendResult send(ClaimedNotificationDelivery delivery) {
        Instant expires = delivery.members().stream()
                .map(member -> new NotificationDeliveryWindow(member.occurredAt()).closesAt())
                .min(Instant::compareTo).orElseThrow();
        if (delivery.content() != null && delivery.content().schedule() != null) {
            var dayEnd = delivery.content().schedule().dueAt().atZone(ZoneId.of("Asia/Seoul"))
                    .toLocalDate().plusDays(1).atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant();
            if (dayEnd.isBefore(expires)) {
                expires = dayEnd;
            }
        }
        long ttl = Duration.between(clock.instant(), expires).toSeconds();
        if (ttl <= 0) {
            return new NotificationSendResult(Status.PERMANENT_FAILURE, null, "RETRY_WINDOW_EXHAUSTED", null);
        }
        ApiFuture<String> pending = messaging.sendAsync(message(delivery, Math.min(ttl, 86400)));
        try {
            return new NotificationSendResult(Status.ACCEPTED,
                    pending.get(deadline.toMillis(), TimeUnit.MILLISECONDS), null, null);
        } catch (TimeoutException exception) {
            pending.cancel(true);
            return new NotificationSendResult(Status.RETRYABLE, null, "TIMEOUT", null);
        } catch (InterruptedException exception) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            return new NotificationSendResult(Status.RETRYABLE, null, "INTERRUPTED", null);
        } catch (ExecutionException exception) {
            if (exception.getCause() instanceof FirebaseMessagingException firebase) {
                return failure(firebase);
            }
            return new NotificationSendResult(Status.RETRYABLE, null, "TRANSPORT_ERROR", null);
        }
    }

    private Message message(ClaimedNotificationDelivery delivery, long ttl) {
        return Message.builder().setFid(delivery.fid())
                .setNotification(Notification.builder().setTitle("복덕방")
                        .setBody(body(delivery)).build())
                .putData("notificationId", Long.toString(delivery.notificationId()))
                .setWebpushConfig(WebpushConfig.builder().putHeader("TTL", Long.toString(ttl))
                        .setNotification(WebpushNotification.builder()
                                .setIcon(icon).setBadge(badge)
                                .setTag(tag(delivery)).build())
                        .setFcmOptions(WebpushFcmOptions.withLink(notificationLink)).build()).build();
    }

    private String tag(ClaimedNotificationDelivery delivery) {
        if (delivery.groupId() != null) {
            return "notification-group-" + delivery.groupId();
        }
        return "notification-" + delivery.notificationId();
    }

    private String body(ClaimedNotificationDelivery delivery) {
        var content = delivery.content();
        String message = "관심 단지에 새 공고가 올라왔어요.";
        if (content != null) {
            message = content.message();
            if (content.targetType().equals("REGION")) {
                long count = delivery.members().stream().map(ClaimedNotificationDelivery::announcementId).distinct().count();
                message = content.targetName() + "에 새 공고가 올라왔어요.";
                if (count > 1) {
                    message = content.targetName() + "에 새 공고 " + count + "개가 올라왔어요.";
                }
            }
        }
        return message + " 알림 보관함에서 확인해 주세요.";
    }

    private NotificationSendResult failure(FirebaseMessagingException exception) {
        if (exception.getMessagingErrorCode() == null) {
            String code = "TRANSPORT_ERROR";
            if (exception.getErrorCode() != null) {
                code = exception.getErrorCode().name();
            }
            if (List.of("UNAUTHENTICATED", "PERMISSION_DENIED", "INVALID_ARGUMENT", "FAILED_PRECONDITION")
                    .contains(code)) {
                return new NotificationSendResult(Status.PERMANENT_FAILURE, null, code, null);
            }
            return new NotificationSendResult(Status.RETRYABLE, null, code, retryAfter(exception));
        }
        Status status = switch (exception.getMessagingErrorCode()) {
            case UNREGISTERED -> Status.INVALID_REGISTRATION;
            case INTERNAL, QUOTA_EXCEEDED, UNAVAILABLE -> Status.RETRYABLE;
            case INVALID_ARGUMENT, SENDER_ID_MISMATCH, THIRD_PARTY_AUTH_ERROR -> Status.PERMANENT_FAILURE;
        };
        return new NotificationSendResult(status, null, exception.getMessagingErrorCode().name(), retryAfter(exception));
    }

    private Instant retryAfter(FirebaseMessagingException exception) {
        if (exception.getHttpResponse() == null) {
            return null;
        }
        Object value = exception.getHttpResponse().getHeaders().entrySet().stream()
                .filter(entry -> entry.getKey().equalsIgnoreCase("Retry-After")).map(Map.Entry::getValue)
                .findFirst().orElse(null);
        if (value instanceof List<?> values && !values.isEmpty()) {
            value = values.getFirst();
        }
        if (value == null) {
            return null;
        }
        String header = value.toString().trim();
        try {
            return clock.instant().plusSeconds(Math.min(86400, Math.max(0, Long.parseLong(header))));
        } catch (NumberFormatException exceptionIgnored) {
            try {
                return ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            } catch (DateTimeException invalidDate) {
                return null;
            }
        }
    }

    private static String notificationLink(String origin) {
        if (origin == null || origin.isBlank()) {
            throw new IllegalArgumentException("FCM 클릭 링크의 HTTPS origin이 필요합니다.");
        }
        URI uri = URI.create(origin);
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                || uri.getQuery() != null || uri.getFragment() != null
                || !(uri.getPath().isEmpty() || "/".equals(uri.getPath()))) {
            throw new IllegalArgumentException("FCM 클릭 링크는 경로 없는 HTTPS origin이어야 합니다.");
        }
        return uri.resolve("/notifications").toString();
    }
}
