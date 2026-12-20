package com.toadzip.backend.announcement.schedule.domain;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.Set;

/**
 * 공고 목록·상세와 단지 화면(목록·지도·상세)에 보이는 공고 D-day. 접수 상태와 날짜는 조회 SQL이 계산한 값이다. 접수 시작 전이면
 * 시작일까지, 그 밖에는 확정 마감일까지 남은 날이다. 확정 마감일이 없거나 조건부·마감·취소이면 세지 않아 null이다. 상태를 모르면(null)
 * 접수 중처럼 마감일까지 센다.
 */
public final class AnnouncementDDay {

    private static final Set<ApplicationStatus> UNCOUNTED =
            EnumSet.of(ApplicationStatus.CONDITIONAL, ApplicationStatus.CLOSED, ApplicationStatus.CANCELLED);

    private AnnouncementDDay() {
    }

    public static Integer of(ApplicationStatus status, LocalDate today, LocalDate startDate,
            LocalDate confirmedEndDate) {
        if (confirmedEndDate == null || UNCOUNTED.contains(status)) {
            return null;
        }
        if (status == ApplicationStatus.BEFORE_APPLICATION) {
            return Math.toIntExact(ChronoUnit.DAYS.between(today, startDate));
        }
        return Math.toIntExact(ChronoUnit.DAYS.between(today, confirmedEndDate));
    }
}
