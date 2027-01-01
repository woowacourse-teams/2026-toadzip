package com.toadzip.backend.ingest.kapt.service;

import static java.util.stream.Collectors.toMap;

import com.toadzip.backend.ingest.collection.domain.ExternalDataSource;
import com.toadzip.backend.ingest.kapt.domain.KaptComplex;
import com.toadzip.backend.ingest.kapt.domain.KaptInitialComplex;
import com.toadzip.backend.ingest.kapt.domain.KaptMaintenanceFee;
import com.toadzip.backend.ingest.kapt.repository.KaptInitialData;
import com.toadzip.backend.ingest.kapt.repository.KaptStore;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 아직 받지 못한 기본정보와 관리비를 K-apt 자료실 엑셀의 값으로 먼저 채운다. 단지마다 API를 부르면 포털이 호출을 막아 처음 한 번을 받는 데 한
 * 달이 넘게 걸린다. 이미 받은 값은 덮지 않고, 엑셀에 없는 단지와 그 뒤의 달은 API로 받는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class KaptInitialFill {

    private final KaptInitialData data;
    private final KaptStore store;
    private final KaptComplexLinks links;
    private final KaptTargets targets;

    void fillMissing() {
        List<KaptInitialComplex> initial = data.read();
        int infoCount = store.fillMissingInfos(initial);
        Set<String> linked = new HashSet<>(links.findAll().values());
        int feeCount = store.fillMissingFees(
                initial.stream().filter(complex -> linked.contains(complex.kaptCode())).toList());
        resolveFailures(initial);
        if (infoCount + feeCount > 0) {
            log.info("K-apt 자료실 엑셀로 채웠습니다: 기본정보 {}곳, 관리비 {}건", infoCount, feeCount);
        }
    }

    /** 이번에 채운 것이 아니라 저장된 값을 보고 정한다. 앞선 실행이 채운 뒤 멈췄어도 남은 실패를 정리한다. */
    private void resolveFailures(List<KaptInitialComplex> initial) {
        targets.resolveReceived(ExternalDataSource.KAPT_COMPLEX, store.findAllComplexes().stream()
                .filter(complex -> complex.getInfoCollectedAt() != null)
                .collect(toMap(complex -> KaptTargets.request(complex.getKaptCode()),
                        KaptComplex::getInfoCollectedAt)));
        targets.resolveReceived(ExternalDataSource.KAPT_MAINTENANCE_FEE, initial.stream()
                .flatMap(complex -> complex.commonTotals().keySet().stream()).distinct()
                .flatMap(month -> store.findAllFeesOf(month).stream()).filter(KaptMaintenanceFee::isPublished)
                .collect(toMap(fee -> KaptTargets.feeRequest(fee.getKaptCode(), fee.month()),
                        KaptMaintenanceFee::getCollectedAt)));
    }
}
