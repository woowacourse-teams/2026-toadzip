package com.toadzip.backend.announcement.schedule.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementSchedule;
import com.toadzip.backend.announcement.schedule.domain.ScheduleType;
import com.toadzip.backend.announcement.schedule.repository.AnnouncementScheduleRepository;
import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.global.config.TestClock;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/** 로그인하지 않은 사용자가 공고의 남은 일정을 캘린더 파일로 받는다. */
@IntegrationTest
@Transactional
class AnnouncementCalendarIntegrationTest {

    @Autowired private TestClock clock;
    @Autowired private MockMvc mvc;
    @Autowired private AnnouncementRepository announcements;
    @Autowired private AnnouncementScheduleRepository schedules;

    @BeforeEach
    void setClock() {
        clock.fixAt(Instant.parse("2026-12-08T00:00:00Z"));
    }

    @Test
    void 남은_일정만_캘린더_앱이_바로_여는_파일로_준다() throws Exception {
        Announcement announcement = announcement(AnnouncementFixture.announcement().name("행복주택 모집"));
        schedules.save(AnnouncementSchedule.create(announcement, ScheduleType.APPLICATION, "접수",
                LocalDateTime.parse("2026-12-01T10:00"), LocalDateTime.parse("2026-12-03T17:00"), 0));

        byte[] body = calendar(announcement.getId()).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/calendar;charset=UTF-8"))
                .andExpect(header().string("Content-Disposition",
                        "inline; filename=\"announcement-" + announcement.getId() + ".ics\""))
                .andReturn().getResponse().getContentAsByteArray();

        assertThat(new String(body, StandardCharsets.UTF_8))
                .contains("SUMMARY:당첨 발표 · 행복주택 모집\r\n", "DTSTART;VALUE=DATE:20270304\r\n")
                .containsOnlyOnce("BEGIN:VEVENT");
    }

    @Test
    void 일정이_모두_끝났거나_휴지통에_있거나_없는_공고는_찾을_수_없다() throws Exception {
        long ended = announcement(AnnouncementFixture.announcement()).getId();
        long trashed = announcement(AnnouncementFixture.announcement().trashed()).getId();
        clock.fixAt(Instant.parse("2027-03-05T00:00:00Z"));

        calendar(ended).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_CALENDAR_EMPTY"));
        calendar(trashed).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ANNOUNCEMENT_NOT_FOUND"));
        calendar(0).andExpect(status().isNotFound());
    }

    private Announcement announcement(AnnouncementFixture fixture) {
        return announcements.save(fixture.applicationPeriod(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3))
                .winnerAnnouncementDate(LocalDate.of(2027, 3, 4)).build());
    }

    private ResultActions calendar(long announcementId) throws Exception {
        return mvc.perform(get("/api/v1/announcements/{id}/calendar.ics", announcementId));
    }
}
