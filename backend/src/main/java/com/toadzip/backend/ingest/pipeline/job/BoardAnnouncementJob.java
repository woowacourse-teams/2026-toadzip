package com.toadzip.backend.ingest.pipeline.job;

import com.toadzip.backend.ingest.collection.board.service.BoardPageListener;
import com.toadzip.backend.ingest.collection.dto.ExternalDataCollectionReport;
import com.toadzip.backend.ingest.domain.IngestStepReport;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineStep;
import com.toadzip.backend.ingest.pipeline.dto.BoardCollectionRefinementReport;
import com.toadzip.backend.ingest.refinement.service.BoardAnnouncementRefinementService;
import com.toadzip.backend.ingest.refinement.service.BoardRefinementSource;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 기관 게시판 공고 수집·정제. 수집이 목록 한 페이지를 처리할 때마다 그 페이지의 원천을 정제한다. 기관마다 다른 것은 수집 서비스와
 * 원천({@link BoardRefinementSource})뿐이라 기관마다 이 클래스의 빈을 하나씩 둔다.
 */
final class BoardAnnouncementJob<S> implements DataPipelineJob {

    private final DataPipelineStep step;
    private final Function<BoardPageListener, ExternalDataCollectionReport> collection;
    /** 실행마다 새 원천을 받는다. 원천이 실행 동안의 상태(GH 단지 색인)를 가질 수 있다. */
    private final Supplier<BoardRefinementSource<S>> source;
    private final BoardAnnouncementRefinementService refinementService;

    BoardAnnouncementJob(DataPipelineStep step, Function<BoardPageListener, ExternalDataCollectionReport> collection,
            Supplier<BoardRefinementSource<S>> source, BoardAnnouncementRefinementService refinementService) {
        this.step = step;
        this.collection = collection;
        this.source = source;
        this.refinementService = refinementService;
    }

    @Override
    public DataPipelineStep step() {
        return step;
    }

    @Override
    public IngestStepReport run() {
        var refinement = refinementService.begin(source.get());
        var collected = StoppedCollection.recording(() -> collection.apply(refinement::refinePage),
                refinement::abandon);
        refinement.finish(collected.failedRequestCount() == 0);
        return new BoardCollectionRefinementReport(collected, refinement.report());
    }
}
