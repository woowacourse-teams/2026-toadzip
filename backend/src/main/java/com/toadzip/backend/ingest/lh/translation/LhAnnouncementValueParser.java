package com.toadzip.backend.ingest.lh.translation;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

class LhAnnouncementValueParser {

    private static final Pattern DATE_TIME = Pattern.compile(
            "^(20\\d{2})([./-])(\\d{1,2})\\2(\\d{1,2})\\.?(?:\\s+(\\d{1,2})(?::|시\\s*)(\\d{2})(?:분)?)?$"
    );
    private static final Pattern COMPACT_DATE = Pattern.compile("^(20\\d{2})(\\d{2})(\\d{2})$");

    List<LocalDateTime> dateTimes(String value, String fieldName) {
        if (value == null) {
            throw invalid(fieldName + " 기간의 시작·종료 시각을 해석할 수 없습니다.");
        }
        String[] parts = value.split("\\s*~\\s*", -1);
        if (parts.length != 2) {
            throw invalid(fieldName + " 기간의 시작·종료 시각을 해석할 수 없습니다." + dateValue(value));
        }
        return List.of(dateTime(parts[0], fieldName + " 시작"), dateTime(parts[1], fieldName + " 종료"));
    }

    LocalDateTime dateTime(String value, String fieldName) {
        try {
            return parseDateTime(value, fieldName);
        }
        catch (LhAnnouncementEnrichmentRejectedException exception) {
            throw invalid(exception.getMessage() + dateValue(value));
        }
    }

    // 원천의 자유 문구나 URL은 오류 기록에 복사하지 않는다.
    private String dateValue(String value) {
        if (value == null || !value.matches("[0-9 ./~:시분년월일()화수목금토-]{1,64}")) {
            return "";
        }
        return " 원천 값 " + value;
    }

    private LocalDateTime parseDateTime(String value, String fieldName) {
        if (value == null) {
            throw invalid(fieldName + " 형식이 올바르지 않습니다.");
        }
        Matcher matcher = DATE_TIME.matcher(value.strip());
        if (matcher.matches()) {
            return dateTime(matcher, fieldName);
        }
        Matcher compact = COMPACT_DATE.matcher(value.strip());
        if (compact.matches()) {
            return compactDate(compact, fieldName);
        }
        throw invalid(fieldName + " 형식이 올바르지 않습니다.");
    }

    private LocalDateTime dateTime(Matcher matcher, String fieldName) {
        try {
            int hour = optionalTimePart(matcher.group(5));
            int minute = optionalTimePart(matcher.group(6));
            return LocalDateTime.of(
                    Integer.parseInt(matcher.group(1)),
                    Integer.parseInt(matcher.group(3)),
                    Integer.parseInt(matcher.group(4)),
                    hour,
                    minute
            );
        }
        catch (DateTimeException | NumberFormatException exception) {
            throw invalid(fieldName + " 형식이 올바르지 않습니다.");
        }
    }

    private int optionalTimePart(String value) {
        if (value == null) {
            return 0;
        }
        return Integer.parseInt(value);
    }

    private LocalDateTime compactDate(Matcher matcher, String fieldName) {
        try {
            return LocalDateTime.of(
                    Integer.parseInt(matcher.group(1)),
                    Integer.parseInt(matcher.group(2)),
                    Integer.parseInt(matcher.group(3)),
                    0,
                    0
            );
        }
        catch (DateTimeException | NumberFormatException exception) {
            throw invalid(fieldName + " 형식이 올바르지 않습니다.");
        }
    }

    boolean blank(String value) {
        return value == null || value.isBlank();
    }

    boolean unavailable(String value) {
        if (blank(value)) {
            return true;
        }
        String normalized = value.replaceAll("\\s+", "").strip();
        return normalized.startsWith("2999")
                || normalized.startsWith("9999")
                || unavailableMarker(normalized);
    }

    private boolean unavailableMarker(String normalized) {
        return normalized.equals("~")
                || normalized.equals("-")
                || normalized.contains("공고문참조")
                || normalized.contains("미정")
                || normalized.contains("별도안내");
    }

    LhAnnouncementEnrichmentRejectedException invalid(String detail) {
        return new LhAnnouncementEnrichmentRejectedException(detail);
    }
}
