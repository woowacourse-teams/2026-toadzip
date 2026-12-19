package com.toadzip.backend.ingest.refinement.service;

import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.ingest.refinement.domain.RefinementOutcome;
import com.toadzip.backend.ingest.refinement.dto.AnnouncementRefinementReport;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 한 기관의 공고 정제 실행 하나. 원천마다 한 트랜잭션에서 정제하고, 결과와 정정 연결을 커밋된 원천만 집계하고, 정제 때 원공고를 찾지
 * 못한 정정·취소공고를 실행 끝에서 다시 잇고, 보고서를 만든다. 이 흐름은 기관 공통이고, 기관이 정하는 것은 어떤 원천을 어떤 순서로
 * 읽는지와 원천 하나를 정제하는 함수뿐이다. {@link SourceRefinementRunner#begin}으로 시작한다.
 *
 * @param <S> 이 기관이 저장한 원천 하나
 */
public final class AgencyRefinementRun<S> {

    private final SourceRefinementRun<RefinementOutcome> run;
    private final Function<S, String> failureKey;
    private final Runnable committed;
    private final RevisionTally revisions = new RevisionTally();
    /** 지금 정제 중인 원천의 집계. 커밋된 뒤에만 실행 집계에 합친다. */
    private RefinementAttempt attempt;

    AgencyRefinementRun(SourceRefinementRun<RefinementOutcome> run, Function<S, String> failureKey,
            Runnable committed) {
        this.run = run;
        this.failureKey = failureKey;
        this.committed = committed;
    }

    /** 원천 하나를 마칠 때마다 실행 진행률에 알린다. 정제할 원천 수를 미리 알리는 전체 정제가 쓴다. */
    public AgencyRefinementRun<S> reportingProgress() {
        run.reportingProgress();
        return this;
    }

    /** 이미 읽은 원천을 차례로 정제한다. 호출하는 쪽이 정제 순서에 맞게 정렬해 넘긴다. */
    public void refine(List<S> targets, BiFunction<S, RefinementAttempt, RefinementOutcome> refiner) {
        run.refine(targets, failureKey, target -> attempt(target, refiner), (target, outcome) -> commit());
    }

    /** 정제할 원천을 읽는 일까지 원천 정제와 같은 규칙으로 돌려, 읽다 실패해도 이미 받은 수집 결과를 잃지 않는다. */
    public void refineFound(String lookupKey, Supplier<List<S>> lookup,
            BiFunction<S, RefinementAttempt, RefinementOutcome> refiner) {
        run.refineFound(lookupKey, lookup, failureKey, target -> attempt(target, refiner),
                (target, outcome) -> commit());
    }

    /**
     * 정제 때 원공고를 하나로 정하지 못한 정정·취소공고를, 이번 실행에서 원공고가 정제된 뒤 다시 정제해 잇는다. 공고마다 따로 커밋하고,
     * 처음 정제에서 센 결과(만든·바뀐·보류)는 다시 세지 않는다. reread는 그 공고들의 원천 키로 원천을 다시 읽는다.
     */
    public void relinkUnlinked(String lookupKey, Function<List<SourceKey>, List<S>> reread,
            BiFunction<S, RefinementAttempt, RefinementOutcome> refiner) {
        List<SourceKey> keys = revisions.unlinkedKeys();
        if (keys.isEmpty()) {
            return;
        }
        run.applyFound(lookupKey, () -> reread.apply(keys), failureKey, target -> {
            attempt(target, refiner);
            return true;
        }, target -> commit());
    }

    private RefinementOutcome attempt(S target, BiFunction<S, RefinementAttempt, RefinementOutcome> refiner) {
        attempt = new RefinementAttempt();
        return refiner.apply(target, attempt);
    }

    private void commit() {
        revisions.commit(attempt);
        committed.run();
    }

    /** 이번 실행의 정제 실패를 실패 목록에 맞춘다. everyRequestRead는 수집이 모든 요청을 실패 없이 읽었는지다. */
    public void recordFailures(boolean everyRequestRead) {
        run.recordFailures(everyRequestRead);
    }

    /** 수집이 예외로 멈췄을 때 그때까지 정제하며 본 실패를 실패 목록에 남긴다. */
    public void abandon(RuntimeException stopped) {
        run.recordFailuresAfter(stopped);
    }

    public AnnouncementRefinementReport report() {
        Map<String, Integer> held = new TreeMap<>();
        Arrays.stream(RefinementOutcome.values()).filter(RefinementOutcome::isHeld)
                .filter(outcome -> run.count(outcome) > 0)
                .forEach(outcome -> held.put(outcome.name(), run.count(outcome)));
        return new AnnouncementRefinementReport(run.targetCount(), run.count(RefinementOutcome.CREATED),
                run.count(RefinementOutcome.UPDATED), run.count(RefinementOutcome.UNCHANGED),
                run.count(RefinementOutcome.REVIEW_REQUIRED), run.count(RefinementOutcome.TRASHED), held,
                revisions.linked(), revisions.unlinked(), run.failedCount(), run.failures(), null);
    }
}
