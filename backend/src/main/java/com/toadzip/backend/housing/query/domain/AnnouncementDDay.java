package com.toadzip.backend.housing.query.domain;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Set;

/**
 * 단지 화면(목록·지도·상세)에 보이는 공고 D-day. 상태 이름은 조회 SQL이 계산한 공고 접수 상태 이름이다. 접수 시작 전이면
 * 시작일까지, 그 밖에는 확정 마감일까지 남은 날이다. 확정 마감일이 없거나 조건부·마감·취소이면 세지 않아 null이다. 모르는 상태
 * 이름은 접수 중처럼 마감일까지 센다. 상태 이름이 공고 접수 상태와 어긋나지 않는지는 테스트가 지킨다.
 */
public final class AnnouncementDDay {

    private static final String BEFORE_APPLICATION = "BEFORE_APPLICATION";
    private static final Set<String> UNCOUNTED = Set.of("CONDITIONAL", "CLOSED", "CANCELLED");

    private AnnouncementDDay() {
    }

    public static Integer of(String status, LocalDate today, LocalDate startDate, LocalDate confirmedEndDate) {
        if (confirmedEndDate == null || status != null && UNCOUNTED.contains(status)) {
            return null;
        }
        if (BEFORE_APPLICATION.equals(status)) {
            return Math.toIntExact(ChronoUnit.DAYS.between(today, startDate));
        }
        return Math.toIntExact(ChronoUnit.DAYS.between(today, confirmedEndDate));
    }
}
