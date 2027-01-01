package com.toadzip.backend.ingest.floorplan.dto;

import com.toadzip.backend.ingest.collection.dto.ExternalDataCollectionReport;
import com.toadzip.backend.ingest.domain.IngestStepReport;

/** 평면도 수집·정제 결과. 정제는 저장된 원천만 읽으므로 실패는 수집에서만 난다. */
public record FloorPlanCollectionReport(ExternalDataCollectionReport collection, FloorPlanRefinementReport refinement)
        implements IngestStepReport {

    @Override
    public int stepFailureCount() {
        return collection.stepFailureCount();
    }

    @Override
    public int stepRateLimitedFailureCount() {
        return collection.stepRateLimitedFailureCount();
    }

    /** 새 공고가 한두 건뿐인 실행에서 페이지 하나를 못 받은 것을 기관 장애로 세지 않는다. */
    @Override
    public boolean stepFailedEntirely() {
        return collection.failedRequestCount() > 1 && collection.stepFailedEntirely();
    }
}
