package com.toadzip.backend.housing.floorplan.dto.response;

import com.toadzip.backend.housing.floorplan.domain.ComplexFloorPlans;
import com.toadzip.backend.housing.floorplan.domain.ComplexFloorPlans.Unit;
import com.toadzip.backend.housing.floorplan.domain.HiddenFloorPlan;
import com.toadzip.backend.housing.floorplan.dto.response.ComplexFloorPlansResponse.FloorPlanResponse;
import java.math.BigDecimal;
import java.util.List;

/** 관리자가 평면도와 주택형을 잇는 화면의 값. 평면도와 이은 주택형은 사용자에게 보이는 그대로다. */
public record AdminComplexFloorPlansResponse(
        long complexId, long version, List<FloorPlanResponse> floorPlans, List<HousingTypeResponse> housingTypes,
        List<HiddenFloorPlanResponse> hiddenFloorPlans
) {

    public static AdminComplexFloorPlansResponse of(
            long complexId, long version, ComplexFloorPlans plans, List<Unit> units, List<HiddenFloorPlan> hidden
    ) {
        return new AdminComplexFloorPlansResponse(complexId, version,
                ComplexFloorPlansResponse.of(complexId, plans, units).floorPlans(),
                units.stream().map(unit -> new HousingTypeResponse(unit.housingTypeId(), unit.name(),
                        unit.exclusiveArea(), plans.isDecided(unit))).toList(),
                hidden.stream().map(plan -> new HiddenFloorPlanResponse(plan.getTypeName(), plan.getImageUrl())).toList());
    }

    /** @param decidedByAdmin 관리자가 평면도를 정했으면 true, 이름과 면적으로 자동으로 이으면 false */
    public record HousingTypeResponse(long id, String name, BigDecimal exclusiveArea, boolean decidedByAdmin) {
    }

    /** 관리자가 이 단지에서 숨긴 평면도. */
    public record HiddenFloorPlanResponse(String typeName, String imageUrl) {
    }
}
