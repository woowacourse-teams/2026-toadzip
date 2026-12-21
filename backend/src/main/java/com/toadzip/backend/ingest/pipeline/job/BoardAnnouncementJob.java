package com.toadzip.backend.ingest.pipeline.job;

import com.toadzip.backend.ingest.collection.board.service.BoardPageListener;
import com.toadzip.backend.ingest.collection.dto.ExternalDataCollectionReport;
import com.toadzip.backend.ingest.domain.IngestStepReport;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineStep;
import com.toadzip.backend.ingest.pipeline.dto.BoardCollectionRefinementReport;
import com.toadzip.backend.ingest.refinement.service.BoardAnnouncementRefinementService;
import com.toadzip.backend.ingest.refinement.service.BoardRefinementSource;
import java.util.function.Function;

/**
 * 기관 게시판 공고 수집·정제. 수집이 목록 한 페이지를 처리할 때마다 그 페이지의 원천을 정제한다. 기관마다 다른 것은 수집과
 * 원천({@link BoardRefinementSource})뿐이라, 기관마다 자기 패키지의 조립 설정에서 이 클래스의 빈을 하나씩 둔다.
 */
public final class BoardAnnouncementJob<S> implements DataPipelineJob {

    private final DataPipelineStep step;
    private final Function<BoardPageListener, ExternalDataCollectionReport> collection;
    private final BoardRefinementSource<S> source;
    private final BoardAnnouncementRefinementService refinementService;

    public BoardAnnouncementJob(DataPipelineStep step,
            Function<BoardPageListener, ExternalDataCollectionReport> collection, BoardRefinementSource<S> source,
            BoardAnnouncementRefinementService refinementService) {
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
        var refinement = refinementService.begin(source);
        var collected = StoppedCollection.recording(() -> collection.apply(refinement::refinePage),
                refinement::abandon);
        refinement.finish(collected.failedRequestCount() == 0);
        return new BoardCollectionRefinementReport(collected, refinement.report());
    }
}
