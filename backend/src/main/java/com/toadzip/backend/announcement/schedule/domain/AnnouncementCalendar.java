package com.toadzip.backend.announcement.schedule.domain;

import static com.toadzip.backend.announcement.schedule.domain.CalendarEventKind.APPLICATION;
import static com.toadzip.backend.announcement.schedule.domain.CalendarEventKind.WINNER_ANNOUNCEMENT;

import com.toadzip.backend.announcement.domain.Announcement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 공고 하나에서 사용자가 자기 캘린더에 넣을 일정. 공고 상세의 접수 일정과 같은 기준으로 고른다.
 * 단지마다 나뉘어 온 같은 일정은 하나로 합치고, 믿을 수 없는 시각은 날짜만 남긴다.
 */
public final class AnnouncementCalendar {

    private static final String MERGED_RANKS = "전체 순위 접수 기간";

    private static final Comparator<CalendarEvent> BY_TIME =
            Comparator.comparing(CalendarEvent::startAt).thenComparing(CalendarEvent::endAt);

    private static final Comparator<AnnouncementApplicationSchedule> BY_DATE =
            Comparator.comparing(AnnouncementApplicationSchedule::getStartDate)
                    .thenComparing(AnnouncementApplicationSchedule::getEndDate);

    private final List<CalendarEvent> events;

    private AnnouncementCalendar(List<CalendarEvent> events) {
        this.events = events;
    }

    /**
     * @param schedules 기관 목록과 공고문에서 읽은 일정
     * @param applications 공고문으로 확인한 순위·단지별 접수. 있으면 기관 목록의 접수를 대신한다.
     */
    public static AnnouncementCalendar of(Announcement announcement, List<AnnouncementSchedule> schedules,
            List<AnnouncementApplicationSchedule> applications) {
        if (announcement.isCancelled()) {
            return new AnnouncementCalendar(List.of());
        }
        List<Entry> entries = Stream.concat(applicationEntries(announcement, schedules, applications),
                followingEntries(announcement, schedules)).toList();
        return new AnnouncementCalendar(merged(withoutRepeats(entries)));
    }

    /** 아직 끝나지 않은 일정. 먼저 시작하는 것부터다. */
    public List<CalendarEvent> remaining(LocalDateTime now) {
        return events.stream().filter(event -> !event.endedBefore(now))
                .sorted(BY_TIME).toList();
    }

    /** 신청해서 당첨을 확인하기까지의 일정. 먼저 시작하는 것부터다. */
    public List<CalendarEvent> untilWinner() {
        return events.stream().filter(event -> event.kind().isUntilWinner()).sorted(BY_TIME).toList();
    }

    private static Stream<Entry> applicationEntries(Announcement announcement, List<AnnouncementSchedule> schedules,
            List<AnnouncementApplicationSchedule> applications) {
        if (!applications.isEmpty()) {
            return verifiedApplications(applications);
        }
        List<AnnouncementSchedule> listed = schedules.stream()
                .filter(schedule -> schedule.getScheduleType() == ScheduleType.APPLICATION).toList();
        if (!listed.isEmpty()) {
            return listedApplications(listed, announcement.isSupplyConfirmed());
        }
        LocalDate start = announcement.getApplicationStartDate();
        LocalDate end = announcement.getApplicationEndDate();
        if (start == null || end == null) {
            return Stream.empty();
        }
        return Stream.of(Entry.ofDates("application", APPLICATION, start, end));
    }

    private static Stream<Entry> followingEntries(Announcement announcement, List<AnnouncementSchedule> schedules) {
        List<Entry> listed = schedules.stream()
                .filter(schedule -> schedule.getScheduleType() != ScheduleType.APPLICATION)
                .map(schedule -> Entry.listed(schedule, announcement.isSupplyConfirmed())).toList();
        LocalDate winnerAnnounced = announcement.getWinnerAnnouncementDate();
        if (winnerAnnounced == null || listed.stream().anyMatch(entry -> entry.kind() == WINNER_ANNOUNCEMENT)) {
            return listed.stream();
        }
        return Stream.concat(listed.stream(),
                Stream.of(Entry.ofDates("winner", WINNER_ANNOUNCEMENT, winnerAnnounced, winnerAnnounced)));
    }

    /**
     * 다시 확정하면 행이 새로 만들어지므로 행 번호 대신 단지와 순위로 부른다. 같은 단지와 순위가 여럿이면 먼저 시작하는 것부터 센다.
     */
    private static Stream<Entry> verifiedApplications(List<AnnouncementApplicationSchedule> applications) {
        Map<String, Integer> counts = new HashMap<>();
        List<Entry> entries = new ArrayList<>();
        for (AnnouncementApplicationSchedule schedule : applications.stream().sorted(BY_DATE).toList()) {
            String target = Entry.targetOf(schedule);
            int order = counts.merge(target, 1, Integer::sum);
            entries.add(Entry.verified("application-" + target + "-" + order, schedule));
        }
        return entries.stream();
    }

    /**
     * '2순위 신청접수'가 따로 있으면 '접수'는 기관이 모든 순위를 합쳐 적은 기간이라, 누구나 그동안 넣을 수 있다고 읽힌다.
     * 순위별 접수가 그 기간의 시작일과 마감일을 모두 말해 주면 빼고, 아니면(1순위 일정이 없으면) 합친 기간이라고 밝힌다.
     */
    private static Stream<Entry> listedApplications(List<AnnouncementSchedule> applications, boolean timeChecked) {
        List<Entry> ranked = applications.stream().filter(schedule -> schedule.getName().contains("순위"))
                .map(schedule -> Entry.listed(schedule, timeChecked)).toList();
        return applications.stream().flatMap(schedule -> {
            Entry entry = Entry.listed(schedule, timeChecked);
            List<Entry> ranks = ranked.stream().filter(entry::sharesComplex).toList();
            if (!schedule.getName().equals("접수") || ranks.isEmpty()) {
                return Stream.of(entry);
            }
            Entry merged = Entry.mergedRanks(schedule);
            if (ranks.stream().anyMatch(merged::startsWith) && ranks.stream().anyMatch(merged::endsWith)) {
                return Stream.empty();
            }
            return Stream.of(merged);
        });
    }

    /** 기관 목록과 공고문이 같은 단지의 같은 일정을 띄어쓰기만 다르게 두 번 보내면, 시각을 아는 쪽만 남긴다. */
    private static List<Entry> withoutRepeats(List<Entry> entries) {
        return entries.stream().filter(entry -> entry.hasTime()
                || entries.stream().noneMatch(other -> other.hasTime() && other.repeats(entry))).toList();
    }

    private static List<CalendarEvent> merged(List<Entry> entries) {
        Map<Period, List<Entry>> byPeriod = new LinkedHashMap<>();
        entries.forEach(entry -> byPeriod.computeIfAbsent(entry.period(), period -> new ArrayList<>()).add(entry));
        List<CalendarEvent> events = byPeriod.values().stream().map(same -> event(same, entries)).toList();
        return events.stream().map(event -> withPlace(event, events)).toList();
    }

    /** 단지마다 날짜가 달라 같은 이름의 일정이 여럿이면 제목만 보고 가를 수 있게 단지를 붙인다. */
    private static CalendarEvent withPlace(CalendarEvent event, List<CalendarEvent> events) {
        if (event.complexNames().isEmpty()
                || events.stream().filter(other -> other.name().equals(event.name())).count() < 2) {
            return event;
        }
        String place = event.complexNames().getFirst();
        if (event.complexNames().size() > 1) {
            place += " 외 " + (event.complexNames().size() - 1) + "곳";
        }
        return new CalendarEvent(event.id(), event.kind(), place + " " + event.name(), event.startAt(), event.endAt(),
                event.complexNames(), event.note());
    }

    private static CalendarEvent event(List<Entry> same, List<Entry> all) {
        Entry first = same.getFirst();
        Set<String> complexNames = new LinkedHashSet<>();
        same.stream().map(Entry::complexName).filter(Objects::nonNull).forEach(complexNames::add);
        if (same.stream().anyMatch(entry -> entry.complexName() == null)) {
            complexNames.clear();
        }
        return new CalendarEvent(first.id(), first.kind(), first.label(all), first.startAt(), first.endAt(),
                List.copyOf(complexNames), first.note());
    }

    /** 단지를 뺀 나머지가 같아 한 일정으로 합칠 수 있는 기준. */
    private record Period(CalendarEventKind kind, String name, LocalDateTime startAt, LocalDateTime endAt, String note) {
    }

    /** 합치기 전의 일정 하나. name이 null이면 종류 이름으로 부른다. */
    private record Entry(String id, CalendarEventKind kind, String name, LocalDateTime startAt, LocalDateTime endAt,
            String complexName, String note) {

        static Entry ofDates(String id, CalendarEventKind kind, LocalDate start, LocalDate end) {
            return new Entry(id, kind, null, start.atStartOfDay(), end.atStartOfDay(), null, null);
        }

        /** 기관 목록의 시각은 공고문과 다를 수 있어, 공고문과 맞춰 보기 전이면 날짜만 쓴다. */
        static Entry listed(AnnouncementSchedule schedule, boolean timeChecked) {
            LocalDateTime start = schedule.getStartAt();
            LocalDateTime end = schedule.getEndAt();
            if (!timeChecked) {
                start = start.toLocalDate().atStartOfDay();
                end = end.toLocalDate().atStartOfDay();
            }
            String name = schedule.getName().strip();
            return new Entry("schedule-" + schedule.getId(), CalendarEventKind.of(schedule.getScheduleType(), name),
                    name, start, end, schedule.getComplexName(), null);
        }

        /** 순위마다 시각이 달라 날짜만 쓴다. */
        static Entry mergedRanks(AnnouncementSchedule schedule) {
            Entry merged = listed(schedule, false);
            return new Entry(merged.id, merged.kind, MERGED_RANKS, merged.startAt, merged.endAt, merged.complexName,
                    null);
        }

        static Entry verified(String id, AnnouncementApplicationSchedule schedule) {
            String complexName = null;
            if (schedule.getHousingComplex() != null) {
                complexName = schedule.getHousingComplex().getName();
            }
            return new Entry(id, APPLICATION, applicationName(schedule),
                    at(schedule.getStartDate(), schedule.getStartTime()),
                    at(schedule.getEndDate(), schedule.getEndTime()), complexName, condition(schedule));
        }

        /** 캘린더 파일의 이름에 쓰므로 단지 번호와 순위 글자를 짧은 부호로 줄인다. */
        static String targetOf(AnnouncementApplicationSchedule schedule) {
            Long complexId = null;
            if (schedule.getHousingComplex() != null) {
                complexId = schedule.getHousingComplex().getId();
            }
            return Integer.toHexString(Objects.hash(complexId, rankOf(schedule)));
        }

        /** 앞 순위에서 마감되면 열리지 않는 접수는 이름에서 밝힌다. */
        private static String applicationName(AnnouncementApplicationSchedule schedule) {
            String name = "접수";
            if (schedule.getState() == ApplicationScheduleState.CONDITIONAL) {
                name = "조건부 접수";
            }
            return (rankOf(schedule) + " " + name).strip();
        }

        private static String rankOf(AnnouncementApplicationSchedule schedule) {
            return Objects.requireNonNullElse(schedule.getSupplyRank(), "").strip();
        }

        private static LocalDateTime at(LocalDate date, LocalTime time) {
            if (time == null) {
                return date.atStartOfDay();
            }
            return date.atTime(time);
        }

        private static String condition(AnnouncementApplicationSchedule schedule) {
            if (schedule.getState() != ApplicationScheduleState.CONDITIONAL) {
                return schedule.getCondition();
            }
            return "조건부 접수: " + schedule.getCondition();
        }

        Period period() {
            return new Period(kind, compactName(), startAt, endAt, note);
        }

        boolean hasTime() {
            return CalendarEvent.hasTime(startAt);
        }

        boolean startsWith(Entry rank) {
            return startAt.toLocalDate().equals(rank.startAt.toLocalDate());
        }

        boolean endsWith(Entry rank) {
            return endAt.toLocalDate().equals(rank.endAt.toLocalDate());
        }

        boolean repeats(Entry other) {
            return kind == other.kind && compactName().equals(other.compactName())
                    && startAt.toLocalDate().equals(other.startAt.toLocalDate())
                    && (complexName == null || complexName.equals(other.complexName));
        }

        /** 한쪽이 공고 전체의 일정이거나 같은 단지의 일정이다. */
        boolean sharesComplex(Entry other) {
            return complexName == null || other.complexName == null || complexName.equals(other.complexName);
        }

        /** 종류에 일정이 한 가지면 종류 이름, 여러 가지면('인터넷 접수', '현장접수') 원문 이름으로 가른다. */
        String label(List<Entry> all) {
            if (name == null) {
                return kind.label();
            }
            long kinds = all.stream().filter(entry -> entry.kind == kind).map(Entry::compactName).distinct().count();
            if (kind.label() == null || kinds > 1 || name.contains("순위") || name.contains("조건부")) {
                return name.replace("서류제출", "서류 제출").replace("자발표", "자 발표");
            }
            return kind.label();
        }

        private String compactName() {
            if (name == null) {
                return "";
            }
            return name.replaceAll("\\s", "");
        }
    }
}
