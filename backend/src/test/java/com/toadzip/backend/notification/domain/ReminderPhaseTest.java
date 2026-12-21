package com.toadzip.backend.notification.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.schedule.domain.ScheduleType;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class ReminderPhaseTest {
    private static final LocalDate TOMORROW = LocalDate.parse("2026-10-14");

    @Test
    void 내일_시작하고_끝나는_일정은_하루_일정으로_한번_알린다() {
        assertThat(ReminderPhase.dueOn(ScheduleType.APPLICATION, TOMORROW, TOMORROW, TOMORROW))
                .containsExactly(ReminderPhase.START_END);
    }

    @Test
    void 내일_시작하는_여러날_일정은_시작만_알린다() {
        assertThat(ReminderPhase.dueOn(ScheduleType.APPLICATION, TOMORROW, TOMORROW.plusDays(1), TOMORROW))
                .containsExactly(ReminderPhase.START);
    }

    @Test
    void 내일_끝나는_여러날_일정은_끝만_알린다() {
        assertThat(ReminderPhase.dueOn(ScheduleType.CONTRACT, TOMORROW.minusDays(2), TOMORROW, TOMORROW))
                .containsExactly(ReminderPhase.END);
    }

    @Test
    void 당첨자_발표는_끝나는_날을_알리지_않는다() {
        assertThat(ReminderPhase.dueOn(ScheduleType.WINNER_ANNOUNCEMENT, TOMORROW.minusDays(2), TOMORROW, TOMORROW))
                .isEmpty();
        assertThat(ReminderPhase.dueOn(ScheduleType.WINNER_ANNOUNCEMENT, TOMORROW, TOMORROW, TOMORROW))
                .containsExactly(ReminderPhase.START_END);
    }

    @Test
    void 내일_시작도_끝도_아닌_일정은_알리지_않는다() {
        assertThat(ReminderPhase.dueOn(ScheduleType.CONTRACT, TOMORROW.minusDays(1), TOMORROW.plusDays(1), TOMORROW))
                .isEmpty();
    }
}
