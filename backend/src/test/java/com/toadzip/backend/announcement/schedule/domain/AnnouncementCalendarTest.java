package com.toadzip.backend.announcement.schedule.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.housing.domain.HousingComplex;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class AnnouncementCalendarTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 9, 0);
    private static final LocalDate START = LocalDate.of(2026, 12, 7);
    private static final LocalDate END = LocalDate.of(2026, 12, 9);
    private static final LocalDate WINNER = LocalDate.of(2027, 3, 4);

    private final Announcement announcement = AnnouncementFixture.announcement().applicationPeriod(START, END)
            .winnerAnnouncementDate(WINNER).supplyConfirmed().build();

    @Test
    void 단지마다_나뉘어_온_같은_일정은_하나로_합치고_먼저_시작하는_것부터_둔다() {
        List<CalendarEvent> events = remaining(announcement, List.of(
                schedule(ScheduleType.WINNER_ANNOUNCEMENT, "당첨자 발표", "2027-03-04T00:00", "2027-03-04T00:00", "전주신세계"),
                schedule(ScheduleType.APPLICATION, "접수", "2026-12-07T10:00", "2026-12-09T17:00", "전주신세계"),
                schedule(ScheduleType.APPLICATION, "접수", "2026-12-07T10:00", "2026-12-09T17:00", "완주삼봉"),
                schedule(ScheduleType.WINNER_ANNOUNCEMENT, "당첨자 발표", "2027-03-04T00:00", "2027-03-04T00:00", "완주삼봉")));

        assertThat(events).extracting(CalendarEvent::name).containsExactly("접수", "당첨 발표");
        assertThat(events).extracting(CalendarEvent::allDay).containsExactly(false, true);
        assertThat(events.getFirst().complexNames()).containsExactly("전주신세계", "완주삼봉");
    }

    @Test
    void 단지마다_날짜가_다르면_제목에_단지를_붙여_가른다() {
        List<CalendarEvent> events = remaining(announcement, List.of(
                schedule(ScheduleType.APPLICATION, "접수", "2026-12-07T10:00", "2026-12-07T16:00", "봉동"),
                schedule(ScheduleType.APPLICATION, "접수", "2026-12-08T10:00", "2026-12-09T17:00", "신세계"),
                schedule(ScheduleType.APPLICATION, "접수", "2026-12-08T10:00", "2026-12-09T17:00", "삼봉")));

        assertThat(events).extracting(CalendarEvent::name).startsWith("봉동 접수", "신세계 외 1곳 접수");
    }

    @Test
    void 같은_유형의_일정이_여러_가지면_원문_이름으로_가른다() {
        List<CalendarEvent> events = remaining(announcement, List.of(
                schedule(ScheduleType.APPLICATION, "인터넷 접수", "2026-12-07T10:00", "2026-12-08T17:00", null),
                schedule(ScheduleType.APPLICATION, "현장접수", "2026-12-09T10:00", "2026-12-09T17:00", null),
                schedule(ScheduleType.ETC, "서류제출 대상자 발표", "2026-12-20T00:00", "2026-12-20T00:00", null)));

        assertThat(events).extracting(CalendarEvent::name)
                .containsExactly("인터넷 접수", "현장접수", "서류 제출 대상자 발표", "당첨 발표");
    }

    @Test
    void 순위별_접수가_시작일과_마감일을_다_말해_주면_모든_순위를_합친_기간은_넣지_않는다() {
        List<CalendarEvent> events = remaining(announcement, List.of(
                schedule(ScheduleType.APPLICATION, "접수", "2026-12-07T10:00", "2026-12-09T17:00", null),
                schedule(ScheduleType.APPLICATION, "1순위 신청접수", "2026-12-07T10:00", "2026-12-07T17:00", null),
                schedule(ScheduleType.APPLICATION, "2순위 신청접수", "2026-12-09T10:00", "2026-12-09T17:00", null)));

        assertThat(events).extracting(CalendarEvent::name).containsExactly("1순위 신청접수", "2순위 신청접수", "당첨 발표");
    }

    @Test
    void 일부_순위의_접수만_있으면_나머지_순위의_날을_잃지_않게_합친_기간을_날짜로_남긴다() {
        List<CalendarEvent> events = remaining(announcement, List.of(
                schedule(ScheduleType.APPLICATION, "접수", "2026-12-07T10:00", "2026-12-09T17:00", null),
                schedule(ScheduleType.APPLICATION, "2순위 신청접수", "2026-12-09T10:00", "2026-12-09T17:00", null)));

        assertThat(events).extracting(CalendarEvent::name)
                .containsExactly("전체 순위 접수 기간", "2순위 신청접수", "당첨 발표");
        assertThat(events.getFirst().startAt()).isEqualTo(START.atStartOfDay());
        assertThat(events.getFirst().allDay()).isTrue();
    }

    @Test
    void 공고문으로_확인한_접수가_있으면_기관_목록의_접수를_대신한다() {
        HousingComplex complex = mock(HousingComplex.class);
        when(complex.getName()).thenReturn("신세계");
        List<CalendarEvent> events = AnnouncementCalendar.of(announcement,
                List.of(schedule(ScheduleType.APPLICATION, "접수", "2026-12-07T10:00", "2026-12-09T17:00", null)),
                List.of(verified(complex, "1순위", ApplicationScheduleState.CONFIRMED, null, LocalTime.of(10, 0)),
                        verified(null, "2순위", ApplicationScheduleState.CONDITIONAL, "1순위 미달 시", null)))
                .remaining(NOW);

        assertThat(events).extracting(CalendarEvent::name)
                .containsExactlyInAnyOrder("1순위 접수", "2순위 조건부 접수", "당첨 발표");
        CalendarEvent second = events.stream().filter(event -> event.name().startsWith("2순위")).findFirst().orElseThrow();
        assertThat(second.note()).isEqualTo("조건부 접수: 1순위 미달 시");
        assertThat(second.allDay()).isTrue();
    }

    @Test
    void 확인한_접수를_다시_확정해_날짜가_바뀌어도_같은_일정으로_부른다() {
        List<AnnouncementApplicationSchedule> before = List.of(
                verified(complex(1L, "봉동"), "1순위", START, END), verified(complex(2L, "신세계"), "1순위", START, END),
                verified(complex(1L, "봉동"), "2순위", END, END), verified(complex(1L, "봉동"), "2순위", WINNER, WINNER));
        List<AnnouncementApplicationSchedule> after = List.of(
                verified(complex(1L, "봉동"), "2순위", WINNER, WINNER), verified(complex(1L, "봉동"), "2순위", END, END),
                verified(complex(2L, "신세계"), "1순위", START, END.plusDays(1)),
                verified(complex(1L, "봉동"), "1순위", START, END));

        List<String> ids = applicationIds(before);

        assertThat(ids).hasSize(3).doesNotHaveDuplicates();
        assertThat(applicationIds(after)).hasSize(4).doesNotHaveDuplicates().containsAll(ids);
    }

    @Test
    void 공고문과_맞춰_보기_전이면_기관_목록의_시각을_쓰지_않는다() {
        Announcement unconfirmed = AnnouncementFixture.announcement().applicationPeriod(START, END).unconfirmed().build();

        List<CalendarEvent> events = remaining(unconfirmed, List.of(
                schedule(ScheduleType.APPLICATION, "접수", "2026-12-07T10:00", "2026-12-09T17:00", null)));

        assertThat(events.getFirst().allDay()).isTrue();
        assertThat(events.getFirst().startAt().toLocalDate()).isEqualTo(START);
    }

    @Test
    void 마감이_그날의_마지막_순간이면_시각을_모르는_종일_일정으로_둔다() {
        List<CalendarEvent> events = remaining(announcement, List.of(
                schedule(ScheduleType.APPLICATION, "접수", "2026-12-07T10:00", "2026-12-09T23:59:59", null)));

        assertThat(events.getFirst().allDay()).isTrue();
        assertThat(events.getFirst().endAt().toLocalDate()).isEqualTo(END);
    }

    @Test
    void 띄어쓰기만_다른_같은_일정은_시각을_아는_쪽만_남긴다() {
        List<CalendarEvent> events = remaining(announcement, List.of(
                schedule(ScheduleType.ETC, "서류제출 대상자발표", "2026-12-20T00:00", "2026-12-20T00:00", null),
                schedule(ScheduleType.ETC, "서류제출 대상자 발표", "2026-12-20T17:00", "2026-12-20T17:00", null)));

        assertThat(events).filteredOn(event -> event.name().contains("대상자")).singleElement()
                .satisfies(event -> assertThat(event.allDay()).isFalse());
    }

    @Test
    void 시각을_모르는_단지의_일정은_다른_단지의_시각을_아는_일정에_묻히지_않는다() {
        List<CalendarEvent> events = remaining(announcement, List.of(
                schedule(ScheduleType.APPLICATION, "접수", "2026-12-07T10:00", "2026-12-09T17:00", "봉동"),
                schedule(ScheduleType.APPLICATION, "접수", "2026-12-07T00:00", "2026-12-15T00:00", "신세계")));

        assertThat(events).filteredOn(event -> event.name().endsWith("접수"))
                .extracting(event -> event.endAt().toLocalDate()).containsExactlyInAnyOrder(END, LocalDate.of(2026, 12, 15));
    }

    @Test
    void 같은_단지의_같은_날_일정은_마감일이_달라도_시각을_아는_쪽만_남긴다() {
        List<CalendarEvent> events = remaining(announcement, List.of(
                schedule(ScheduleType.APPLICATION, "접수", "2026-12-07T10:00", "2026-12-09T17:00", "제천장락1"),
                schedule(ScheduleType.APPLICATION, "접수", "2026-12-07T00:00", "2026-12-07T00:00", "제천장락1")));

        assertThat(events).extracting(CalendarEvent::name).containsExactly("접수", "당첨 발표");
        assertThat(events.getFirst().endAt().toLocalDate()).isEqualTo(END);
    }

    @Test
    void 순위별_접수는_같은_단지의_합친_기간만_대신한다() {
        List<CalendarEvent> events = remaining(announcement, List.of(
                schedule(ScheduleType.APPLICATION, "접수", "2026-12-07T10:00", "2026-12-09T17:00", "봉동"),
                schedule(ScheduleType.APPLICATION, "1순위 접수", "2026-12-07T10:00", "2026-12-08T17:00", "신세계"),
                schedule(ScheduleType.APPLICATION, "2순위 접수", "2026-12-09T10:00", "2026-12-09T17:00", "신세계")));

        assertThat(events).filteredOn(event -> event.complexNames().contains("봉동")).singleElement()
                .satisfies(event -> assertThat(event.name()).isEqualTo("접수"))
                .satisfies(event -> assertThat(event.allDay()).isFalse());
    }

    @Test
    void 일정이_없으면_공고의_접수_기간과_발표일을_쓴다() {
        List<CalendarEvent> events = remaining(announcement, List.of());

        assertThat(events).extracting(CalendarEvent::name).containsExactly("접수", "당첨 발표");
        assertThat(events.getFirst().endAt().toLocalDate()).isEqualTo(END);
    }

    @Test
    void 서류를_낼_사람의_발표는_기관이_어느_유형으로_올려도_한_종류로_본다() {
        List<CalendarEvent> events = remaining(announcement, List.of(
                schedule(ScheduleType.ETC, "서류제출 대상자 발표", "2027-01-12T00:00", "2027-01-12T00:00", null),
                schedule(ScheduleType.WINNER_ANNOUNCEMENT, "서류제출 대상자발표", "2027-01-12T14:00", "2027-01-12T14:00", null),
                schedule(ScheduleType.DOCUMENT_SUBMISSION, "서류심사 대상자 발표", "2027-01-20T14:00", "2027-01-20T14:00", null)));

        assertThat(events).filteredOn(event -> event.kind() == CalendarEventKind.DOCUMENT_TARGET_ANNOUNCEMENT)
                .extracting(CalendarEvent::name).containsExactly("서류 제출 대상자 발표", "서류심사 대상자 발표");
        assertThat(events).filteredOn(event -> event.kind() == CalendarEventKind.WINNER_ANNOUNCEMENT).singleElement()
                .satisfies(event -> assertThat(event.startAt().toLocalDate()).isEqualTo(WINNER));
    }

    @Test
    void 당첨을_확인하기까지의_일정에는_계약과_입주와_그_밖의_일정이_없다() {
        AnnouncementCalendar calendar = AnnouncementCalendar.of(announcement, List.of(
                schedule(ScheduleType.ETC, "샘플하우스 열람 기간", "2026-12-01T10:00", "2026-12-02T16:00", null),
                schedule(ScheduleType.CONTRACT, "계약", "2027-03-20T00:00", "2027-03-22T00:00", null),
                schedule(ScheduleType.MOVE_IN, "입주", "2027-05-01T00:00", "2027-05-31T00:00", null),
                schedule(ScheduleType.DOCUMENT_SUBMISSION, "서류제출", "2026-12-20T00:00", "2026-12-24T00:00", null)), List.of());

        assertThat(calendar.untilWinner()).extracting(CalendarEvent::name).containsExactly("접수", "서류 제출", "당첨 발표");
    }

    @Test
    void 끝난_일정은_빼고_시각을_모르는_마지막_날은_그날까지_남긴다() {
        AnnouncementCalendar calendar = AnnouncementCalendar.of(announcement, List.of(
                schedule(ScheduleType.APPLICATION, "접수", "2026-12-07T10:00", "2026-12-09T17:00", null),
                schedule(ScheduleType.DOCUMENT_SUBMISSION, "서류제출", "2026-12-08T00:00", "2026-12-09T00:00", null)), List.of());

        assertThat(calendar.remaining(LocalDateTime.of(2026, 12, 9, 17, 1))).extracting(CalendarEvent::name)
                .containsExactly("서류 제출", "당첨 발표");
        assertThat(calendar.remaining(LocalDateTime.of(2027, 3, 5, 0, 0))).isEmpty();
    }

    @Test
    void 취소된_공고에는_넣을_일정이_없다() {
        Announcement cancelled = AnnouncementFixture.announcement().applicationPeriod(START, END)
                .revisionOf(announcement, "원공고", AnnouncementPublicationType.CANCELLATION).build();

        assertThat(remaining(cancelled, List.of())).isEmpty();
    }

    private List<String> applicationIds(List<AnnouncementApplicationSchedule> applications) {
        return AnnouncementCalendar.of(announcement, List.of(), applications).remaining(NOW).stream()
                .map(CalendarEvent::id).filter(id -> id.startsWith("application")).toList();
    }

    private static HousingComplex complex(long id, String name) {
        HousingComplex complex = mock(HousingComplex.class);
        when(complex.getId()).thenReturn(id);
        when(complex.getName()).thenReturn(name);
        return complex;
    }

    private AnnouncementApplicationSchedule verified(HousingComplex complex, String rank, LocalDate start,
            LocalDate end) {
        return AnnouncementApplicationSchedule.verified(announcement, complex, rank, ApplicationScheduleState.CONFIRMED,
                null, start, end, null, null, "https://apply.lh.or.kr/notice.pdf", null);
    }

    private static List<CalendarEvent> remaining(Announcement announcement, List<AnnouncementSchedule> schedules) {
        return AnnouncementCalendar.of(announcement, schedules, List.of()).remaining(NOW);
    }

    private AnnouncementSchedule schedule(ScheduleType type, String name, String startAt, String endAt, String complex) {
        return AnnouncementSchedule.createFromSource(announcement, null, type, name, LocalDateTime.parse(startAt),
                LocalDateTime.parse(endAt), 0, complex);
    }

    private AnnouncementApplicationSchedule verified(HousingComplex complex, String rank, ApplicationScheduleState state,
            String condition, LocalTime time) {
        LocalTime end = null;
        if (time != null) {
            end = time.plusHours(6);
        }
        return AnnouncementApplicationSchedule.verified(announcement, complex, rank, state, condition, START, END, time,
                end, "https://apply.lh.or.kr/notice.pdf", null);
    }
}
