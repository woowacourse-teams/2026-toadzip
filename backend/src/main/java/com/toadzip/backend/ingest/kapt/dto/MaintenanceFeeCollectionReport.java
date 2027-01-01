package com.toadzip.backend.ingest.kapt.dto;

import com.toadzip.backend.ingest.collection.dto.ExternalDataCollectionReport;
import com.toadzip.backend.ingest.domain.IngestStepReport;

/** 관리비 수집·정제 결과. 정제는 저장된 원천만 읽으므로 실패는 수집에서만 난다. */
public record MaintenanceFeeCollectionReport(
        ExternalDataCollectionReport complexes, ExternalDataCollectionReport fees,
        MaintenanceFeeRefinementReport refinement
) implements IngestStepReport {

    @Override
    public int stepFailureCount() {
        return complexes.stepFailureCount() + fees.stepFailureCount();
    }

    @Override
    public int stepRateLimitedFailureCount() {
        return complexes.stepRateLimitedFailureCount() + fees.stepRateLimitedFailureCount();
    }

    /**
     * 받을 단지가 하나뿐인 실행에서 그 단지를 못 받은 것을 원천 장애로 세지 않는다. 이어진 단지가 아직 없을 때는 한 건만 실패해도 통째
     * 실패다. 단지 목록은 모든 쪽을 받아야 저장하므로, 어느 쪽에서 실패하든 받은 단지가 없다.
     */
    @Override
    public boolean stepFailedEntirely() {
        return stepFailureCount() > 0 && complexes.storedRowCount() + fees.storedRowCount() == 0
                && (stepFailureCount() > 1 || refinement.linkedComplexCount() == 0);
    }
}
