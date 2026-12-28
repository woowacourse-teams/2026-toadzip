package com.toadzip.backend.housing.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.toadzip.backend.housing.maintenance.dto.response.ComplexMaintenanceResponse;
import java.time.LocalDate;
import java.util.List;

public record HousingComplexDetailResponse(
        long complexId,
        String name,
        String rentalType,
        AgencyResponse agency,
        HousingComplexAddressResponse address,
        LocalDate completionDate,
        String buildingType,
        Boolean hasElevator,
        String heatingType,
        String corridorType,
        Integer moveOutCountLastYear,
        Integer totalHouseholdCount,
        Integer totalParkingCount,
        Long depositMin,
        Long depositMax,
        Long monthlyRentMin,
        Long monthlyRentMax,
        List<String> images,
        String overviewImageUrl,
        List<HousingTypeDetailResponse> housingTypes,
        List<CurrentAnnouncementResponse> currentAnnouncements,
        // 주택형이 없는 매입임대 건물에서 지금 모집하는 집. 없으면 내지 않는다.
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        List<CurrentAnnouncementHomesResponse> currentHomes,
        // 관리비가 공개된 단지에만 있다.
        @JsonInclude(JsonInclude.Include.NON_NULL)
        ComplexMaintenanceResponse maintenance
) {

    public HousingComplexDetailResponse {
        images = List.copyOf(images);
        housingTypes = List.copyOf(housingTypes);
        currentAnnouncements = List.copyOf(currentAnnouncements);
        currentHomes = List.copyOf(currentHomes);
    }
}
