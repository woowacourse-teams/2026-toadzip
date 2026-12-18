package com.toadzip.backend.ingest.refinement.service;

import com.toadzip.backend.ingest.pipeline.service.IngestExecutionScope;
import com.toadzip.backend.ingest.refinement.domain.BoardRefinementOutcome;
import com.toadzip.backend.ingest.refinement.dto.BoardRefinementReport;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 게시판 기관(SH·GH) 공고 정제. 수집이 목록 한 페이지를 처리할 때마다 그 페이지의 원천만 원천마다 한 트랜잭션에서 미확정 공고로 정제한다.
 * 같은 원천이면 두 번째 정제는 아무것도 바꾸지 않는다. 한 원천이 실패하면 그 원천만 되돌리고 다음 원천을 계속한다. 기관마다 다른 값은
 * {@link BoardRefinementSource}로 받는다.
 */
@Service
public class BoardAnnouncementRefinementService {

    private final SourceRefinementRunner runner;
    private final RevisionLinker revisionLinker;

    public BoardAnnouncementRefinementService(SourceRefinementRunner runner, RevisionLinker revisionLinker) {
        this.runner = runner;
        this.revisionLinker = revisionLinker;
    }

    /** 한 번의 실행에서 페이지마다 이어 정제하고 결과를 누적할 정제 실행을 시작한다. */
    public <S> Run<S> begin(BoardRefinementSource<S> source) {
        IngestExecutionScope.requireHeld();
        return new Run<>(source,
                runner.begin(source.agency().name() + " 공고 정제", source.agency(), BoardRefinementOutcome.class));
    }

    public final class Run<S> {

        private final BoardRefinementSource<S> source;
        private final SourceRefinementRun<BoardRefinementOutcome> run;
        private final BoardRevisionTally revisions = new BoardRevisionTally();
        /** 지금 정제 중인 원천의 집계. 커밋된 뒤에만 실행 집계에 합친다. */
        private BoardRefinementAttempt attempt;

        private Run(BoardRefinementSource<S> source, SourceRefinementRun<BoardRefinementOutcome> run) {
            this.source = source;
            this.run = run;
        }

        /** pageKeys는 수집한 게시글 번호다. 저장된 원천이 없는 번호는 건너뛴다. */
        public void refinePage(List<String> pageKeys) {
            run.refineFound(source.agency().name() + " 페이지 " + pageKeys.getFirst(),
                    () -> source.page().apply(pageKeys), source.sourceKey(), target -> {
                        attempt = new BoardRefinementAttempt();
                        return source.refiner().apply(target, attempt);
                    }, (target, outcome) -> revisions.commit(source.sourceKey().apply(target), attempt));
        }

        /** 수집이 예외로 멈췄을 때 그때까지 정제하며 본 실패를 실패 목록에 남긴다. */
        public void abandon(RuntimeException stopped) {
            run.recordFailuresAfter(stopped);
        }

        /**
         * 정제 때 원공고를 찾지 못한 정정공고를, 이번 실행에서 원공고가 정제된 뒤 다시 잇고 정제 실패를 실패 목록에 맞춘다.
         * everyRequestRead는 수집이 모든 요청을 실패 없이 읽었는지다.
         */
        public void finish(boolean everyRequestRead) {
            revisionLinker.relinkUnlinked(run, revisions, source.revisionRule());
            run.recordFailures(everyRequestRead);
        }

        public BoardRefinementReport report() {
            return new BoardRefinementReport(run.targetCount(), run.count(BoardRefinementOutcome.CREATED),
                    run.count(BoardRefinementOutcome.UPDATED), run.count(BoardRefinementOutcome.UNCHANGED),
                    run.count(BoardRefinementOutcome.REVIEW_REQUIRED), run.count(BoardRefinementOutcome.TRASHED),
                    revisions.linked(), revisions.unlinked(), run.failedCount(), run.failures());
        }
    }
}
