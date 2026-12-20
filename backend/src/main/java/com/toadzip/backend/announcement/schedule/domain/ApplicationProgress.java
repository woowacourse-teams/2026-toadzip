package com.toadzip.backend.announcement.schedule.domain;

import java.time.LocalDate;

/**
 * 오늘 기준 공고의 접수 상태, D-Day와 목록에 보일 접수 기간. 접수 상태와 보일 기간은 저장하지 않고 조회 SQL
 * ({@code ApplicationScheduleSql})이 계산하며, 이 값은 그 결과로 만든다. D-Day는 {@link AnnouncementDDay}로 센다.
 */
public record ApplicationProgress(ApplicationStatus status, Integer dDay, LocalDate startDate, LocalDate endDate) {

    /**
     * 조회 SQL이 낸 상태와 보일 기간, 확정 마감일로 만든다. 조회 SQL이 상태를 내지 못한 공고(접수 기간이 비어 있는 일정 미확인 공고)는
     * 상태를 모르므로 D-Day도 없다.
     */
    public static ApplicationProgress of(ApplicationStatus status, LocalDate startDate, LocalDate endDate,
            LocalDate confirmedEndDate, LocalDate today) {
        if (status == null) {
            return new ApplicationProgress(null, null, startDate, endDate);
        }
        return new ApplicationProgress(status, AnnouncementDDay.of(status, today, startDate, confirmedEndDate),
                startDate, endDate);
    }
}
