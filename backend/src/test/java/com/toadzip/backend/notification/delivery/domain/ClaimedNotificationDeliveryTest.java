package com.toadzip.backend.notification.delivery.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.schedule.domain.ScheduleType;
import com.toadzip.backend.notification.domain.NotificationContent;
import com.toadzip.backend.notification.domain.ReminderPhase;
import com.toadzip.backend.notification.domain.ScheduleReminder;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ClaimedNotificationDeliveryTest {
    private final Instant now = Instant.parse("2026-10-13T00:00:00Z");

    @Test
    void 묶인_알림은_가장_먼저_닫히는_발송_창에서_만료된다() {
        var first = delivery(1, now.minusSeconds(3600), null);
        var earlier = delivery(2, now.minusSeconds(7200), null);

        var grouped = first.withMembers(List.of(first, earlier));

        assertThat(grouped.expiresAt()).isEqualTo(Instant.parse("2026-10-13T22:00:00Z"));
    }

    @Test
    void 일정_알림은_일정_당일_한국시간_자정이_먼저_오면_자정에_만료된다() {
        var reminder = delivery(1, now, NotificationContent.reminder(reminder(Instant.parse("2026-10-13T00:00:00Z"))));

        assertThat(reminder.expiresAt()).isEqualTo(Instant.parse("2026-10-13T15:00:00Z"));
    }

    @Test
    void 일정_알림도_발송_창이_먼저_닫히면_창에서_만료된다() {
        var reminder = delivery(1, now.minusSeconds(20 * 3600),
                NotificationContent.reminder(reminder(Instant.parse("2026-10-13T00:00:00Z"))));

        assertThat(reminder.expiresAt()).isEqualTo(Instant.parse("2026-10-13T04:00:00Z"));
    }

    @Test
    void 만료_시각이_지났거나_1초도_남지_않으면_만료로_본다() {
        var delivery = delivery(1, now.minusSeconds(24 * 3600), null);

        assertThat(delivery.isExpiredAt(now)).isTrue();
        assertThat(delivery.isExpiredAt(now.plusSeconds(60))).isTrue();
        assertThat(delivery.isExpiredAt(now.minusMillis(500))).isTrue();
        assertThat(delivery.isExpiredAt(now.minusSeconds(1))).isFalse();
    }

    private ClaimedNotificationDelivery delivery(long id, Instant occurredAt, NotificationContent content) {
        return new ClaimedNotificationDelivery(id, UUID.randomUUID(), 100 + id, UUID.randomUUID(), 1,
                "test-installation", 10, 20, 1, occurredAt, null, content, null, List.of());
    }

    private ScheduleReminder reminder(Instant dueAt) {
        return new ScheduleReminder(20, ScheduleType.CONTRACT, "계약", LocalDate.parse("2026-10-14"),
                LocalDate.parse("2026-10-14"), null, null, null, null,
                "https://example.com/notice", null, ReminderPhase.START_END, dueAt);
    }
}
