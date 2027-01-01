package com.toadzip.backend.announcement.schedule.domain;

/** 사용자가 챙길 일정의 종류. 신청한 사람이 거치는 순서로 둔다. */
public enum CalendarEventKind {
    APPLICATION("접수"),
    DOCUMENT_TARGET_ANNOUNCEMENT(null),
    DOCUMENT_SUBMISSION("서류 제출"),
    WINNER_ANNOUNCEMENT("당첨 발표"),
    CONTRACT("계약"),
    MOVE_IN("입주"),
    OTHER(null);

    private final String label;

    CalendarEventKind(String label) {
        this.label = label;
    }

    /** 서류를 낼 사람의 발표는 기관마다 서류 제출, 당첨자 발표, 기타로 다르게 올려 이름으로 알아본다. */
    static CalendarEventKind of(ScheduleType type, String name) {
        if (name.contains("서류") && name.contains("대상자") && name.contains("발표")) {
            return DOCUMENT_TARGET_ANNOUNCEMENT;
        }
        return switch (type) {
            case APPLICATION -> APPLICATION;
            case DOCUMENT_SUBMISSION -> DOCUMENT_SUBMISSION;
            case WINNER_ANNOUNCEMENT -> WINNER_ANNOUNCEMENT;
            case CONTRACT -> CONTRACT;
            case MOVE_IN -> MOVE_IN;
            case ETC -> OTHER;
        };
    }

    /** 일정이 한 가지일 때 부르는 이름. 원문 이름으로 불러야 하는 종류는 null */
    String label() {
        return label;
    }

    /** 신청해서 당첨을 확인하기까지의 일정인지. 계약과 입주는 당첨된 사람만의 일정이다. */
    boolean isUntilWinner() {
        return compareTo(WINNER_ANNOUNCEMENT) <= 0;
    }
}
