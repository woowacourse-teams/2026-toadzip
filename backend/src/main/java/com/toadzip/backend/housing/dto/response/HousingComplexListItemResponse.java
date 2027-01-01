package com.toadzip.backend.housing.dto.response;

import java.math.BigDecimal;

/** neighborhoodName은 단지가 있는 읍면동 이름("공덕동")이다. 법정동 코드를 해석할 수 없으면 null이다. */
public record HousingComplexListItemResponse(
        long complexId,
        String thumbnailImageUrl,
        String regionName,
        String neighborhoodName,
        String name,
        String rentalType,
        AgencyResponse agency,
        BigDecimal exclusiveAreaMin,
        BigDecimal exclusiveAreaMax,
        Long depositMin,
        Long depositMax,
        Long monthlyRentMin,
        Long monthlyRentMax,
        RepresentativeAnnouncementResponse representativeAnnouncement
) {
}
