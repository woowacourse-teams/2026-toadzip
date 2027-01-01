package com.toadzip.backend.announcement.schedule.repository;

import static com.toadzip.backend.announcement.schedule.domain.ApplicationStatus.APPLYING;
import static com.toadzip.backend.announcement.schedule.domain.ApplicationStatus.BEFORE_APPLICATION;
import static com.toadzip.backend.announcement.schedule.domain.ApplicationStatus.CANCELLED;
import static com.toadzip.backend.announcement.schedule.domain.ApplicationStatus.CLOSED;
import static com.toadzip.backend.announcement.schedule.domain.ApplicationStatus.CONDITIONAL;

import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * 접수 상태와 보일 접수 기간을 정하는 SQL 조각.
 * 접수 마지막 날에는 날짜만 보지 않고, 마감 시각을 알면 그 시각부터 끝난 접수로 본다. 자정은 시각을 모르는 값이다.
 * 시각은 DB의 현재 시각을 쓰고, 조회의 오늘이 DB의 오늘과 같을 때만 적용한다.
 */
public final class ApplicationScheduleSql {

    private static final String SEOUL_NOW = "(CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul')";

    private ApplicationScheduleSql() {
    }

    public static String status(String announcementAlias, ScheduleScope scope) {
        return status(announcementAlias, scope, ":today");
    }

    /**
     * 오늘을 {@code :today} 대신 주어진 SQL 식으로 나타낸 접수 상태.
     * 이름 붙은 인자를 쓸 수 없는 곳(Criteria 조회)에 끼울 때 쓴다.
     */
    public static String status(String announcementAlias, ScheduleScope scope, String todayExpression) {
        String applicable = applicable(announcementAlias, scope);
        String current = applicable + " AND schedule.start_date <= " + todayExpression
                + " AND schedule.end_date >= " + todayExpression
                + " AND NOT " + endedEarlierToday(todayExpression);
        return """
                (CASE
                  WHEN %1$s.id IS NULL THEN NULL
                  WHEN %1$s.status IN ('CANCELLATION', '취소공고') THEN %5$s
                  WHEN %1$s.application_schedule_reviewed THEN
                    CASE
                      WHEN EXISTS (SELECT 1 FROM announcement_application_schedules schedule
                        WHERE %2$s AND schedule.state = 'CONFIRMED') THEN %6$s
                      WHEN EXISTS (SELECT 1 FROM announcement_application_schedules schedule
                        WHERE %2$s) THEN %7$s
                      WHEN EXISTS (SELECT 1 FROM announcement_application_schedules schedule
                        WHERE %3$s AND schedule.start_date > %4$s) THEN %8$s
                      ELSE %9$s
                    END
                  WHEN %1$s.application_start_date IS NULL OR %1$s.application_end_date IS NULL THEN NULL
                  WHEN %1$s.application_start_date > %4$s THEN %8$s
                  WHEN %1$s.application_end_date < %4$s THEN %9$s
                  WHEN %1$s.application_end_date = %4$s AND %10$s THEN %9$s
                  ELSE %6$s
                END)
                """.formatted(announcementAlias, current, applicable, todayExpression, literal(CANCELLED),
                literal(APPLYING), literal(CONDITIONAL), literal(BEFORE_APPLICATION), literal(CLOSED),
                lastScheduleEndedToday(announcementAlias, todayExpression));
    }

    public static String displayPeriodColumns(String announcementAlias) {
        return displayPeriodColumns(announcementAlias, ":today");
    }

    /** 오늘을 {@code :today} 대신 주어진 SQL 식으로 나타낸 보일 접수 기간 열. */
    public static String displayPeriodColumns(String announcementAlias, String todayExpression) {
        return """
                CASE WHEN %1$s.application_schedule_reviewed THEN application_period.start_date
                     ELSE %1$s.application_start_date END AS application_start_date,
                CASE WHEN %1$s.application_schedule_reviewed THEN application_period.end_date
                     ELSE %1$s.application_end_date END AS application_end_date,
                CASE WHEN %1$s.application_schedule_reviewed THEN
                    CASE WHEN application_period.state = 'CONFIRMED' AND application_period.end_date >= %2$s
                         THEN application_period.end_date END
                     ELSE %1$s.application_end_date END AS confirmed_application_end_date
                """.formatted(announcementAlias, todayExpression);
    }

    public static String displayPeriodJoin(String announcementAlias, ScheduleScope scope) {
        return displayPeriodJoin(announcementAlias, scope, ":today");
    }

    /** 오늘을 {@code :today} 대신 주어진 SQL 식으로 나타낸 보일 접수 기간 조인. */
    public static String displayPeriodJoin(String announcementAlias, ScheduleScope scope, String todayExpression) {
        // 현재 확정 접수, 현재 조건부 접수, 다음 접수, 마지막으로 끝난 접수 순으로 하나의 기간을 선택한다.
        // 표시 시작일·종료일과 D-day가 모두 이 일정에 속하도록 같은 행을 사용한다.
        return """
                LEFT JOIN LATERAL (
                    SELECT schedule.start_date, schedule.end_date, schedule.state
                    FROM announcement_application_schedules schedule
                    WHERE %1$s.application_schedule_reviewed AND %2$s
                    ORDER BY CASE
                        WHEN schedule.start_date <= %3$s AND schedule.end_date >= %3$s AND NOT %4$s THEN
                            CASE WHEN schedule.state = 'CONFIRMED' THEN 0 ELSE 1 END
                        WHEN schedule.start_date > %3$s THEN 2
                        ELSE 3
                    END,
                    CASE WHEN schedule.start_date > %3$s THEN schedule.start_date END ASC NULLS LAST,
                    CASE WHEN schedule.start_date > %3$s AND schedule.state = 'CONFIRMED' THEN 0 ELSE 1 END,
                    CASE WHEN schedule.end_date >= %3$s THEN schedule.end_date END ASC NULLS LAST,
                    schedule.end_date DESC, schedule.start_date ASC, schedule.id ASC
                    LIMIT 1
                ) application_period ON TRUE
                """.formatted(announcementAlias, applicable(announcementAlias, scope), todayExpression,
                endedEarlierToday(todayExpression));
    }

    /**
     * 공고의 진행 단계를 0(공고중·접수중), 1(접수마감 목록에 남은 마감·취소), 2(과거 공고)로 나타낸다.
     * 마감 공고는 마지막 일정 후 정해진 기간이 지나면 과거 공고다. {@code :today}와 {@code :followUpCutoff}가 필요하다.
     */
    public static String phase(String announcementAlias) {
        return """
                (CASE %2$s
                  WHEN %4$s THEN CASE WHEN %3$s THEN 1 ELSE 2 END
                  WHEN %5$s THEN 1
                  ELSE 0
                END)
                """.formatted(announcementAlias, status(announcementAlias, ScheduleScope.wholeAnnouncement()),
                followUpOpen(announcementAlias, ":followUpCutoff"), literal(CLOSED), literal(CANCELLED));
    }

    /** SQL에 끼울 접수 상태 글자. 예: {@code 'APPLYING'}. 상태 이름이 바뀌면 SQL도 같이 바뀐다. */
    public static String literal(ApplicationStatus status) {
        return "'" + status.name() + "'";
    }

    /**
     * 끝난 접수 상태(마감·취소)의 SQL 글자 목록. 예: {@code 'CLOSED', 'CANCELLED'}.
     * {@code 상태 NOT IN (...)}은 끝나지 않은 알려진 상태만 참이다. 상태가 NULL이면 참이 아니다.
     */
    public static String finishedLiterals() {
        return Arrays.stream(ApplicationStatus.values())
                .filter(ApplicationStatus::isFinished)
                .map(ApplicationScheduleSql::literal)
                .collect(Collectors.joining(", "));
    }

    // 접수 종료일, 당첨자 발표일, 공고 일정 종료일 중 하나라도 기준일 이후면 마지막 일정이 아직 남아 있다.
    // 확인된 접수 일정의 마지막 종료일은 공고 접수 종료일에 반영되어 있다.
    // 기준일은 SQL 식으로 받는다. 조회 SQL에서는 :followUpCutoff를 넘긴다.
    public static String followUpOpen(String announcementAlias, String cutoffExpression) {
        return """
                (%1$s.application_end_date >= %2$s
                  OR %1$s.winner_announcement_date >= %2$s
                  OR EXISTS (SELECT 1 FROM announcement_schedules follow_up_schedule
                    WHERE follow_up_schedule.announcement_id = %1$s.id
                      AND follow_up_schedule.end_at >= %2$s))
                """.formatted(announcementAlias, cutoffExpression);
    }

    // 확인된 접수 일정(schedule)이 오늘 마감이고 그 시각이 지났다.
    private static String endedEarlierToday(String todayExpression) {
        return """
                COALESCE(schedule.end_date = %1$s AND %1$s = %2$s::date AND schedule.end_time > TIME '00:00'
                  AND schedule.end_time <= %2$s::time, FALSE)\
                """.formatted(todayExpression, SEOUL_NOW);
    }

    // 오늘 이후에 끝나는 접수 일정이 하나 이상 있고, 모두 시각을 알며 그 시각이 지났다.
    private static String lastScheduleEndedToday(String announcementAlias, String todayExpression) {
        return """
                %2$s = %3$s::date AND (SELECT bool_and(timed_schedule.end_at::time > TIME '00:00'
                      AND timed_schedule.end_at <= %3$s)
                    FROM announcement_schedules timed_schedule
                    WHERE timed_schedule.announcement_id = %1$s.id AND timed_schedule.schedule_type IN ('APPLICATION', '접수')
                      AND timed_schedule.end_at >= %2$s)\
                """.formatted(announcementAlias, todayExpression, SEOUL_NOW);
    }

    private static String applicable(String announcementAlias, ScheduleScope scope) {
        return scope.restrict("schedule.announcement_id = " + announcementAlias + ".id");
    }

}
