package com.toadzip.backend.housing.dto.response;

import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import java.time.LocalDate;

public record RepresentativeAnnouncementResponse(
        long announcementId,
        String publicationType,
        ApplicationStatus applicationStatus,
        LocalDate applicationEndAt,
        Integer dDay
) {
}
