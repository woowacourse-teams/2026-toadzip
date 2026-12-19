package com.toadzip.backend.announcement.query.domain;

import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * 공고가 공고 목록의 어느 탭에 보이는지. 공고 상세 주소로 들어온 화면이 그 탭을 펼칠 때 쓴다.
 * 판정은 목록 조회와 같은 조건을 쓴다(모집 중: 공고중·접수중, 접수마감: 마지막 일정 후 7일까지).
 */
public enum AnnouncementListPhase {
    // 프론트 공고 목록의 `모집 중` 탭이 요청하는 상태. 조건부 접수는 그 탭에 보이지 않는다.
    RECRUITING(Set.of(ApplicationStatus.BEFORE_APPLICATION, ApplicationStatus.APPLYING)),
    CLOSED(Set.of(ApplicationStatus.CLOSED)),
    NONE(Set.of());

    private final Set<ApplicationStatus> statuses;

    AnnouncementListPhase(Set<ApplicationStatus> statuses) {
        this.statuses = statuses;
    }

    /** 모집 중 탭부터 차례로 보고 처음 보이는 탭을 고른다. 어느 탭에도 없으면 NONE이다. */
    public static AnnouncementListPhase firstListed(Predicate<Set<ApplicationStatus>> listedWith) {
        return Stream.of(RECRUITING, CLOSED)
                .filter(phase -> listedWith.test(phase.statuses))
                .findFirst()
                .orElse(NONE);
    }
}
