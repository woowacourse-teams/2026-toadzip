package com.toadzip.backend.ingest.pipeline.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.collection.dto.ExternalDataCollectionReport;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineStep;
import com.toadzip.backend.ingest.refinement.domain.BoardRefinementOutcome;
import com.toadzip.backend.ingest.refinement.domain.RevisionRule;
import com.toadzip.backend.ingest.refinement.dto.BoardRefinementReport;
import com.toadzip.backend.ingest.refinement.service.BoardAnnouncementRefinementService;
import com.toadzip.backend.ingest.refinement.service.BoardRefinementSource;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class BoardAnnouncementJobTest {

    /** GH 단지 색인처럼 원천이 가진 실행 동안의 상태가 다음 실행으로 넘어가지 않아야 한다. */
    @Test
    void 실행마다_새_정제_원천으로_정제를_시작한다() {
        var refinement = mock(BoardAnnouncementRefinementService.class);
        @SuppressWarnings("unchecked")
        BoardAnnouncementRefinementService.Run<String> run = mock(BoardAnnouncementRefinementService.Run.class);
        when(run.report()).thenReturn(new BoardRefinementReport(0, 0, 0, 0, 0, 0, 0, 0, 0, List.of()));
        var begun = new ArrayList<BoardRefinementSource<String>>();
        when(refinement.begin(any())).thenAnswer(invocation -> {
            begun.add(invocation.getArgument(0));
            return run;
        });
        var job = new BoardAnnouncementJob<>(DataPipelineStep.COLLECT_REFINE_GH_ANNOUNCEMENTS,
                listener -> new ExternalDataCollectionReport("gh-announcement", 0, 0, 1),
                () -> new BoardRefinementSource<String>(AgencyCode.GH, RevisionRule.GH, Function.identity(),
                        keys -> keys, (source, attempt) -> BoardRefinementOutcome.CREATED), refinement);

        job.run();
        job.run();

        assertThat(begun).hasSize(2);
        assertThat(begun.get(0)).isNotSameAs(begun.get(1));
    }
}
