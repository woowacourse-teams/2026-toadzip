package com.toadzip.backend.announcement.query.domain;

/** 공고 목록 정렬. 정렬 기준의 순서·방향과 다음 페이지 커서의 버전을 정한다. */
public enum AnnouncementSort {
    LATEST("v3", "v1"),
    LATEST_ASC("v3-asc", "v1-asc"),
    DEADLINE("v2", "v2"),
    DEADLINE_DESC("v2-desc", "v2-desc"),
    CLOSED_RECENT("v4-closed", "v1-closed");

    private final String cursorVersion;
    private final String legacyCursorVersion;

    AnnouncementSort(String cursorVersion, String legacyCursorVersion) {
        this.cursorVersion = cursorVersion;
        this.legacyCursorVersion = legacyCursorVersion;
    }

    /** 마감 우선순위·정렬일을 함께 담는 커서의 버전. */
    public String cursorVersion() {
        return cursorVersion;
    }

    /** 게시일과 ID만 담던 옛 커서의 버전. */
    public String legacyCursorVersion() {
        return legacyCursorVersion;
    }

    /** 게시일 정렬만 옛 커서로 들어온 요청을 옛 순서로 끝까지 이어 준다. */
    public boolean acceptsLegacyCursor() {
        // 옛 커서는 게시일·ID만 담고, 옛 순서(findLatestLeaves)는 게시일·ID 정렬이라 게시일 우선 정렬에서만 이어진다.
        return ordersByPublicationFirst();
    }

    public boolean ordersByPublicationFirst() {
        return this == LATEST || this == LATEST_ASC;
    }

    public boolean deadlineAscending() {
        return this != DEADLINE_DESC && this != CLOSED_RECENT;
    }

    public boolean publicationAscending() {
        return this == LATEST_ASC || this == DEADLINE_DESC;
    }

    /** 접수마감 최근순은 공고의 마지막 접수 일정 종료일로 정렬한다. */
    public boolean ordersByLastSchedule() {
        return this == CLOSED_RECENT;
    }
}
