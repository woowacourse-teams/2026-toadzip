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
public final class LhComplexIndex {

    private final Map<Key, List<HousingComplex>> complexes = new HashMap<>();
    private final Map<NameKey, List<HousingComplex>> namesakes = new HashMap<>();

    public static LhComplexIndex of(List<HousingComplex> stored) {
        LhComplexIndex index = new LhComplexIndex();
        for (HousingComplex complex : stored) {
            if (complex.isAdminDeleted() || complex.getProvider() != AgencyCode.LH || complex.getAddress() == null) {
                continue;
            }
            RoadNumberAddress.parse(complex.getAddress().getRoadAddress()).ifPresent(address -> index.complexes
                    .computeIfAbsent(new Key(address, complex.getSupplyType()), ignored -> new ArrayList<>())
                    .add(complex));
            index.namesakes.computeIfAbsent(NameKey.of(complex.getName(), complex.getSupplyType()),
                    ignored -> new ArrayList<>()).add(complex);
        }
        return index;
    }

    /** 공고 상세 주소와 공고 공급유형이 같은 단지가 하나뿐이면 그 단지 ID. */
    public Optional<Long> soleCandidate(String roadAddress, RentalType supplyType) {
        return RoadNumberAddress.parse(roadAddress)
                .map(address -> complexes.getOrDefault(new Key(address, supplyType), List.of()).stream()
                        .filter(complex -> !DistrictNames.differInCity(roadAddress,
                                complex.getAddress().getRoadAddress()))
                        .map(HousingComplex::getId).toList())
                .filter(candidates -> candidates.size() == 1)
                .map(List::getFirst);
    }

    /**
     * LH가 같은 이름을 붙인 단지가 같은 시도·시군에 하나뿐이면 그 단지 ID. 준공 전 공고는 지번만 적어 주소로 찾지 못한다.
     */
    public Optional<Long> soleNamesake(String name, String address, RentalType supplyType) {
        Optional<String> province = RoadNumberAddress.province(address);
        List<Long> found = namesakes.getOrDefault(NameKey.of(name, supplyType), List.of()).stream()
                .filter(complex -> province.isPresent()
                        && province.equals(RoadNumberAddress.province(complex.getAddress().getRoadAddress()))
                        && !DistrictNames.differInCity(address, complex.getAddress().getRoadAddress()))
                .map(HousingComplex::getId).toList();
        return found.stream().findFirst().filter(ignored -> found.size() == 1);
    }

    private record Key(RoadNumberAddress address, RentalType supplyType) {
    }

    private record NameKey(String name, RentalType supplyType) {

        private static NameKey of(String name, RentalType supplyType) {
            return new NameKey(name.replaceAll("\\s+", ""), supplyType);
        }
    }
}
