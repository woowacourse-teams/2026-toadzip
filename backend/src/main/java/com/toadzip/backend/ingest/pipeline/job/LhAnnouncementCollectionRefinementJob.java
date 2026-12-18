package com.toadzip.backend.ingest.pipeline.job;

import com.toadzip.backend.ingest.domain.IngestStepReport;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementExternalCollectionService;
import com.toadzip.backend.ingest.lh.refinement.service.LhAnnouncementRefinementService;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineExecution;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineStep;
import com.toadzip.backend.ingest.pipeline.dto.LhCollectionRefinementReport;
import com.toadzip.backend.ingest.pipeline.repository.DataPipelineExecutionRepository;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionScope;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** LH 공고 수집·정제. 수집이 요청 묶음을 마칠 때마다 그 공고를 정제한다. 외부 호출만 병렬이고 정제는 이 스레드에서 차례로 한다. */
@Component
@RequiredArgsConstructor
class LhAnnouncementCollectionRefinementJob implements DataPipelineJob {

    private final LhAnnouncementExternalCollectionService collectionService;
    private final LhAnnouncementRefinementService refinementService;
    private final DataPipelineExecutionRepository executions;

    @Override
    public DataPipelineStep step() {
        return DataPipelineStep.COLLECT_REFINE_LH_ANNOUNCEMENTS;
    }

    @Override
    public IngestStepReport run() {
        var refinement = refinementService.begin();
        var collection = StoppedCollection.recording(
                () -> collectionService.collectBundles(refinement::refineBundle), refinement::abandon);
        refinement.finish(executionStartedAt(), collection.selectedPanIds(),
                collection.detail().failedRequestCount() == 0);
        return new LhCollectionRefinementReport(collection.detail(), refinement.report(),
                !IngestExecutionScope.isIncrementalCollection());
    }

    /** 이번 실행이 시작된 시각. 실행 밖에서 부르면 이번 실행에서 바뀐 공고를 정하지 못해 마무리 정제를 건너뛴다. */
    private Instant executionStartedAt() {
        return IngestExecutionScope.currentExecutionId().flatMap(executions::findByExecutionId)
                .map(DataPipelineExecution::getStartedAt).orElse(Instant.MAX);
    }
}
