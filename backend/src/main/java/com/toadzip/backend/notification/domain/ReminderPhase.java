package com.toadzip.backend.notification.domain;

import com.toadzip.backend.announcement.schedule.domain.ScheduleType;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** 일정의 어느 시점을 전날 알리는지. 시작과 끝이 같은 날이면 START_END 하나로 알린다. */
public enum ReminderPhase {
    START("일정이 시작돼요."),
    END("기간이 끝나요."),
    START_END("일정이 있어요. 당일 마감 시간을 확인해 주세요.");

    private final String sentence;

    ReminderPhase(String sentence) {
        this.sentence = sentence;
    }

    /** tomorrow에 시작하거나 끝나는 일정의 알림 단계. 당첨자 발표는 끝을 알리지 않는다. */
    public static List<ReminderPhase> dueOn(ScheduleType kind, LocalDate start, LocalDate end, LocalDate tomorrow) {
        List<ReminderPhase> phases = new ArrayList<>();
        if (start.equals(tomorrow)) {
            phases.add(startPhase(start, end));
        }
        if (kind != ScheduleType.WINNER_ANNOUNCEMENT && !start.equals(end) && end.equals(tomorrow)) {
            phases.add(END);
        }
        return List.copyOf(phases);
    }

    private static ReminderPhase startPhase(LocalDate start, LocalDate end) {
        if (start.equals(end)) {
            return START_END;
        }
        return START;
    }

    String message(String label) {
        return "내일 " + label + " " + sentence;
    }
}
