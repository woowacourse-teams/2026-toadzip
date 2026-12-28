package com.toadzip.backend.announcement.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.toadzip.backend.housing.maintenance.dto.response.ComplexMaintenanceResponse;
import java.math.BigDecimal;

/** 좌표는 지도에 모집 단지를 표시하는 데 쓰고, 모르면 둘 다 null이다. */
public record SupplyComplexResponse(
        long complexId,
        String name,
        String address,
        BigDecimal latitude,
        BigDecimal longitude,
        Integer totalHouseholdCount,
        String overviewImageUrl,
        // 관리비가 공개된 단지에만 있다.
        @JsonInclude(JsonInclude.Include.NON_NULL)
        ComplexMaintenanceResponse maintenance
) {
}
