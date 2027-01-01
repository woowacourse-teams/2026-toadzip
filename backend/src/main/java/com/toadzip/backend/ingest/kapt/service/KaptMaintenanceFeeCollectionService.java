package com.toadzip.backend.ingest.kapt.service;

import static java.util.stream.Collectors.toMap;

import com.toadzip.backend.ingest.collection.board.service.BoardRequests;
import com.toadzip.backend.ingest.collection.domain.ExternalDataSource;
import com.toadzip.backend.ingest.collection.dto.ExternalDataCollectionReport;
import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import com.toadzip.backend.ingest.collection.service.ExternalDataCallFailureException;
import com.toadzip.backend.ingest.collection.service.ExternalDataOutage;
import com.toadzip.backend.ingest.collection.service.ExternalDataRetryExecutor;
import com.toadzip.backend.ingest.failure.service.ExternalDataFailureRecorder;
import com.toadzip.backend.ingest.kapt.domain.KaptComplex;
import com.toadzip.backend.ingest.kapt.domain.KaptFeeAmounts;
import com.toadzip.backend.ingest.kapt.domain.KaptFeeItem;
import com.toadzip.backend.ingest.kapt.domain.KaptMaintenanceFee;
import com.toadzip.backend.ingest.kapt.repository.KaptClient;
import com.toadzip.backend.ingest.kapt.repository.KaptProperties;
import com.toadzip.backend.ingest.kapt.repository.KaptStore;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionScope;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 두꺼비집 단지에 이어진 K-apt 단지의 관리비를 실행마다 정한 수만큼 받는다. 항목을 모두 받은 단지만 저장한다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class KaptMaintenanceFeeCollectionService {

    /** 관리비는 다음 달에 부과하고 그달 말까지 공개하므로 두 달 전 것이 가장 최근이다. */
    private static final int PUBLISHING_LAG_MONTHS = 2;

    private final KaptClient client;
    private final KaptStore store;
    private final KaptComplexLinks links;
    private final KaptTargets targets;
    private final ExternalDataRetryExecutor retryExecutor;
    private final ExternalDataFailureRecorder failures;
    private final KaptProperties properties;
    private final Clock clock;

    public ExternalDataCollectionReport collect() {
        IngestExecutionScope.requireHeld();
        YearMonth month = YearMonth.now(clock).minusMonths(PUBLISHING_LAG_MONTHS);
        List<String> targets = targets(month);
        BoardRequests requests = new BoardRequests(ExternalDataSource.KAPT_MAINTENANCE_FEE, retryExecutor,
                properties.requestInterval());
        IngestExecutionScope.beginWork("K-apt 관리비 수집", "단지", targets.size());
        int stored = 0;
        int failed = 0;
        for (String kaptCode : targets) {
            if (requests.halted()) {
                break;
            }
            if (collect(kaptCode, month, requests)) {
                stored++;
            }
            else {
                failed++;
            }
            IngestExecutionScope.workCompleted();
        }
        return new ExternalDataCollectionReport(ExternalDataSource.KAPT_MAINTENANCE_FEE.operation(), stored, failed,
                requests.callCount(), targets.size() - stored - failed, requests.rateLimitedCount(), stored);
    }

    private List<String> targets(YearMonth month) {
        Instant now = clock.instant();
        Set<String> linked = new HashSet<>(links.findAll().values());
        Map<String, KaptMaintenanceFee> collected = store.findAllFeesOf(month).stream()
                .collect(toMap(KaptMaintenanceFee::getKaptCode, Function.identity()));
        return targets.choose(ExternalDataSource.KAPT_MAINTENANCE_FEE, store.findAllComplexes().stream()
                .filter(complex -> linked.contains(complex.getKaptCode()) && !complex.isResting(now))
                .map(KaptComplex::getKaptCode)
                .filter(kaptCode -> {
                    KaptMaintenanceFee fee = collected.get(kaptCode);
                    return fee == null || fee.needsCollection(now);
                }), properties.feesPerRun());
    }

    private boolean collect(String kaptCode, YearMonth month, BoardRequests requests) {
        String request = KaptTargets.feeRequest(kaptCode, month);
        Map<KaptFeeItem, Map<String, Long>> items = new EnumMap<>(KaptFeeItem.class);
        try {
            for (KaptFeeItem item : KaptFeeItem.values()) {
                items.put(item, requests.send(KaptTargets.feeItemRequest(kaptCode, month, item),
                        () -> client.fetchFee(kaptCode, month, item)));
            }
        }
        catch (ExternalDataCallFailureException | ExternalDataRequestException exception) {
            failures.record(ExternalDataSource.KAPT_MAINTENANCE_FEE, request, exception, log,
                    "K-apt 관리비를 받지 못했습니다");
            if (!ExternalDataOutage.causedBy(exception)) {
                store.markFailed(kaptCode);
            }
            return false;
        }
        store.saveFee(kaptCode, month, new KaptFeeAmounts(items));
        failures.resolveStartingWith(ExternalDataSource.KAPT_MAINTENANCE_FEE, KaptTargets.request(kaptCode) + ",");
        return true;
    }
}
