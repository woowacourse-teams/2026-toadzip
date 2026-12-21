package com.toadzip.backend.ingest.lh.collection.service;

import com.toadzip.backend.ingest.collection.domain.ExternalDataSource;
import com.toadzip.backend.ingest.collection.dto.ExternalDataCollectionReport;
import com.toadzip.backend.ingest.collection.pending.PendingCollectionTargets;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementCollectionCandidateResolver.Candidate;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementSharedRequestCollector.BundleReport;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionScope;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * LH 상세 원천을 최신 LH 공고목록의 임대 공고 기준으로 수집한다. 마이홈 공고 원천은 읽지 않는다.
 * 정기 수집은 종료 정책 안의 공고만, 강제 재조회는 종료 정책과 관계없이 지정한 LH 공고만 받는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LhAnnouncementExternalCollectionService {

    /** 강제 재수집을 지운 뒤로 모든 수집이 예약 수집이다. 지난 메트릭과 이어지도록 태그 값은 그대로 둔다. */
    private static final String MODE = "scheduled";

    private final LhAnnouncementCollectionCandidateResolver candidateResolver;
    private final LhAnnouncementSharedRequestCollector sharedRequests;
    private final MeterRegistry meterRegistry;
    private final PendingCollectionTargets pending;

    public ExternalDataCollectionReport collect(ExternalDataSource targetSource) {
        IngestExecutionScope.requireHeld();
        validateTargetSource(targetSource);
        log.info("{} 수집을 시작합니다.", targetSource.operation());
        List<Candidate> remaining = selectTargets(candidateResolver::resolveCatalogTargets);
        ExternalDataCollectionReport report = collectCandidates(targetSource, remaining);
        log.info(
                "{} 수집을 완료했습니다: storedRowCount={}, failedRequestCount={}, "
                        + "externalApiCallCount={}, skippedRequestCount={}",
                targetSource.operation(),
                report.storedRowCount(),
                report.failedRequestCount(),
                report.externalApiCallCount(),
                report.skippedRequestCount()
        );
        return report;
    }

    /**
     * 상세를 요청 묶음 단위로 받고, 묶음을 다 받을 때마다 listener가 그 묶음의 공고를 이어받는다. 호출 제한이나 실패로
     * 받지 못한 묶음은 대기 상태로 남아 다음 실행이 이어받는다. 증분 수집은 정제까지 마친 뒤 목록 행이 바뀌지 않은 공고를
     * 다시 받지 않는다.
     */
    public BundleReport collectBundles(Consumer<List<Candidate>> listener) {
        IngestExecutionScope.requireHeld();
        Supplier<List<Candidate>> targets = candidateResolver::resolveCatalogTargets;
        if (IngestExecutionScope.isIncrementalCollection()) {
            targets = candidateResolver::resolveIncrementalTargets;
        }
        List<Candidate> remaining = selectTargets(targets);
        if (remaining.isEmpty()) {
            return new BundleReport(
                    ExternalDataCollectionReport.empty(ExternalDataSource.LH_ANNOUNCEMENT_DETAIL.operation()));
        }
        Map<String, List<Candidate>> byRequest = remaining.stream().collect(
                Collectors.groupingBy(Candidate::requestDescription, LinkedHashMap::new, Collectors.toList()));
        IngestExecutionScope.verifyCanContinue();
        IngestExecutionScope.beginWork("LH 공고 수집·정제", "요청", byRequest.size());
        return sharedRequests.collectBundles(List.copyOf(byRequest.values()), listener).withSelectedPanIds(
                remaining.stream().map(Candidate::panId).collect(Collectors.toSet()));
    }

    /** 이번 실행의 후보를 대기 대상으로 기억하고, 앞선 실행이 받지 못해 대기 중인 후보를 보탠다. */
    private List<Candidate> selectTargets(Supplier<List<Candidate>> candidates) {
        Map<String, Candidate> selected = new LinkedHashMap<>();
        measurePreparation(candidates)
                .forEach(candidate -> selected.put(candidate.sourceAnnouncementKey(), candidate));
        pending.rememberAll(ExternalDataSource.LH_ANNOUNCEMENT_DETAIL, selected, 0);
        pending.find(ExternalDataSource.LH_ANNOUNCEMENT_DETAIL).stream()
                .map(target -> pending.read(target, Candidate.class))
                .forEach(candidate -> selected.putIfAbsent(candidate.sourceAnnouncementKey(), candidate));
        return List.copyOf(selected.values());
    }

    private ExternalDataCollectionReport collectCandidates(
            ExternalDataSource targetSource,
            List<Candidate> candidates
    ) {
        if (candidates.isEmpty()) {
            return ExternalDataCollectionReport.empty(targetSource.operation());
        }
        Map<String, List<Candidate>> candidatesByRequest = candidates.stream()
                .collect(Collectors.groupingBy(
                        Candidate::requestDescription, LinkedHashMap::new, Collectors.toList()
                ));
        IngestExecutionScope.verifyCanContinue();
        recordCount(targetSource, "candidates", candidates.size());
        recordCount(targetSource, "requests", candidatesByRequest.size());
        IngestExecutionScope.beginWork(targetSource.operation(), "요청", candidatesByRequest.size());
        return sharedRequests.collect(targetSource, List.copyOf(candidatesByRequest.values()));
    }

    private <T> T measurePreparation(Supplier<T> action) {
        return meterRegistry.timer("ingest.announcement.prepare", "source",
                        ExternalDataSource.LH_ANNOUNCEMENT_DETAIL.name(), "mode", MODE, "phase", "catalog_read")
                .record(action);
    }

    private void recordCount(ExternalDataSource targetSource, String name, int count) {
        meterRegistry.counter("ingest.announcement." + name,
                        "source", targetSource.name(), "mode", MODE, "result", "refresh")
                .increment(count);
    }

    private void validateTargetSource(ExternalDataSource targetSource) {
        if (targetSource != ExternalDataSource.LH_ANNOUNCEMENT_DETAIL) {
            throw new IllegalArgumentException("LH 공고 API가 아닙니다.");
        }
    }
}
