package com.toadzip.backend.announcement.schedule.service;

import com.toadzip.backend.announcement.schedule.domain.CalendarEvent;
import com.toadzip.backend.global.site.SiteAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** 공고의 일정을 iCalendar(RFC 5545) 글로 쓴다. 시각은 시간대 정의가 필요 없게 UTC로 적는다. */
final class ICalendarWriter {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter UTC_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
            .withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter DATE = DateTimeFormatter.BASIC_ISO_DATE;
    private static final int MAX_LINE_OCTETS = 75;

    private final long announcementId;
    private final String announcementName;
    private final Instant writtenAt;

    ICalendarWriter(long announcementId, String announcementName, Instant writtenAt) {
        this.announcementId = announcementId;
        this.announcementName = announcementName;
        this.writtenAt = writtenAt;
    }

    String write(List<CalendarEvent> events) {
        Stream<String> head = Stream.of("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//" + SiteAddress.HOST + "//KO",
                "CALSCALE:GREGORIAN", "METHOD:PUBLISH");
        Stream<String> body = events.stream().flatMap(event -> lines(event).stream());
        return Stream.of(head, body, Stream.of("END:VCALENDAR")).flatMap(lines -> lines)
                .map(line -> folded(line) + "\r\n").collect(Collectors.joining());
    }

    private List<String> lines(CalendarEvent event) {
        List<String> lines = new ArrayList<>();
        lines.add("BEGIN:VEVENT");
        lines.add("UID:announcement-" + announcementId + "-" + event.id() + "@" + SiteAddress.HOST);
        lines.add("DTSTAMP:" + UTC_TIME.format(writtenAt));
        lines.addAll(period(event));
        lines.add("SUMMARY:" + escaped(event.name() + " · " + announcementName));
        lines.add("DESCRIPTION:" + escaped(description(event)));
        lines.add("URL:" + SiteAddress.announcement(announcementId));
        // 접수 기간 내내 바쁜 것으로 보이지 않게 한다.
        lines.add("TRANSP:TRANSPARENT");
        lines.add("END:VEVENT");
        return lines;
    }

    /** 끝은 시작보다 늦어야 한다. 종일 일정은 마지막 날의 다음 날을 적고, 오후 2시 발표처럼 한 시각이면 끝을 적지 않는다. */
    private static List<String> period(CalendarEvent event) {
        if (event.allDay()) {
            return List.of("DTSTART;VALUE=DATE:" + DATE.format(event.startAt()),
                    "DTEND;VALUE=DATE:" + DATE.format(event.endAt().plusDays(1)));
        }
        if (event.startAt().equals(event.endAt())) {
            return List.of("DTSTART:" + utc(event.startAt()));
        }
        return List.of("DTSTART:" + utc(event.startAt()), "DTEND:" + utc(event.endAt()));
    }

    private static String utc(LocalDateTime seoulTime) {
        return UTC_TIME.format(seoulTime.atZone(SEOUL));
    }

    private String description(CalendarEvent event) {
        Stream.Builder<String> lines = Stream.builder();
        if (!event.complexNames().isEmpty()) {
            lines.add("대상 단지: " + String.join(", ", event.complexNames()));
        }
        if (event.note() != null && !event.note().isBlank()) {
            lines.add(event.note());
        }
        if (event.allDay()) {
            lines.add("시각은 공고문에서 확인해 주세요.");
        }
        lines.add(SiteAddress.announcement(announcementId));
        return lines.build().collect(Collectors.joining("\n"));
    }

    private static String escaped(String text) {
        return text.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,")
                .replaceAll("\\R", "\\\\n").replaceAll("\\p{Cntrl}", "");
    }

    /** 한 줄은 75바이트까지다. 한글 한 글자의 바이트가 두 줄로 갈라지지 않게 글자 사이에서만 접는다. */
    private static String folded(String line) {
        StringBuilder folded = new StringBuilder();
        int octets = 0;
        for (int codePoint : line.codePoints().toArray()) {
            String character = Character.toString(codePoint);
            int size = character.getBytes(StandardCharsets.UTF_8).length;
            if (octets + size > MAX_LINE_OCTETS) {
                folded.append("\r\n ");
                octets = 1;
            }
            folded.append(character);
            octets += size;
        }
        return folded.toString();
    }
}
