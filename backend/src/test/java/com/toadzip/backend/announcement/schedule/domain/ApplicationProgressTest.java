package com.toadzip.backend.announcement.schedule.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class ApplicationProgressTest {

    private static final LocalDate TODAY = day(10);

    @Test
    void 일정을_확인하지_않은_공고는_접수시작_전이면_시작일까지_남은_날짜를_낸다() {
        Announcement announcement = announced(11, 12);

        assertEquals(new ApplicationProgress(ApplicationStatus.BEFORE_APPLICATION, 1, day(11), day(12)),
                ApplicationProgress.of(announcement, List.of(), TODAY));
    }

    @Test
    void 일정을_확인하지_않은_공고는_접수시작일과_종료일을_접수중에_넣고_종료일까지_남은_날짜를_낸다() {
        Announcement announcement = announced(10, 12);

        assertEquals(new ApplicationProgress(ApplicationStatus.APPLYING, 2, day(10), day(12)),
                ApplicationProgress.of(announcement, List.of(), day(10)));
        assertEquals(new ApplicationProgress(ApplicationStatus.APPLYING, 0, day(10), day(12)),
                ApplicationProgress.of(announcement, List.of(), day(12)));
    }

    @Test
    void 일정을_확인하지_않은_공고는_접수종료_후에_마감이고_D_day가_없다() {
        Announcement announcement = announced(1, 9);

        assertEquals(new ApplicationProgress(ApplicationStatus.CLOSED, null, day(1), day(9)),
                ApplicationProgress.of(announcement, List.of(), TODAY));
    }

    @Test
    void 일정을_확인하지_않은_공고는_접수_일정이_있어도_공고의_접수기간으로_계산한다() {
        Announcement announcement = announced(11, 12);
        List<AnnouncementApplicationSchedule> schedules = List.of(
                schedule(announcement, ApplicationScheduleState.CONFIRMED, 1, 20));

        assertEquals(new ApplicationProgress(ApplicationStatus.BEFORE_APPLICATION, 1, day(11), day(12)),
                ApplicationProgress.of(announcement, schedules, TODAY));
    }

    @Test
    void 일정을_확인하지_않은_취소공고는_접수기간과_관계없이_취소상태이고_D_day가_없다() {
        Announcement announcement = cancellation()
                .applicationPeriod(day(9), day(12))
                .build();

        assertEquals(new ApplicationProgress(ApplicationStatus.CANCELLED, null, day(9), day(12)),
                ApplicationProgress.of(announcement, List.of(), TODAY));
    }

    @Test
    void 일정을_확인한_취소공고는_취소상태이고_D_day가_없으며_표시기간은_접수_일정에서_고른다() {
        Announcement announcement = cancellation()
                .applicationPeriod(day(1), day(31))
                .applicationPeriodConfirmed()
                .build();
        List<AnnouncementApplicationSchedule> schedules = List.of(
                schedule(announcement, ApplicationScheduleState.CONFIRMED, 9, 12));

        assertEquals(new ApplicationProgress(ApplicationStatus.CANCELLED, null, day(9), day(12)),
                ApplicationProgress.of(announcement, schedules, TODAY));
    }

    @Test
    void 일정을_확인한_취소공고에_접수_일정이_없으면_취소상태이고_표시기간이_없다() {
        Announcement announcement = cancellation()
                .applicationPeriod(day(1), day(31))
                .applicationPeriodConfirmed()
                .build();

        assertEquals(new ApplicationProgress(ApplicationStatus.CANCELLED, null, null, null),
                ApplicationProgress.of(announcement, List.of(), TODAY));
    }

    @Test
    void 오늘_걸린_확정일정이_있으면_접수중이고_그중_가장_먼저_끝나는_일정을_보인다() {
        Announcement announcement = reviewed();
        List<AnnouncementApplicationSchedule> schedules = List.of(
                schedule(announcement, ApplicationScheduleState.CONFIRMED, 1, 20),
                schedule(announcement, ApplicationScheduleState.CONFIRMED, 9, 12),
                schedule(announcement, ApplicationScheduleState.CONFIRMED, 11, 11));

        assertEquals(new ApplicationProgress(ApplicationStatus.APPLYING, 2, day(9), day(12)),
                ApplicationProgress.of(announcement, schedules, TODAY));
    }

    @Test
    void 오늘_걸린_조건부일정이_더_먼저_끝나도_확정일정으로_접수중과_D_day를_정한다() {
        Announcement announcement = reviewed();
        List<AnnouncementApplicationSchedule> schedules = List.of(
                schedule(announcement, ApplicationScheduleState.CONDITIONAL, 9, 10),
                schedule(announcement, ApplicationScheduleState.CONFIRMED, 8, 15));

        assertEquals(new ApplicationProgress(ApplicationStatus.APPLYING, 5, day(8), day(15)),
                ApplicationProgress.of(announcement, schedules, TODAY));
    }

    @Test
    void 오늘_걸린_일정이_조건부뿐이면_조건부이고_D_day가_없다() {
        Announcement announcement = reviewed();
        List<AnnouncementApplicationSchedule> schedules = List.of(
                schedule(announcement, ApplicationScheduleState.CONDITIONAL, 8, 15),
                schedule(announcement, ApplicationScheduleState.CONDITIONAL, 10, 12),
                schedule(announcement, ApplicationScheduleState.CONFIRMED, 20, 25));

        assertEquals(new ApplicationProgress(ApplicationStatus.CONDITIONAL, null, day(10), day(12)),
                ApplicationProgress.of(announcement, schedules, TODAY));
    }

    @Test
    void 오늘_걸린_일정의_종료일이_같으면_먼저_시작한_일정을_보인다() {
        Announcement announcement = reviewed();
        List<AnnouncementApplicationSchedule> schedules = List.of(
                schedule(announcement, ApplicationScheduleState.CONFIRMED, 9, 12),
                schedule(announcement, ApplicationScheduleState.CONFIRMED, 7, 12));

        assertEquals(new ApplicationProgress(ApplicationStatus.APPLYING, 2, day(7), day(12)),
                ApplicationProgress.of(announcement, schedules, TODAY));
    }

    @Test
    void 일정_사이에는_접수전이고_다음_확정일정의_시작일까지_남은_날짜를_낸다() {
        Announcement announcement = reviewed();
        List<AnnouncementApplicationSchedule> schedules = List.of(
                schedule(announcement, ApplicationScheduleState.CONFIRMED, 1, 2),
                schedule(announcement, ApplicationScheduleState.CONFIRMED, 15, 20),
                schedule(announcement, ApplicationScheduleState.CONFIRMED, 12, 14));

        assertEquals(new ApplicationProgress(ApplicationStatus.BEFORE_APPLICATION, 2, day(12), day(14)),
                ApplicationProgress.of(announcement, schedules, TODAY));
    }

    @Test
    void 다음_일정이_조건부이면_뒤의_확정일정으로_D_day를_만들지_않는다() {
        Announcement announcement = reviewed();
        List<AnnouncementApplicationSchedule> schedules = List.of(
                schedule(announcement, ApplicationScheduleState.CONDITIONAL, 11, 12),
                schedule(announcement, ApplicationScheduleState.CONFIRMED, 15, 20));

        assertEquals(new ApplicationProgress(ApplicationStatus.BEFORE_APPLICATION, null, day(11), day(12)),
                ApplicationProgress.of(announcement, schedules, TODAY));
    }

    @Test
    void 다음_일정의_시작일이_같으면_조건부일정의_길이나_입력순서와_무관하게_확정일정을_보인다() {
        Announcement announcement = reviewed();
        var conditional = schedule(announcement, ApplicationScheduleState.CONDITIONAL, 11, 11);
        var confirmed = schedule(announcement, ApplicationScheduleState.CONFIRMED, 11, 13);
        var sameDayConfirmed = schedule(announcement, ApplicationScheduleState.CONFIRMED, 11, 11);

        assertEquals(new ApplicationProgress(ApplicationStatus.BEFORE_APPLICATION, 1, day(11), day(13)),
                ApplicationProgress.of(announcement, List.of(conditional, confirmed), TODAY));
        assertEquals(new ApplicationProgress(ApplicationStatus.BEFORE_APPLICATION, 1, day(11), day(13)),
                ApplicationProgress.of(announcement, List.of(confirmed, conditional), TODAY));
        assertEquals(new ApplicationProgress(ApplicationStatus.BEFORE_APPLICATION, 1, day(11), day(11)),
                ApplicationProgress.of(announcement, List.of(conditional, sameDayConfirmed), TODAY));
        assertEquals(new ApplicationProgress(ApplicationStatus.BEFORE_APPLICATION, 1, day(11), day(11)),
                ApplicationProgress.of(announcement, List.of(sameDayConfirmed, conditional), TODAY));
    }

    @Test
    void 다음_확정일정의_시작일이_같으면_먼저_끝나는_일정을_보인다() {
        Announcement announcement = reviewed();
        List<AnnouncementApplicationSchedule> schedules = List.of(
                schedule(announcement, ApplicationScheduleState.CONFIRMED, 12, 20),
                schedule(announcement, ApplicationScheduleState.CONFIRMED, 12, 14));

        assertEquals(new ApplicationProgress(ApplicationStatus.BEFORE_APPLICATION, 2, day(12), day(14)),
                ApplicationProgress.of(announcement, schedules, TODAY));
    }

    @Test
    void 모든_일정이_끝났으면_마감이고_가장_늦게_끝난_일정을_보인다() {
        Announcement announcement = reviewed();
        List<AnnouncementApplicationSchedule> schedules = List.of(
                schedule(announcement, ApplicationScheduleState.CONFIRMED, 1, 9),
                schedule(announcement, ApplicationScheduleState.CONFIRMED, 2, 5),
                schedule(announcement, ApplicationScheduleState.CONDITIONAL, 3, 9));

        assertEquals(new ApplicationProgress(ApplicationStatus.CLOSED, null, day(3), day(9)),
                ApplicationProgress.of(announcement, schedules, TODAY));
    }

    @Test
    void 일정을_확인한_공고에_접수_일정이_없으면_마감이고_표시기간이_없다() {
        Announcement announcement = reviewed();

        assertEquals(new ApplicationProgress(ApplicationStatus.CLOSED, null, null, null),
                ApplicationProgress.of(announcement, List.of(), TODAY));
    }

    private static Announcement announced(int startDay, int endDay) {
        return AnnouncementFixture.announcement().applicationPeriod(day(startDay), day(endDay)).build();
    }

    private static AnnouncementFixture cancellation() {
        Announcement original = AnnouncementFixture.announcement().build();
        return AnnouncementFixture.announcement()
                .revisionOf(original, original.getSourceAnnouncementIdentifier(),
                        AnnouncementPublicationType.CANCELLATION);
    }

    private static Announcement reviewed() {
        return AnnouncementFixture.announcement()
                .applicationPeriod(day(1), day(31))
                .applicationPeriodConfirmed()
                .build();
    }

    private static AnnouncementApplicationSchedule schedule(Announcement announcement,
            ApplicationScheduleState state, int startDay, int endDay) {
        return AnnouncementApplicationSchedule.verified(announcement, null, "1순위", state, "잔여 세대 발생 시",
                day(startDay), day(endDay), null, null, "https://example.com/notice", 1);
    }

    private static LocalDate day(int dayOfMonth) {
        return LocalDate.of(2026, 8, dayOfMonth);
    }
}
