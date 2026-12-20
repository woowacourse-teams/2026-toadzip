package com.toadzip.backend.announcement.domain;

import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import jakarta.persistence.Embeddable;
import java.time.LocalDate;
import java.util.Objects;

/**
 * 공고의 대표 접수 기간과 당첨자 발표일. 원천을 따를지는 공고(수명주기·일정 확인)가 정하고, 이 객체는 값의 규칙(기간의 앞뒤, 원천과의 비교,
 * 원천 일정 받아들이기)을 갖는다. 세 칸이 모두 비면 JPA가 이 객체를 null로 읽으므로 공고는 {@link #empty()}로 대신한다.
 */
@Embeddable
class ApplicationSchedule {

    private LocalDate applicationStartDate;

    private LocalDate applicationEndDate;

    private LocalDate winnerAnnouncementDate;

    protected ApplicationSchedule() {
    }

    static ApplicationSchedule empty() {
        return new ApplicationSchedule();
    }

    /**
     * 공개 공고의 일정. 접수 시작·종료일이 있어야 하고 종료일이 시작일보다 빠를 수 없다. 당첨자 발표일은 공고문이 '자격 검증 후 개별 안내'처럼
     * 날짜를 정하지 않는 공고가 있어 비워 둘 수 있다.
     */
    static ApplicationSchedule complete(LocalDate start, LocalDate end, LocalDate winner) {
        require(start, "접수 시작일");
        require(end, "접수 종료일");
        validatePeriod(start, end);
        ApplicationSchedule schedule = new ApplicationSchedule();
        schedule.applicationStartDate = start;
        schedule.applicationEndDate = end;
        schedule.winnerAnnouncementDate = winner;
        return schedule;
    }

    LocalDate getApplicationStartDate() {
        return applicationStartDate;
    }

    LocalDate getApplicationEndDate() {
        return applicationEndDate;
    }

    LocalDate getWinnerAnnouncementDate() {
        return winnerAnnouncementDate;
    }

    /** 공개에 필요한 접수 기간이 있는지. 당첨자 발표일은 개별 안내 공고가 있어 보지 않는다. */
    boolean isComplete() {
        return applicationStartDate != null && applicationEndDate != null;
    }

    /** 접수 기간(시작·종료)이 다른 일정과 같은지. 확인한 접수 기간은 관리자 기본정보 수정으로 바꾸지 않는다. */
    boolean samePeriodAs(ApplicationSchedule other) {
        return Objects.equals(applicationStartDate, other.applicationStartDate)
                && Objects.equals(applicationEndDate, other.applicationEndDate);
    }

    /** 원천이 알려 준(null이 아닌) 날짜 가운데 지금 값과 다른 것이 있는지. 원천이 읽지 못한 날짜는 다르다고 보지 않는다. */
    boolean differsFromKnown(AgencyAnnouncementSnapshot.Schedule source) {
        return differs(source.applicationStartDate(), applicationStartDate)
                || differs(source.applicationEndDate(), applicationEndDate)
                || differs(source.winnerAnnouncementDate(), winnerAnnouncementDate);
    }

    /** 원천 일정을 묶음째 받아들인다. 원천이 읽지 못한 날짜는 비운다. 값을 바꿨으면 true다. */
    boolean follow(AgencyAnnouncementSnapshot.Schedule source) {
        boolean same = Objects.equals(applicationStartDate, source.applicationStartDate())
                && Objects.equals(applicationEndDate, source.applicationEndDate())
                && Objects.equals(winnerAnnouncementDate, source.winnerAnnouncementDate());
        if (same) {
            return false;
        }
        applicationStartDate = source.applicationStartDate();
        applicationEndDate = source.applicationEndDate();
        winnerAnnouncementDate = source.winnerAnnouncementDate();
        return true;
    }

    /** 관리자가 확인한 접수 기간으로 바꾼다. 당첨자 발표일은 그대로다. */
    void confirmPeriod(LocalDate start, LocalDate end) {
        if (start == null || end == null || end.isBefore(start)) {
            throw new IllegalArgumentException("접수 기간이 올바르지 않습니다.");
        }
        applicationStartDate = start;
        applicationEndDate = end;
    }

    /** 다른 일정의 값을 그대로 받는다(관리자 기본정보 수정). */
    void replaceWith(ApplicationSchedule other) {
        applicationStartDate = other.applicationStartDate;
        applicationEndDate = other.applicationEndDate;
        winnerAnnouncementDate = other.winnerAnnouncementDate;
    }

    private static void validatePeriod(LocalDate start, LocalDate end) {
        if (end.isBefore(start)) {
            throw new AdminDataInvalidException("접수 종료일은 접수 시작일보다 빠를 수 없다.");
        }
    }

    private static void require(LocalDate value, String fieldName) {
        if (value == null) {
            throw new IllegalArgumentException(fieldName + "은 필수다.");
        }
    }

    private static boolean differs(Object source, Object current) {
        return source != null && !source.equals(current);
    }
}
