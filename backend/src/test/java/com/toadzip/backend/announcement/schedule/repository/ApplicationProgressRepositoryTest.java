package com.toadzip.backend.announcement.schedule.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementSchedule;
import com.toadzip.backend.announcement.schedule.domain.ApplicationProgress;
import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import com.toadzip.backend.announcement.schedule.domain.ScheduleType;
import com.toadzip.backend.global.config.JpaSliceTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

/** 마감 시각은 DB의 현재 시각과 견주므로, 하루의 첫 1분과 마지막 1분을 지난 시각과 남은 시각으로 쓴다. */
@Transactional
@JpaSliceTest
@Import(ApplicationProgressRepository.class)
class ApplicationProgressRepositoryTest {

    private static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Seoul"));
    private static final LocalTime PASSED = LocalTime.of(0, 1);
    private static final LocalTime REMAINING = LocalTime.of(23, 59);

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private ApplicationProgressRepository repository;

    @Test
    void 마지막_날_마감_시각이_지나면_접수가_끝난_것으로_읽는다() {
        Announcement passed = lastDayAnnouncement(PASSED);
        Announcement remaining = lastDayAnnouncement(REMAINING);

        assertThat(progress(passed, TODAY).status()).isEqualTo(ApplicationStatus.CLOSED);
        assertThat(progress(remaining, TODAY).status()).isEqualTo(ApplicationStatus.APPLYING);
    }

    @Test
    void 시각을_모르거나_아직_남은_접수_일정이_있으면_끝난_것으로_읽지_않는다() {
        Announcement withoutTime = lastDayAnnouncement(LocalTime.MIDNIGHT);
        Announcement partlyUnknown = lastDayAnnouncement(PASSED, LocalTime.MIDNIGHT);
        Announcement partlyRemaining = lastDayAnnouncement(PASSED, REMAINING);
        Announcement withoutSchedule = lastDayAnnouncement();

        assertThat(List.of(withoutTime, partlyUnknown, partlyRemaining, withoutSchedule))
                .allSatisfy(announcement -> assertThat(progress(announcement, TODAY).status())
                        .isEqualTo(ApplicationStatus.APPLYING));
    }

    @Test
    void 조회의_오늘이_실제_오늘과_다르면_날짜로만_읽는다() {
        Announcement announcement = lastDayAnnouncement(PASSED);

        assertThat(progress(announcement, TODAY.minusDays(1)).status()).isEqualTo(ApplicationStatus.APPLYING);
    }

    @Test
    void 확인된_접수_일정은_끝난_일정을_빼고_남은_일정으로_상태와_기간을_정한다() {
        Announcement announcement = lastDayAnnouncement();
        entityManager.flush();
        jdbc.sql("UPDATE announcements SET application_schedule_reviewed = TRUE WHERE id = :id")
                .param("id", announcement.getId()).update();
        addReviewedSchedule(announcement, TODAY.minusDays(1), TODAY, PASSED);

        assertThat(progress(announcement, TODAY).status()).isEqualTo(ApplicationStatus.CLOSED);

        addReviewedSchedule(announcement, TODAY.minusDays(1), TODAY.plusDays(3), REMAINING);

        assertThat(progress(announcement, TODAY)).satisfies(progress -> {
            assertThat(progress.status()).isEqualTo(ApplicationStatus.APPLYING);
            assertThat(progress.dDay()).isEqualTo(3);
        });
    }

    private Announcement lastDayAnnouncement(LocalTime... endTimes) {
        Announcement announcement = AnnouncementFixture.announcement()
                .applicationPeriod(TODAY.minusDays(1), TODAY).build();
        entityManager.persist(announcement);
        for (LocalTime endTime : endTimes) {
            entityManager.persist(AnnouncementSchedule.create(announcement, ScheduleType.APPLICATION, "접수",
                    TODAY.minusDays(1).atTime(10, 0), TODAY.atTime(endTime), 0));
        }
        return announcement;
    }

    private void addReviewedSchedule(Announcement announcement, LocalDate start, LocalDate end, LocalTime endTime) {
        jdbc.sql("""
                INSERT INTO announcement_application_schedules
                    (announcement_id, state, start_date, end_date, start_time, end_time, source_url)
                VALUES (:id, 'CONFIRMED', :start, :end, '00:00', :endTime, 'https://example.test/schedule')
                """).param("id", announcement.getId()).param("start", start).param("end", end)
                .param("endTime", endTime).update();
    }

    private ApplicationProgress progress(Announcement announcement, LocalDate today) {
        entityManager.flush();
        return repository.findAll(List.of(announcement.getId()), today).get(announcement.getId());
    }
}
