package com.toadzip.backend.housing.query.domain;

import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/**
 * 단지 화면(목록·지도·상세)에 보이는 공고 D-day. 상태 이름은 조회 SQL이 계산한 공고 접수 상태 이름이다. 접수 시작 전이면
 * 시작일까지, 그 밖에는 확정 마감일까지 남은 날이다. 확정 마감일이 없거나 조건부·마감·취소이면 세지 않아 null이다. 모르는 상태
 * 이름은 접수 중처럼 마감일까지 센다.
 */
public final class AnnouncementDDay {

    private static final Set<ApplicationStatus> UNCOUNTED =
            EnumSet.of(ApplicationStatus.CONDITIONAL, ApplicationStatus.CLOSED, ApplicationStatus.CANCELLED);

    private AnnouncementDDay() {
    }

    public static Integer of(String status, LocalDate today, LocalDate startDate, LocalDate confirmedEndDate) {
        Optional<ApplicationStatus> known = ApplicationStatus.find(status);
        if (confirmedEndDate == null || known.filter(UNCOUNTED::contains).isPresent()) {
            return null;
        }
        if (known.filter(ApplicationStatus.BEFORE_APPLICATION::equals).isPresent()) {
            return Math.toIntExact(ChronoUnit.DAYS.between(today, startDate));
        }
        return Math.toIntExact(ChronoUnit.DAYS.between(today, confirmedEndDate));
    }
}
