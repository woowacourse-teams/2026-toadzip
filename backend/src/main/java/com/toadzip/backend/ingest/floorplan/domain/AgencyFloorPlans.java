package com.toadzip.backend.ingest.floorplan.domain;

/** 평면도 원천 하나. 정제는 등록된 원천을 모두 모으므로, 새 원천은 이것을 구현하면 된다. */
public interface AgencyFloorPlans {

    /** 저장된 원천 전체의 평면도를 제품 단지에 이어 더한다. */
    void addTo(CollectedFloorPlans collected);
}
