package com.toadzip.backend.ingest.refinement.service;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionScope;
import com.toadzip.backend.ingest.refinement.domain.AgencyAnnouncementTranslation;
import com.toadzip.backend.ingest.refinement.domain.BoardRefinementOutcome;
import com.toadzip.backend.ingest.refinement.dto.BoardRefinementReport;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementRefiner.Result;
import java.util.List;
import java.util.function.BiConsumer;
import org.springframework.stereotype.Service;

/**
 * 게시판 기관(SH·GH) 공고 정제. 수집이 목록 한 페이지를 처리할 때마다 그 페이지의 원천만 원천마다 한 트랜잭션에서 미확정 공고로 정제한다.
 * 같은 원천이면 두 번째 정제는 아무것도 바꾸지 않는다. 한 원천이 실패하면 그 원천만 되돌리고 다음 원천을 계속한다. 기관이 정하는 것은
 * {@link BoardRefinementSource}로 받는다.
 */
@Service
public class BoardAnnouncementRefinementService {

    private final SourceRefinementRunner runner;
    private final AgencyAnnouncementRefiner refiner;
    private final RevisionLinker revisionLinker;

    public BoardAnnouncementRefinementService(SourceRefinementRunner runner, AgencyAnnouncementRefiner refiner,
            RevisionLinker revisionLinker) {
        this.runner = runner;
        this.refiner = refiner;
        this.revisionLinker = revisionLinker;
    }

    /** 한 번의 실행에서 페이지마다 이어 정제하고 결과를 누적할 정제 실행을 시작한다. */
    public <S> Run<S> begin(BoardRefinementSource<S> source) {
        IngestExecutionScope.requireHeld();
        AgencyCode agency = source.translator().agency();
        return new Run<>(source, runner.begin(agency.name() + " 공고 정제", agency, BoardRefinementOutcome.class));
    }

    public final class Run<S> {

        private final BoardRefinementSource<S> source;
        private final AgencyAnnouncementTranslator<S> translator;
        private final BiConsumer<Announcement, AgencyAnnouncementTranslation> complexObserver;
        private final SourceRefinementRun<BoardRefinementOutcome> run;
        private final BoardRevisionTally revisions = new BoardRevisionTally();
        /** 지금 정제 중인 원천의 집계. 커밋된 뒤에만 실행 집계에 합친다. */
        private BoardRefinementAttempt attempt;

        private Run(BoardRefinementSource<S> source, SourceRefinementRun<BoardRefinementOutcome> run) {
            this.source = source;
            this.translator = source.translator();
            this.complexObserver = source.complexObserver().get();
            this.run = run;
        }

        /** pageKeys는 수집한 게시글 번호다. 저장된 원천이 없는 번호는 건너뛴다. */
        public void refinePage(List<String> pageKeys) {
            run.refineFound(translator.agency().name() + " 페이지 " + pageKeys.getFirst(),
                    () -> source.page().apply(pageKeys), source.sourceKey(), this::refine,
                    (target, outcome) -> revisions.commit(source.sourceKey().apply(target), attempt));
        }

        /** 원천 하나를 번역해 기관 공통 순서로 정제하고, 정제한 공고에 준비 단지 힌트를 맞춘다. */
        private BoardRefinementOutcome refine(S target) {
            attempt = new BoardRefinementAttempt();
            AgencyAnnouncementTranslation translation = translator.translate(target)
                    .orElseThrow(() -> new IllegalArgumentException("공고 값으로 옮길 수 없는 게시판 원천입니다."));
            Result result = refiner.refine(translation, translator.revisionRule());
            BoardRefinementOutcome outcome = attempt.outcomeOf(result);
            if (result.announcement() != null) {
                complexObserver.accept(result.announcement(), translation);
            }
            return outcome;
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
            revisionLinker.relinkUnlinked(run, revisions, translator.revisionRule());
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
