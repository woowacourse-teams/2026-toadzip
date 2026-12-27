package com.toadzip.backend.ingest.floorplan.service;

import com.toadzip.backend.housing.floorplan.service.ComplexFloorPlanReplacer;
import com.toadzip.backend.ingest.floorplan.domain.AgencyFloorPlans;
import com.toadzip.backend.ingest.floorplan.domain.CollectedFloorPlans;
import com.toadzip.backend.ingest.floorplan.dto.FloorPlanRefinementReport;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionScope;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 저장된 기관 원천 전체에서 단지 평면도를 다시 만든다. 바뀐 원천만 고르지 않는 이유는 단지 등록·병합과 관리자 연결로도 결과가 바뀌기
 * 때문이다. 쓰는 것은 달라진 단지뿐이다.
 */
@Service
@RequiredArgsConstructor
public class FloorPlanRefinementService {

    private final List<AgencyFloorPlans> sources;
    private final ComplexFloorPlanReplacer replacer;

    public FloorPlanRefinementReport refineAll() {
        IngestExecutionScope.requireHeld();
        CollectedFloorPlans collected = new CollectedFloorPlans();
        sources.forEach(source -> source.addTo(collected));
        ComplexFloorPlanReplacer.Result result = replacer.replaceAll(collected.byComplex());
        return new FloorPlanRefinementReport(result.complexCount(), result.floorPlanCount(),
                result.changedComplexCount(), collected.unlinkedCount());
    }
}
