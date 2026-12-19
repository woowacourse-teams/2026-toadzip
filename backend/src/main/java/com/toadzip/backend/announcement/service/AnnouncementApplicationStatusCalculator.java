package com.toadzip.backend.announcement.service;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementApplicationSchedule;
import com.toadzip.backend.announcement.schedule.domain.ApplicationScheduleState;
import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
final class AnnouncementApplicationStatusCalculator {

    ApplicationStatus calculateApplicationStatus(Announcement announcement,
            List<AnnouncementApplicationSchedule> schedules, LocalDate today) {
        if (!announcement.isApplicationScheduleReviewed()
                || announcement.getStatus() == AnnouncementPublicationType.CANCELLATION) {
            return calculateApplicationStatus(announcement, today);
        }
        if (schedules.stream().anyMatch(schedule -> schedule.includes(today)
                && schedule.getState() == ApplicationScheduleState.CONFIRMED)) {
            return ApplicationStatus.APPLYING;
        }
        if (schedules.stream().anyMatch(schedule -> schedule.includes(today))) {
            return ApplicationStatus.CONDITIONAL;
        }
        if (schedules.stream().anyMatch(schedule -> schedule.getStartDate().isAfter(today))) {
            return ApplicationStatus.BEFORE_APPLICATION;
        }
        return ApplicationStatus.CLOSED;
    }

    Integer calculateDDay(Announcement announcement, List<AnnouncementApplicationSchedule> schedules, LocalDate today) {
        if (!announcement.isApplicationScheduleReviewed()) {
            return calculateDDay(announcement, today);
        }
        if (announcement.getStatus() == AnnouncementPublicationType.CANCELLATION
                || calculateApplicationStatus(announcement, schedules, today) == ApplicationStatus.CONDITIONAL) {
            return null;
        }
        if (calculateApplicationStatus(announcement, schedules, today) == ApplicationStatus.BEFORE_APPLICATION) {
            return schedules.stream().filter(schedule -> schedule.getStartDate().isAfter(today))
                    .min(Comparator.comparing(AnnouncementApplicationSchedule::getStartDate)
                            .thenComparing(schedule -> schedule.getState() != ApplicationScheduleState.CONFIRMED)
                            .thenComparing(AnnouncementApplicationSchedule::getEndDate))
                    .filter(schedule -> schedule.getState() == ApplicationScheduleState.CONFIRMED)
                    .map(schedule -> Math.toIntExact(ChronoUnit.DAYS.between(today, schedule.getStartDate())))
                    .orElse(null);
        }
        return schedules.stream().filter(schedule -> schedule.getState() == ApplicationScheduleState.CONFIRMED)
                .filter(schedule -> schedule.includes(today))
                .map(AnnouncementApplicationSchedule::getEndDate).min(LocalDate::compareTo)
                .map(end -> Math.toIntExact(ChronoUnit.DAYS.between(today, end))).orElse(null);
    }

    Optional<AnnouncementApplicationSchedule> displaySchedule(List<AnnouncementApplicationSchedule> schedules,
            LocalDate today) {
        Optional<AnnouncementApplicationSchedule> current = schedules.stream().filter(schedule -> schedule.includes(today))
                .min(Comparator.comparing((AnnouncementApplicationSchedule schedule) ->
                                schedule.getState() != ApplicationScheduleState.CONFIRMED)
                        .thenComparing(AnnouncementApplicationSchedule::getEndDate)
                        .thenComparing(AnnouncementApplicationSchedule::getStartDate));
        if (current.isPresent()) {
            return current;
        }
        Optional<AnnouncementApplicationSchedule> future = schedules.stream()
                .filter(schedule -> schedule.getStartDate().isAfter(today))
                .min(Comparator.comparing(AnnouncementApplicationSchedule::getStartDate)
                        .thenComparing(schedule -> schedule.getState() != ApplicationScheduleState.CONFIRMED)
                        .thenComparing(AnnouncementApplicationSchedule::getEndDate));
        if (future.isPresent()) {
            return future;
        }
        return schedules.stream().max(Comparator.comparing(AnnouncementApplicationSchedule::getEndDate)
                .thenComparing(AnnouncementApplicationSchedule::getStartDate));
    }

    ApplicationStatus calculateApplicationStatus(Announcement announcement, LocalDate today) {
        if (announcement.getStatus() == AnnouncementPublicationType.CANCELLATION) {
            return ApplicationStatus.CANCELLED;
        }
        if (today.isBefore(announcement.getApplicationStartDate())) {
            return ApplicationStatus.BEFORE_APPLICATION;
        }
        if (!today.isAfter(announcement.getApplicationEndDate())) {
            return ApplicationStatus.APPLYING;
        }
        return ApplicationStatus.CLOSED;
    }

    Integer calculateDDay(Announcement announcement, LocalDate today) {
        if (announcement.getStatus() == AnnouncementPublicationType.CANCELLATION) {
            return null;
        }
        if (today.isAfter(announcement.getApplicationEndDate())) {
            return null;
        }
        if (today.isBefore(announcement.getApplicationStartDate())) {
            return Math.toIntExact(ChronoUnit.DAYS.between(today, announcement.getApplicationStartDate()));
        }
        return Math.toIntExact(ChronoUnit.DAYS.between(today, announcement.getApplicationEndDate()));
    }
}
