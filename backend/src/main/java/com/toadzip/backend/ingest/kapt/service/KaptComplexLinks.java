package com.toadzip.backend.ingest.kapt.service;

import static java.util.stream.Collectors.toMap;

import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.ingest.kapt.domain.KaptComplex;
import com.toadzip.backend.ingest.kapt.domain.KaptComplexLinker;
import com.toadzip.backend.ingest.kapt.domain.KaptLinkDecision;
import com.toadzip.backend.ingest.kapt.repository.KaptLinkDecisionRepository;
import com.toadzip.backend.ingest.kapt.repository.KaptStore;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 지금 저장된 단지로 두꺼비집 단지와 K-apt 단지를 잇는다. 단지 등록·병합으로도 달라지므로 자동으로 이은 결과는 저장하지 않는다. 관리자가
 * 정한 단지는 그 결정을 따른다.
 */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
class KaptComplexLinks {

    private final HousingComplexRepository complexes;
    private final KaptStore store;
    private final KaptLinkDecisionRepository decisions;

    /** @return 이어진 두꺼비집 단지 ID마다 K-apt 단지 코드 */
    Map<Long, String> findAll() {
        Map<Long, Optional<String>> decided = decisions.findAll().stream()
                .collect(toMap(KaptLinkDecision::housingComplexId, KaptLinkDecision::kaptCode));
        List<HousingComplex> active = activeComplexes();
        List<KaptComplex> kaptComplexes = store.findAllComplexes();
        // 자동 연결은 다른 단지와 견주어 정하므로, 결정한 단지를 빼고 계산하면 결정하지 않은 단지의 연결까지 달라진다.
        Map<Long, String> links = new HashMap<>(KaptComplexLinker.link(
                active.stream().map(KaptComplexLinks::toLinkable).toList(), kaptComplexes));
        links.keySet().removeAll(decided.keySet());
        Set<String> linkable = kaptComplexes.stream().filter(KaptComplex::isDescribed).map(KaptComplex::getKaptCode)
                .collect(Collectors.toSet());
        active.forEach(complex -> decided.getOrDefault(complex.getId(), Optional.empty()).filter(linkable::contains)
                .ifPresent(kaptCode -> links.put(complex.getId(), kaptCode)));
        return links;
    }

    private static KaptComplexLinker.Complex toLinkable(HousingComplex complex) {
        return new KaptComplexLinker.Complex(complex.getId(), complex.getName(),
                complex.getAddress().getCityCountyDistrictCode(), complex.getAddress().getRoadAddress(),
                complex.getTotalHouseholdCount());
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
