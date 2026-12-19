package com.toadzip.backend.ingest.refinement.service;

import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.domain.SourceRefinementFailure;
import com.toadzip.backend.ingest.refinement.domain.RefinementOutcome;
import com.toadzip.backend.writeownership.exception.WriteOwnershipLostException;
import com.toadzip.backend.ingest.pipeline.service.DataPipelineFailure;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionScope;
import com.toadzip.backend.writeownership.service.WriteOwnershipGuard;
import com.toadzip.backend.ingest.refinement.domain.AnnouncementRefinementFailure;
import com.toadzip.backend.ingest.refinement.domain.AnnouncementRefinementFailureReason;
import com.toadzip.backend.ingest.refinement.repository.AnnouncementRefinementFailureStore;
import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 한 번의 실행 동안 여러 번에 나눠 받은 원천을 정제하고 결과를 누적한다. 원천마다 따로 커밋해 한 원천의 실패가 앞서 정제한
 * 공고를 되돌리지 않게 하고, 원천 하나가 실패하면 기록한 뒤 다음 원천을 계속한다. 실행 소유권을 잃은 경우만은 실패로 삼키지
 * 않고 그대로 던져 실행을 멈춘다. 기록한 실패는 실행을 마칠 때 {@link #recordFailures()}로 실패 검토 목록에 맞춘다.
 */
@Slf4j
public final class SourceRefinementRun {

    private static final int MAX_STORED_DETAIL_LENGTH = 1000;

    private final String label;
    private final AgencyCode provider;
    /** 실패 기록의 원천 키에서 그 원천을 따르는 공고의 원천 키를 만든다. */
    private final UnaryOperator<String> announcementKey;
    private final TransactionTemplate transactions;
    private final WriteOwnershipGuard ownershipGuard;
    private final AnnouncementRefinementFailureStore failureStore;
    private final Clock clock;
    private final Map<RefinementOutcome, Integer> outcomes = new EnumMap<>(RefinementOutcome.class);
    private final List<SourceRefinementFailure> failures = new ArrayList<>();
    /** 성공·실패와 상관없이 이번 실행이 다룬 원천·묶음 키. 이 키의 지난 실패만 해결로 바꿀 수 있다. */
    private final Set<String> attemptedKeys = new LinkedHashSet<>();
    private final List<AnnouncementRefinementFailure> observedFailures = new ArrayList<>();
    private int targetCount;
    private boolean reportsProgress;

    SourceRefinementRun(String label, AgencyCode provider,
            UnaryOperator<String> announcementKey, TransactionTemplate transactions,
            WriteOwnershipGuard ownershipGuard, AnnouncementRefinementFailureStore failureStore, Clock clock) {
        this.label = label;
        this.provider = provider;
        this.announcementKey = announcementKey;
        this.transactions = transactions;
        this.ownershipGuard = ownershipGuard;
        this.failureStore = failureStore;
        this.clock = clock;
    }

    /**
     * 정제할 원천을 읽는 일까지 원천 정제와 같은 규칙으로 돌린다. 읽다 실패하면 {@code lookupKey}로 실패를 기록하고 이번 묶음은
     * 건너뛰어, 이미 받은 수집 결과가 보고서와 함께 남게 한다. 읽기는 원천마다 쓰는 트랜잭션과 같은 방식으로 열어 필요한 준비도
     * 한 곳에서 한다.
     */
    public <S> void refineFound(String lookupKey, Supplier<List<S>> lookup, Function<S, String> sourceKey,
            Function<S, RefinementOutcome> refiner) {
        refineFound(lookupKey, lookup, sourceKey, refiner, (source, outcome) -> { });
    }

    public <S> void refineFound(String lookupKey, Supplier<List<S>> lookup, Function<S, String> sourceKey,
            Function<S, RefinementOutcome> refiner, BiConsumer<S, RefinementOutcome> committed) {
        List<S> sources = attempt(lookupKey, AnnouncementRefinementFailureReason.SOURCE_LOOKUP_FAILED, lookup)
                .orElse(List.of());
        refine(sources, sourceKey, refiner, committed);
    }

    /** {@link #refineFound}의 {@link #apply} 판이다. 대상을 읽다 실패하면 {@code lookupKey}로 실패를 기록하고 건너뛴다. */
    public <S> int applyFound(String lookupKey, Supplier<List<S>> lookup, Function<S, String> sourceKey,
            Predicate<S> work, Consumer<S> committed) {
        return apply(attempt(lookupKey, AnnouncementRefinementFailureReason.SOURCE_LOOKUP_FAILED, lookup)
                .orElse(List.of()), sourceKey, work, committed);
    }

    /** 원천 하나를 마칠 때마다 실행 진행률에 알린다. 정제할 원천 수를 미리 알리는 전체 정제가 쓴다. */
    public SourceRefinementRun reportingProgress() {
        reportsProgress = true;
        return this;
    }

    /** 주어진 원천을 차례로 정제한다. 호출하는 쪽이 정제 순서에 맞게 정렬해 넘긴다. */
    public <S> void refine(List<S> sources, Function<S, String> sourceKey, Function<S, RefinementOutcome> refiner) {
        refine(sources, sourceKey, refiner, (source, outcome) -> { });
    }

    /**
     * {@code committed}는 원천의 트랜잭션이 커밋된 뒤에만 부른다. 커밋 때 실패해 되돌아간 원천의 집계를 남기지 않으려는
     * 호출자가 쓴다.
     */
    public <S> void refine(List<S> sources, Function<S, String> sourceKey, Function<S, RefinementOutcome> refiner,
            BiConsumer<S, RefinementOutcome> committed) {
        for (S source : sources) {
            targetCount++;
            try {
                attempt(sourceKey.apply(source), AnnouncementRefinementFailureReason.SOURCE_REFINEMENT_FAILED,
                        () -> refiner.apply(source)).ifPresent(outcome -> {
                    outcomes.merge(outcome, 1, Integer::sum);
                    committed.accept(source, outcome);
                });
            }
            finally {
                if (reportsProgress) {
                    IngestExecutionScope.workCompleted();
                }
            }
        }
    }

    /**
     * 정제 결과로 세지 않는 후속 작업(마무리 재연결)을 같은 규칙으로 돌린다. 원천마다 따로 커밋하고, 실패는 정제 실패와
     * 함께 기록한다. 작업이 true를 돌려준 수를 반환하고, 그 원천마다 커밋 뒤 {@code committed}를 부른다.
     */
    public <S> int apply(List<S> sources, Function<S, String> sourceKey, Predicate<S> work) {
        return apply(sources, sourceKey, work, source -> { });
    }

    public <S> int apply(List<S> sources, Function<S, String> sourceKey, Predicate<S> work, Consumer<S> committed) {
        int applied = 0;
        for (S source : sources) {
            if (attempt(sourceKey.apply(source), AnnouncementRefinementFailureReason.SOURCE_REFINEMENT_FAILED,
                    () -> work.test(source)).orElse(false)) {
                applied++;
                committed.accept(source);
            }
        }
        return applied;
    }

    /**
     * 이번 실행에서 기록한 실패를 실패 검토 목록에 맞춘다. 이 기관에서 이번에 다룬 키의 지난 실패 중 다시 나오지 않은 것만 해결로
     * 바꾸고, 다른 기관이나 이번에 다루지 않은 원천의 실패는 그대로 둔다. 실행을 마칠 때 한 번 부른다.
     */
    public void recordFailures() {
        recordFailures(true);
    }

    /**
     * everyRequestRead는 정제할 원천을 고른 수집이 모든 요청을 실패 없이 읽었는지다. 아니면(호출 제한·상한이나 요청 실패로
     * 일부만 읽음) 읽지 않은 묶음이 있을 수 있어 이번에 다룬 키의 실패만 맞춘다.
     */
    public void recordFailures(boolean everyRequestRead) {
        transactions.executeWithoutResult(status -> {
            ownershipGuard.verifyWrite();
            UUID executionId = IngestExecutionScope.currentExecutionId().orElse(null);
            if (everyRequestRead) {
                failureStore.reconcile(provider, Set.copyOf(attemptedKeys), List.copyOf(observedFailures), executionId);
            }
            else {
                failureStore.reconcileStopped(provider, Set.copyOf(attemptedKeys), List.copyOf(observedFailures),
                        executionId);
            }
        });
    }

    /**
     * 수집이 예외로 멈춘 실행에서 그때까지 본 실패를 기록한다. 기록마저 실패하면(실행 잠금을 잃은 경우 등) 멈춘 원인을 가리지
     * 않도록 그 예외에 덧붙인다.
     */
    public void recordFailuresAfter(RuntimeException stopped) {
        try {
            recordFailures(false);
        }
        catch (RuntimeException recording) {
            stopped.addSuppressed(recording);
        }
    }

    private <T> Optional<T> attempt(String sourceKey, AnnouncementRefinementFailureReason reason, Supplier<T> work) {
        IngestExecutionScope.checkStopRequested();
        attemptedKeys.add(sourceKey);
        try {
            return Optional.ofNullable(transactions.execute(status -> {
                ownershipGuard.verifyWrite();
                return work.get();
            }));
        }
        catch (WriteOwnershipLostException lost) {
            throw lost;
        }
        catch (RuntimeException failure) {
            SourceRefinementFailure reported = SourceRefinementFailure.of(sourceKey, failure);
            failures.add(reported);
            // 묶음 읽기 실패의 키는 원천 하나를 가리키지 않아 따르는 공고가 없다.
            String followedKey = reason == AnnouncementRefinementFailureReason.SOURCE_REFINEMENT_FAILED
                    ? announcementKey.apply(sourceKey) : null;
            observedFailures.add(AnnouncementRefinementFailure.observed(provider, sourceKey, followedKey, reason,
                    storedDetail(reported, failure), clock.instant()));
            log.warn("{}에 실패했습니다. sourceKey={}", label, sourceKey, failure);
            return Optional.empty();
        }
    }

    /** 보고서 설명 뒤에 예외 종류(외부 기관 오류면 비밀값을 가린 그 메시지)를 붙여, 실패 목록에서 원인을 가늠하게 한다. */
    private static String storedDetail(SourceRefinementFailure reported, RuntimeException failure) {
        String detail = reported.detail() + " 원인: " + DataPipelineFailure.of(failure).detail();
        return detail.substring(0, Math.min(detail.length(), MAX_STORED_DETAIL_LENGTH));
    }

    public int targetCount() {
        return targetCount;
    }

    public int count(RefinementOutcome outcome) {
        return outcomes.getOrDefault(outcome, 0);
    }

    public int failedCount() {
        return failures.size();
    }

    public List<SourceRefinementFailure> failures() {
        return List.copyOf(failures);
    }
}
