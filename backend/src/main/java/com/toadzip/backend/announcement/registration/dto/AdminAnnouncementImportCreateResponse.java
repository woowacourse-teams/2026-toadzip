package com.toadzip.backend.announcement.registration.dto;


public record AdminAnnouncementImportCreateResponse(
        long importId,
        long announcementId,
        int supplyRowCount,
        int scheduleCount,
        int attachmentCount,
        int supplyTargetCount
) {
}
