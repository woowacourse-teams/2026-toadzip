package com.toadzip.backend.announcement.schedule.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.schedule.domain.CalendarEvent;
import com.toadzip.backend.announcement.schedule.domain.CalendarEventKind;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class ICalendarWriterTest {

    private static final Instant WRITTEN = Instant.parse("2026-12-01T00:00:00Z");

    @Test
    void 시각을_아는_일정은_UTC로_모르는_일정은_다음_날까지의_종일로_쓴다() {
        String file = write("매입임대 모집", event("접수", "2026-12-07T10:00", "2026-12-09T17:00", List.of(), null),
                event("당첨 발표", "2027-03-04T00:00", "2027-03-04T00:00", List.of(), null));

        assertThat(file.lines()).containsSubsequence("BEGIN:VCALENDAR", "VERSION:2.0", "BEGIN:VEVENT",
                "UID:announcement-59-접수@bokduckbang.com", "DTSTAMP:20261201T000000Z",
                "DTSTART:20261207T010000Z", "DTEND:20261209T080000Z", "SUMMARY:접수 · 매입임대 모집",
                "DESCRIPTION:https://bokduckbang.com/announcements/59", "END:VEVENT", "BEGIN:VEVENT",
                "DTSTART;VALUE=DATE:20270304", "DTEND;VALUE=DATE:20270305", "END:VEVENT", "END:VCALENDAR");
    }

    @Test
    void 한_시각에_하는_발표는_끝을_적지_않는다() {
        String file = write("모집", event("당첨 발표", "2027-04-27T14:00", "2027-04-27T14:00", List.of(), null));

        assertThat(file).contains("DTSTART:20270427T050000Z\r\n").doesNotContain("DTEND");
    }

    @Test
    void 대상_단지와_조건을_설명에_적고_구분_글자는_피한다() {
        String file = write("모집; [정정], 2차", event("접수", "2026-12-07T10:00", "2026-12-07T17:00",
                List.of("신세계", "삼봉"), "조건부 접수: 1순위\n미달"));

        assertThat(unfolded(file)).contains("SUMMARY:접수 · 모집\\; [정정]\\, 2차\r\n",
                "DESCRIPTION:대상 단지: 신세계\\, 삼봉\\n조건부 접수: 1순위\\n미달\\nhttps://");
    }

    @Test
    void 한_줄은_75바이트를_넘지_않고_글자를_쪼개지_않으며_펴면_원문과_같다() {
        String name = "[경남] 2026년 4차 비분양전환형 든든전세주택 입주자 모집공고(창원·김해·양산·진주) 정정공고 🏠";
        String file = write(name, event("접수", "2026-12-07T10:00", "2026-12-07T17:00", List.of(), null));

        assertThat(file.split("\r\n")).allSatisfy(line ->
                assertThat(line.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(75));
        assertThat(unfolded(file)).contains("SUMMARY:접수 · " + name + "\r\n").endsWith("END:VCALENDAR\r\n");
    }

    private static String write(String name, CalendarEvent... events) {
        return new ICalendarWriter(59, name, WRITTEN).write(List.of(events));
    }

    private static CalendarEvent event(String name, String startAt, String endAt, List<String> complexes, String note) {
        return new CalendarEvent(name.replace(" ", ""), CalendarEventKind.APPLICATION, name, LocalDateTime.parse(startAt), LocalDateTime.parse(endAt),
                complexes, note);
    }

    private static String unfolded(String file) {
        return file.replace("\r\n ", "");
    }
}
