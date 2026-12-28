package com.toadzip.backend.ingest.kapt.service;

import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.ingest.kapt.domain.KaptComplexLinker;
import com.toadzip.backend.ingest.kapt.repository.KaptStore;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 지금 저장된 단지로 두꺼비집 단지와 K-apt 단지를 잇는다. 단지 등록·병합으로도 달라지므로 결과를 저장하지 않는다. */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
class KaptComplexLinks {

    private final HousingComplexRepository complexes;
    private final KaptStore store;

    /** @return 이어진 두꺼비집 단지 ID마다 K-apt 단지 코드 */
    Map<Long, String> findAll() {
        return KaptComplexLinker.link(activeComplexes().stream().map(complex -> new KaptComplexLinker.Complex(
                complex.getId(), complex.getName(), complex.getAddress().getCityCountyDistrictCode(),
                complex.getAddress().getRoadAddress(), complex.getTotalHouseholdCount())).toList(),
                store.findAllComplexes());
    }

    Set<String> legalDongCodes() {
        return activeComplexes().stream().map(complex -> complex.getAddress().getLegalDongCode())
                .collect(Collectors.toSet());
    }

    private List<HousingComplex> activeComplexes() {
        return complexes.findAll().stream()
                .filter(complex -> !complex.isAdminDeleted() && complex.getAddress() != null).toList();
    }
}
