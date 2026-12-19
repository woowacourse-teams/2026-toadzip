package com.toadzip.backend.notification.delivery.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.schedule.domain.ScheduleType;
import com.toadzip.backend.notification.domain.NotificationRecipient;
import com.toadzip.backend.notification.domain.ReminderPhase;
import com.toadzip.backend.notification.domain.ScheduleReminder;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class PendingNotificationEventTest {
    private static final Instant OCCURRED_AT = Instant.parse("2026-10-13T00:00:00Z");

    @Test
    void 단지_연결을_기다리는_동안_창이_열려_있으면_대기로_남긴다() {
        assertThat(event(null, null).awaitingLinksStatus(OCCURRED_AT.plusSeconds(86399)))
                .isEqualTo(NotificationOutboxStatus.PENDING);
    }

    @Test
    void 단지_연결을_기다리다_창이_닫히면_실패로_끝낸다() {
        assertThat(event(null, null).awaitingLinksStatus(OCCURRED_AT.plusSeconds(86400)))
                .isEqualTo(NotificationOutboxStatus.FAILED);
    }

    @Test
    void 대상이나_수신자_상한이_없으면_대상을_새로_정한다() {
        var targets = new NotificationAudienceSnapshot("공고", List.of(), List.of());

        assertThat(event(null, 10L).needsSnapshot()).isTrue();
        assertThat(event(targets, null).needsSnapshot()).isTrue();
        assertThat(event(targets, 10L).needsSnapshot()).isFalse();
    }

    @Test
    void 일정_알림은_제목과_일정만_담은_대상을_만든다() {
        var reminder = new ScheduleReminder(1L, ScheduleType.APPLICATION, "청약 접수", LocalDate.of(2026, 10, 14),
                LocalDate.of(2026, 10, 15), null, null, null, null, null, null, ReminderPhase.START, OCCURRED_AT);
        var stored = new NotificationAudienceSnapshot("옛 제목", List.of(), List.of(), reminder);

        assertThat(event(stored, null).scheduleSnapshot("새 제목"))
                .contains(new NotificationAudienceSnapshot("새 제목", List.of(), List.of(), reminder));
    }

    @Test
    void 일정_알림이_아니면_일정_대상을_만들지_않는다() {
        var stored = new NotificationAudienceSnapshot("공고", List.of(), List.of());

        assertThat(event(stored, null).scheduleSnapshot("새 제목")).isEmpty();
        assertThat(event(null, null).scheduleSnapshot("새 제목")).isEmpty();
    }

    @Test
    void 다음_수신자_커서는_마지막_수신자이고_수신자가_없으면_그대로다() {
        var event = event(null, null);

        assertThat(event.nextCursor(List.of(new NotificationRecipient(12L, null), new NotificationRecipient(30L, null))))
                .isEqualTo(30L);
        assertThat(event.nextCursor(List.of())).isEqualTo(7L);
    }

    @Test
    void 페이지를_다_채우지_못하면_완료로_본다() {
        assertThat(NotificationOutboxStatus.afterPage(199, 200)).isEqualTo(NotificationOutboxStatus.COMPLETED);
        assertThat(NotificationOutboxStatus.afterPage(200, 200)).isEqualTo(NotificationOutboxStatus.PENDING);
    }

    private static PendingNotificationEvent event(NotificationAudienceSnapshot snapshot, Long upperBound) {
        return new PendingNotificationEvent(1L, 2L, OCCURRED_AT, snapshot, 7L, upperBound);
    }
}
