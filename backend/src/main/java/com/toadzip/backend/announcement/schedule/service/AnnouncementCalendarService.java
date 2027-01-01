package com.toadzip.backend.announcement.schedule.service;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.exception.AnnouncementCalendarEmptyException;
import com.toadzip.backend.announcement.exception.AnnouncementNotFoundException;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementCalendar;
import com.toadzip.backend.announcement.schedule.domain.CalendarEvent;
import com.toadzip.backend.announcement.schedule.repository.AnnouncementApplicationScheduleRepository;
import com.toadzip.backend.announcement.schedule.repository.AnnouncementScheduleRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 공개한 공고의 남은 일정을 캘린더 파일로 만든다. */
@Service
@RequiredArgsConstructor
public class AnnouncementCalendarService {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final AnnouncementRepository announcements;
    private final AnnouncementScheduleRepository schedules;
    private final AnnouncementApplicationScheduleRepository applications;
    private final Clock clock;

    @Transactional(readOnly = true)
    public CalendarFile calendar(long announcementId) {
        Announcement announcement = announcements.findById(announcementId)
                .filter(found -> !found.isAdminDeleted() && found.isPublished())
                .orElseThrow(AnnouncementNotFoundException::new);
        List<Long> ids = List.of(announcementId);
        Instant now = clock.instant();
        List<CalendarEvent> remaining = AnnouncementCalendar.of(announcement,
                schedules.findAllByAnnouncementIdIn(ids), applications.findAllByAnnouncementIdIn(ids))
                .remaining(LocalDateTime.ofInstant(now, SEOUL));
        if (remaining.isEmpty()) {
            throw new AnnouncementCalendarEmptyException();
        }
        return new CalendarFile("announcement-" + announcementId + ".ics",
                new ICalendarWriter(announcementId, announcement.getName(), now).write(remaining));
    }
}
