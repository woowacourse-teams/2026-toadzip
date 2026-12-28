package com.toadzip.backend.ingest.lh.floorplan.service;

import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.floorplan.domain.FloorPlan;
import com.toadzip.backend.housing.floorplan.domain.FloorPlanSource;
import com.toadzip.backend.housing.floorplan.domain.FloorPlanSourceKind;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.ingest.floorplan.domain.AgencyFloorPlans;
import com.toadzip.backend.ingest.floorplan.domain.CollectedFloorPlans;
import com.toadzip.backend.ingest.lh.floorplan.domain.LhOpenFloorPlan;
import com.toadzip.backend.ingest.lh.floorplan.repository.LhOpenFloorPlanCatalog;
import com.toadzip.backend.ingest.lh.refinement.service.LhComplexIndex;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * LH가 공공데이터로 공개한 분양전환 공공임대 평면도를 제품 단지에 잇는다. LH 공고 페이지에는 이 유형의 평면도가 없다. 한 번만 공개된
 * 자료라 받아 오지 않고 저장소에 넣어 둔 목록을 읽는다.
 */
@Component
@RequiredArgsConstructor
class LhOpenFloorPlans implements AgencyFloorPlans {

    private static final FloorPlanSource ORIGIN = new FloorPlanSource(AgencyCode.LH, FloorPlanSourceKind.OPEN_DATA,
            "15037046", "한국토지주택공사 주택 평면도 현황", LocalDate.of(2021, 8, 25),
            "https://www.data.go.kr/data/15037046/fileData.do");

    private final LhOpenFloorPlanCatalog catalog;
    private final HousingComplexRepository housingComplexes;

    @Override
    public void addTo(CollectedFloorPlans collected) {
        LhComplexIndex index = LhComplexIndex.of(housingComplexes.findAll());
        catalog.byRoadAddress().forEach((address, plans) ->
                collected.add(index.soleCandidate(address, RentalType.PUBLIC_RENTAL), floorPlans(plans)));
    }

    private static List<FloorPlan> floorPlans(List<LhOpenFloorPlan> plans) {
        return plans.stream().map(plan ->
                new FloorPlan(plan.typeName(), plan.exclusiveArea(), plan.image(), null, ORIGIN)).toList();
    }
}
