package com.toadzip.backend.announcement.dto.response;

/** supplyRowId와 housingComplexId는 공급정보 없이 기본정보만 등록했으면 null이다. */
public record AdminAnnouncementCreateResponse(
        long announcementId,
        Long supplyRowId,
        Long housingComplexId,
        String name
) {
}
