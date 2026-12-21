package com.toadzip.backend.announcement.registration.dto;


public record ImportComplexCandidateResponse(
        long housingComplexId,
        String name,
        String roadAddress,
        String rentalType,
        String agencyCode
) {
}
