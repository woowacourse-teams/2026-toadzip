package com.toadzip.backend.housing.floorplan.service;

import com.toadzip.backend.housing.exception.HousingComplexNotFoundException;
import com.toadzip.backend.housing.floorplan.domain.ComplexFloorPlans;
import com.toadzip.backend.housing.floorplan.domain.HousingComplexFloorPlan;
import com.toadzip.backend.housing.floorplan.dto.response.ComplexFloorPlansResponse;
import com.toadzip.backend.housing.floorplan.repository.HiddenFloorPlanRepository;
import com.toadzip.backend.housing.floorplan.repository.HousingComplexFloorPlanRepository;
import com.toadzip.backend.housing.repository.ComplexDetailQueryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class FloorPlanQueryService {

    private final ComplexDetailQueryRepository complexes;
    private final HousingComplexFloorPlanRepository floorPlans;
    private final HiddenFloorPlanRepository hiddenFloorPlans;
    private final FloorPlanUnits units;

    /** 합쳐진 옛 단지 ID로도 찾는다. 평면도가 없는 단지는 빈 목록이다. */
    @Transactional(readOnly = true)
    public ComplexFloorPlansResponse get(long complexId) {
        long resolvedId = complexes.findComplex(complexId)
                .orElseThrow(HousingComplexNotFoundException::new).complexId();
        ComplexFloorPlans plans = ComplexFloorPlans.of(
                floorPlans.findAllByHousingComplexIdOrderByDisplayOrder(resolvedId).stream()
                        .map(HousingComplexFloorPlan::toFloorPlan).toList())
                .without(hiddenFloorPlans.findImageUrls(resolvedId));
        return ComplexFloorPlansResponse.of(resolvedId, plans, units.of(resolvedId));
    }
}
