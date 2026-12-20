package com.toadzip.backend.housing.dto.response;

import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record CurrentAnnouncementResponse(
        long announcementId,
        String title,
        String publicationType,
        ApplicationStatus applicationStatus,
        List<String> targets,
        LocalDate applicationStartAt,
        LocalDate applicationEndAt,
        Integer dDay,
        BigDecimal actualCompetitionRate,
        boolean supplyConfirmed
) {

    public CurrentAnnouncementResponse {
        targets = List.copyOf(targets);
    }
}
