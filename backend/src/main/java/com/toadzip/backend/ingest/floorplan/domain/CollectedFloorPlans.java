package com.toadzip.backend.ingest.floorplan.domain;

import com.toadzip.backend.housing.floorplan.domain.FloorPlan;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 기관 원천에서 모은 단지별 평면도. 제품 단지를 정하지 못한 원천 단지는 수만 센다. */
public final class CollectedFloorPlans {

    private final Map<Long, List<FloorPlan>> byComplex = new HashMap<>();
    private int unlinkedCount;

    public void add(Optional<Long> complexId, List<FloorPlan> plans) {
        if (plans.isEmpty()) {
            return;
        }
        if (complexId.isEmpty()) {
            unlinkedCount++;
            return;
        }
        byComplex.computeIfAbsent(complexId.get(), ignored -> new ArrayList<>()).addAll(plans);
    }

    public Map<Long, List<FloorPlan>> byComplex() {
        return byComplex;
    }

    public int unlinkedCount() {
        return unlinkedCount;
    }
}
