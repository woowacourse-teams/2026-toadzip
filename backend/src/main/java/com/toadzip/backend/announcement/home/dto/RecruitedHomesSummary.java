package com.toadzip.backend.announcement.home.dto;

/** 공고에 저장된 주택목록의 크기. 집이 없으면 모두 0이다. */
public record RecruitedHomesSummary(long announcementId, long version, boolean published, int homeCount, int buildingCount,
        int supplyRowCount) {
}
