package com.toadzip.backend.announcement.schedule.domain;

import java.time.LocalDate;

/**
 * 오늘 기준 공고의 접수 상태, D-Day와 목록에 보일 접수 기간. 접수 상태와 보일 기간은 저장하지 않고 조회 SQL
 * ({@code ApplicationScheduleSql})이 계산하며, 이 값은 그 결과로 만든다. D-Day는 {@link AnnouncementDDay}로 센다.
 */
public record ApplicationProgress(ApplicationStatus status, Integer dDay, LocalDate startDate, LocalDate endDate) {

    /** 조회 SQL이 낸 상태와 보일 기간, 확정 마감일로 만든다. 상태가 null이면 그대로 null이고 D-Day는 같은 규칙으로 센다. */
    public static ApplicationProgress of(ApplicationStatus status, LocalDate startDate, LocalDate endDate,
            LocalDate confirmedEndDate, LocalDate today) {
        return new ApplicationProgress(status, AnnouncementDDay.of(status, today, startDate, confirmedEndDate),
                startDate, endDate);
    }
}
