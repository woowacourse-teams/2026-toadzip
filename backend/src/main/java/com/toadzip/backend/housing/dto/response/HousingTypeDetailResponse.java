package com.toadzip.backend.housing.dto.response;

import java.math.BigDecimal;
import java.util.List;

public record HousingTypeDetailResponse(
        long housingTypeId,
        String name,
        BigDecimal exclusiveArea,
        BigDecimal supplyArea,
        String floorPlanImageUrl,
        String floorPlan3dImageUrl,
        Boolean isDuplex,
        // 단지 공용관리비를 이 주택형의 전용면적만큼 나눈 값. 기준 월은 단지의 maintenance에 있다.
        Long maintenanceFee,
        Integer totalHouseholdCount,
        BasicRentalConditionResponse basicRentalCondition,
        List<CurrentSupplyConditionResponse> currentSupplyConditions
) {

    public HousingTypeDetailResponse {
        currentSupplyConditions = List.copyOf(currentSupplyConditions);
    }
}
