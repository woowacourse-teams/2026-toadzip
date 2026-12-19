package com.toadzip.backend.notification.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.announcement.schedule.domain.ScheduleType;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ScheduleReminderTest {
    private static final Instant DUE_AT = Instant.parse("2026-10-13T00:00:00Z");

    @Test
    void 일정_알림_키는_이미_저장된_이벤트_키와_같다() {
        var bare = new ScheduleReminder(31, ScheduleType.APPLICATION, "접수", LocalDate.parse("2026-10-14"),
                LocalDate.parse("2026-10-14"), null, null, null, null, null, null, ReminderPhase.START_END, DUE_AT);
        var detailed = new ScheduleReminder(32, ScheduleType.CONTRACT, "계약", LocalDate.parse("2026-10-12"),
                LocalDate.parse("2026-10-14"), LocalTime.parse("10:00"), LocalTime.parse("17:30"), "101동 · 1순위",
                "무주택", "https://example.com/notice", 3, ReminderPhase.END, DUE_AT);

        assertThat(bare.key())
                .isEqualTo("SCHEDULE_REMINDER:6c4f694a48c4c5533a679cf06e9c27b1fbe08d2794775f13553670010419405b");
        assertThat(detailed.key())
                .isEqualTo("SCHEDULE_REMINDER:27f88a0210317e449d7ba7e160468d65d310229c2a3085f565b464ae41d52c82");
    }

    @Test
    void 저장된_일정_알림_JSON을_같은_일정으로_읽는다() {
        String stored = """
                {"announcementId":31,"kind":"APPLICATION","name":"접수","startDate":"2026-10-14",
                "endDate":"2026-10-14","startTime":null,"endTime":null,"scope":null,"condition":null,
                "sourceUrl":null,"sourcePage":null,"phase":"START_END","dueAt":"2026-10-13T00:00:00Z"}
                """;

        assertThat(JsonMapper.builder().build().readValue(stored, ScheduleReminder.class))
                .isEqualTo(new ScheduleReminder(31, ScheduleType.APPLICATION, "접수", LocalDate.parse("2026-10-14"),
                        LocalDate.parse("2026-10-14"), null, null, null, null, null, null, ReminderPhase.START_END, DUE_AT));
    }

    @Test
    void 일정_알림을_종류와_단계_이름으로_저장한다() {
        var reminder = new ScheduleReminder(32, ScheduleType.CONTRACT, "계약", LocalDate.parse("2026-10-12"),
                LocalDate.parse("2026-10-14"), null, null, null, null, null, null, ReminderPhase.END, DUE_AT);

        assertThat(JsonMapper.builder().build().writeValueAsString(reminder))
                .contains("\"kind\":\"CONTRACT\"", "\"phase\":\"END\"");
    }

    @Test
    void 단계마다_전날_알림_문구가_다르다() {
        assertThat(reminder(ScheduleType.CONTRACT, ReminderPhase.START).message()).isEqualTo("내일 계약 일정이 시작돼요.");
        assertThat(reminder(ScheduleType.DOCUMENT_SUBMISSION, ReminderPhase.END).message())
                .isEqualTo("내일 서류 제출 기간이 끝나요.");
        assertThat(reminder(ScheduleType.APPLICATION, ReminderPhase.START_END).message())
                .isEqualTo("내일 접수 일정이 있어요. 당일 마감 시간을 확인해 주세요.");
    }

    @Test
    void 당첨자_발표는_단계와_관계없이_발표_예정_문구를_쓴다() {
        assertThat(reminder(ScheduleType.WINNER_ANNOUNCEMENT, ReminderPhase.START).message())
                .isEqualTo("내일 당첨자 발표가 예정되어 있어요.");
    }

    @Test
    void 알림을_지원하지_않는_일정은_문구를_만들지_않는다() {
        assertThatThrownBy(() -> reminder(ScheduleType.MOVE_IN, ReminderPhase.START).message())
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static ScheduleReminder reminder(ScheduleType kind, ReminderPhase phase) {
        return new ScheduleReminder(32, kind, "일정", LocalDate.parse("2026-10-14"), LocalDate.parse("2026-10-14"),
                null, null, null, null, null, null, phase, DUE_AT);
    }
}
