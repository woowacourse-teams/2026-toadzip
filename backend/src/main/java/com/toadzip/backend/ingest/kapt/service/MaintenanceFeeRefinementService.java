package com.toadzip.backend.ingest.kapt.service;

import static java.util.stream.Collectors.toMap;

import com.toadzip.backend.housing.maintenance.domain.MaintenanceFee;
import com.toadzip.backend.housing.maintenance.service.MaintenanceFeeReplacer;
import com.toadzip.backend.ingest.kapt.domain.KaptComplex;
import com.toadzip.backend.ingest.kapt.domain.KaptFeeAmounts;
import com.toadzip.backend.ingest.kapt.dto.MaintenanceFeeRefinementReport;
import com.toadzip.backend.ingest.kapt.repository.KaptStore;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionScope;
import java.time.Clock;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 저장된 K-apt 원천 전체에서 단지 관리비를 다시 만든다. 단지마다 믿을 만한 가장 최근 달을 고른다. */
@Service
@RequiredArgsConstructor
public class MaintenanceFeeRefinementService {

    /** 이보다 오래된 관리비는 지금 내는 금액과 다를 수 있어 보이지 않는다. */
    private static final int OLDEST_MONTHS = 12;

    private final KaptStore store;
    private final KaptComplexLinks links;
    private final MaintenanceFeeReplacer replacer;
    private final Clock clock;

    public MaintenanceFeeRefinementReport refineAll() {
        IngestExecutionScope.requireHeld();
        Map<String, KaptComplex> complexes = store.findAllComplexes().stream()
                .collect(toMap(KaptComplex::getKaptCode, Function.identity()));
        Map<String, Map<YearMonth, KaptFeeAmounts>> published =
                store.findPublishedFeesSince(oldestMonth());
        Map<Long, String> linked = links.findAll();
        Map<Long, MaintenanceFee> fees = new HashMap<>();
        linked.forEach((complexId, kaptCode) -> latest(complexes.get(kaptCode),
                published.getOrDefault(kaptCode, Map.of())).ifPresent(fee -> fees.put(complexId, fee)));
        return new MaintenanceFeeRefinementReport(linked.size(), fees.size(), replacer.replaceAll(fees));
    }

    /** 단지 하나만 다시 만든다. 관리자가 K-apt 단지를 정하면 다음 수집을 기다리지 않고 보이게 한다. */
    void refine(long complexId) {
        Optional.ofNullable(links.findAll().get(complexId)).flatMap(store::findComplex)
                .flatMap(complex -> latest(complex, store.findPublishedFeesSince(complex.getKaptCode(), oldestMonth())))
                .ifPresentOrElse(fee -> replacer.replace(complexId, fee), () -> replacer.clear(complexId));
    }

    private YearMonth oldestMonth() {
        return YearMonth.now(clock).minusMonths(OLDEST_MONTHS);
    }

    private static Optional<MaintenanceFee> latest(KaptComplex complex, Map<YearMonth, KaptFeeAmounts> published) {
        return published.entrySet().stream()
                .map(entry -> new MaintenanceFee(entry.getKey(), entry.getValue().commonTotal(),
                        complex.getExclusiveAreaTotal(), complex.getKaptCode()))
                .filter(MaintenanceFee::isPlausible).findFirst();
    }
}
