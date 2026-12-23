package com.toadzip.backend.ingest.lh.refinement.service;

import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.location.domain.DistrictNames;
import com.toadzip.backend.location.domain.RoadNumberAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 준비 단지 자동 연결(AUTO)의 후보 색인. 휴지통이 아닌 LH 제품 단지를 (주소 키, 공급유형)으로 묶는다. 정제 한 번에 한 번 만든다.
 * 후보가 정확히 하나일 때만 연결한다. 같은 주소·같은 유형의 단지가 둘 이상이면 고르지 않는다. 주소 키에는 시·군이 없어 시·군이 다른
 * 단지는 후보에서 뺀다.
 */
final class LhComplexIndex {

    private final Map<Key, List<HousingComplex>> complexes = new HashMap<>();

    static LhComplexIndex of(List<HousingComplex> stored) {
        LhComplexIndex index = new LhComplexIndex();
        for (HousingComplex complex : stored) {
            if (complex.isAdminDeleted() || complex.getProvider() != AgencyCode.LH || complex.getAddress() == null) {
                continue;
            }
            RoadNumberAddress.parse(complex.getAddress().getRoadAddress()).ifPresent(address -> index.complexes
                    .computeIfAbsent(new Key(address, complex.getSupplyType()), ignored -> new ArrayList<>())
                    .add(complex));
        }
        return index;
    }

    /** 공고 상세 주소와 공고 공급유형이 같은 단지가 하나뿐이면 그 단지 ID. */
    Optional<Long> soleCandidate(String roadAddress, RentalType supplyType) {
        return RoadNumberAddress.parse(roadAddress)
                .map(address -> complexes.getOrDefault(new Key(address, supplyType), List.of()).stream()
                        .filter(complex -> !DistrictNames.differInCity(roadAddress,
                                complex.getAddress().getRoadAddress()))
                        .map(HousingComplex::getId).toList())
                .filter(candidates -> candidates.size() == 1)
                .map(List::getFirst);
    }

    private record Key(RoadNumberAddress address, RentalType supplyType) {
    }
}
