package com.toadzip.backend.announcement.schedule.domain;

import com.toadzip.backend.announcement.domain.Announcement;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 오늘 기준 공고의 접수 상태, D-Day와 목록에 보일 접수 기간. 접수 상태는 저장하지 않고 조회 때 계산하며, 조회 SQL
 * ({@code ApplicationScheduleSql})의 상태와 같은 답을 내야 한다.
 *
 * <p>접수 일정을 확인한 공고는 오늘 보일 접수 일정 하나(오늘 걸린 일정, 다음 일정, 마지막으로 끝난 일정 순)를 고르고 상태·D-Day·표시 기간을
 * 모두 그 일정에서 정한다. D-Day는 확정 일정에만 있다. 확인하지 않은 공고는 공고의 접수 기간으로 정한다. 취소공고는 어느 쪽이든 취소
 * 상태이고 D-Day가 없다.
 */
public record ApplicationProgress(ApplicationStatus status, Integer dDay, LocalDate startDate, LocalDate endDate) {

    private static final Comparator<AnnouncementApplicationSchedule> CONFIRMED_FIRST =
            Comparator.comparing(schedule -> !schedule.isConfirmed());
    private static final Comparator<AnnouncementApplicationSchedule> CURRENT_ORDER = CONFIRMED_FIRST
            .thenComparing(AnnouncementApplicationSchedule::getEndDate)
            .thenComparing(AnnouncementApplicationSchedule::getStartDate);
    private static final Comparator<AnnouncementApplicationSchedule> NEXT_ORDER =
            Comparator.comparing(AnnouncementApplicationSchedule::getStartDate)
                    .thenComparing(CONFIRMED_FIRST)
                    .thenComparing(AnnouncementApplicationSchedule::getEndDate);
    private static final Comparator<AnnouncementApplicationSchedule> LAST_ORDER =
            Comparator.comparing(AnnouncementApplicationSchedule::getEndDate)
                    .thenComparing(AnnouncementApplicationSchedule::getStartDate);

    /** schedules는 이 공고의 접수 일정이다. */
    public static ApplicationProgress of(Announcement announcement, List<AnnouncementApplicationSchedule> schedules,
            LocalDate today) {
        if (announcement.isApplicationScheduleReviewed()) {
            return ofShown(announcement.isCancelled(), shownSchedule(schedules, today), today);
        }
        return ofPeriod(announcement, today);
    }

    private static ApplicationProgress ofPeriod(Announcement announcement, LocalDate today) {
        LocalDate start = announcement.getApplicationStartDate();
        LocalDate end = announcement.getApplicationEndDate();
        if (announcement.isCancelled()) {
            return new ApplicationProgress(ApplicationStatus.CANCELLED, null, start, end);
        }
        if (today.isBefore(start)) {
            return new ApplicationProgress(ApplicationStatus.BEFORE_APPLICATION, daysBetween(today, start), start, end);
        }
        if (!today.isAfter(end)) {
            return new ApplicationProgress(ApplicationStatus.APPLYING, daysBetween(today, end), start, end);
        }
        return new ApplicationProgress(ApplicationStatus.CLOSED, null, start, end);
    }

    private static Optional<AnnouncementApplicationSchedule> shownSchedule(
            List<AnnouncementApplicationSchedule> schedules, LocalDate today) {
        return schedules.stream().filter(schedule -> schedule.includes(today)).min(CURRENT_ORDER)
                .or(() -> schedules.stream().filter(schedule -> schedule.startsAfter(today)).min(NEXT_ORDER))
                .or(() -> schedules.stream().max(LAST_ORDER));
    }

    private static ApplicationProgress ofShown(boolean cancelled, Optional<AnnouncementApplicationSchedule> shown,
            LocalDate today) {
        if (cancelled) {
            return new ApplicationProgress(ApplicationStatus.CANCELLED, null,
                    shown.map(AnnouncementApplicationSchedule::getStartDate).orElse(null),
                    shown.map(AnnouncementApplicationSchedule::getEndDate).orElse(null));
        }
        return shown.map(schedule -> ofSchedule(schedule, today))
                .orElseGet(() -> new ApplicationProgress(ApplicationStatus.CLOSED, null, null, null));
    }

    private static ApplicationProgress ofSchedule(AnnouncementApplicationSchedule schedule, LocalDate today) {
        LocalDate start = schedule.getStartDate();
        LocalDate end = schedule.getEndDate();
        if (schedule.includes(today) && schedule.isConfirmed()) {
            return new ApplicationProgress(ApplicationStatus.APPLYING, daysBetween(today, end), start, end);
        }
        if (schedule.includes(today)) {
            return new ApplicationProgress(ApplicationStatus.CONDITIONAL, null, start, end);
        }
        if (schedule.startsAfter(today) && schedule.isConfirmed()) {
            return new ApplicationProgress(ApplicationStatus.BEFORE_APPLICATION, daysBetween(today, start), start, end);
        }
        if (schedule.startsAfter(today)) {
            return new ApplicationProgress(ApplicationStatus.BEFORE_APPLICATION, null, start, end);
        }
        return new ApplicationProgress(ApplicationStatus.CLOSED, null, start, end);
    }

    private static int daysBetween(LocalDate today, LocalDate date) {
        return Math.toIntExact(ChronoUnit.DAYS.between(today, date));
    }
}
