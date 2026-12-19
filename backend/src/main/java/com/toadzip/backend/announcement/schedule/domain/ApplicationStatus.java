package com.toadzip.backend.announcement.schedule.domain;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Optional;

public enum ApplicationStatus {
    BEFORE_APPLICATION,
    APPLYING,
    CONDITIONAL,
    CLOSED,
    CANCELLED;

    /** 접수가 끝났거나 취소된 상태. */
    public boolean isFinished() {
        return this == CLOSED || this == CANCELLED;
    }

    /** 저장소·SQL이 돌려준 상태 이름의 상태. 이름이 없거나 모르는 값(UNKNOWN 등)이면 비어 있다. */
    public static Optional<ApplicationStatus> find(String name) {
        return Arrays.stream(values()).filter(status -> status.name().equals(name)).findFirst();
    }

    /** 저장소가 돌려준 상태 이름이 끝난 상태인지. 이름이 없거나 모르는 값이면 끝나지 않은 것으로 본다. */
    public static boolean isFinished(String name) {
        return find(name).filter(ApplicationStatus::isFinished).isPresent();
    }

    /** 저장소가 돌려준 상태 이름이 아직 끝나지 않은 알려진 상태(공고중·접수중·조건부)인지. 모르는 값은 열린 것으로 보지 않는다. */
    public static boolean isOpen(String name) {
        return find(name).filter(status -> !status.isFinished()).isPresent();
    }

    /**
     * 화면의 D-day. 접수 시작 전이면 시작일까지, 그 밖에는 확정 마감일까지 남은 날이다. 확정 마감일이 없거나 조건부·마감·취소이면
     * 세지 않아 null이다. 모르는 상태 이름은 접수 중처럼 마감일까지 센다.
     */
    public static Integer dDay(String name, LocalDate today, LocalDate startDate, LocalDate confirmedEndDate) {
        var status = find(name);
        if (confirmedEndDate == null || status.filter(ApplicationStatus::hidesDDay).isPresent()) {
            return null;
        }
        if (status.filter(BEFORE_APPLICATION::equals).isPresent()) {
            return Math.toIntExact(ChronoUnit.DAYS.between(today, startDate));
        }
        return Math.toIntExact(ChronoUnit.DAYS.between(today, confirmedEndDate));
    }

    private boolean hidesDDay() {
        return this == CONDITIONAL || isFinished();
    }
}
