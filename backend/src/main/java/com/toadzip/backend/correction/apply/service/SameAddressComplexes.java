package com.toadzip.backend.correction.apply.service;

import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.location.domain.JusoAddress;
import com.toadzip.backend.location.domain.RoadNumberAddress;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * PDF 보정에서 공고 단지와 같은 곳의 기존 단지. LH 정제의 공고 단지 자동 연결(AUTO)과 같은 기준으로, 주소의 (시도, 도로명, 건물번호)와
 * 공급유형이 맞는({@link RentalType#recruits}) 휴지통 밖 단지다. 주소는 공고문 단지 개요 주소와 원천 도로명주소를 함께 받고, 어느 쪽에서 찾았든 한 번만 센다.
 * 공고문이 건설위치를 지번(학익동 757)으로만 적었으면 주소 검색으로 필지 하나를 찾아 뒀을 때만({@link LotParcels}) 그 필지(PNU)와 그
 * 필지의 도로명주소로 찾는다. 번지가 없는 주소(동 단위·준공 전 블록)는 같은 곳을 가리킬 수 없어 찾지 않는다. 기관(공급자)은 비교하지
 * 않는다. 같은 단지가 수집 경로에 따라 공급자 '기타'로 저장된 경우가 있어서다.
 */
@Component
@RequiredArgsConstructor
class SameAddressComplexes {
    private final HousingComplexRepository complexes;

    /**
     * 같은 곳에서 찾은 단지. searched는 주소 하나라도 한 곳(도로명 건물번호, 또는 주소 검색으로 찾은 필지 하나)으로 정해 찾아봤는지다.
     * false면 등록된 단지가 없다고 말할 근거가 없다(주소 없음, 번지 없는 주소, 주소 검색 실패, 필지를 하나로 정하지 못함).
     */
    record Found(List<HousingComplex> complexes, boolean searched) {
        static final Found NONE = new Found(List.of(), false);
    }

    /** 후보가 정확히 하나일 때만 관리자 선택 없이 잇는다. 둘 이상이면 관리자가 고른다. parcels는 지번 주소마다 찾아 둔 필지다. */
    Found find(Collection<String> addresses, RentalType supplyType, LotParcels parcels) {
        Map<Long, HousingComplex> found = new LinkedHashMap<>();
        boolean searched = false;
        for (String address : addresses.stream().filter(Objects::nonNull).distinct().toList()) {
            Optional<RoadNumberAddress> road = RoadNumberAddress.parse(address);
            if (road.isPresent()) {
                searched = true;
                byRoad(road.get(), supplyType).forEach(complex -> found.putIfAbsent(complex.getId(), complex));
                continue;
            }
            Optional<JusoAddress> parcel = parcels.at(address);
            if (parcel.isEmpty()) {
                continue;
            }
            searched = true;
            complexes.findAllByPnu(parcel.get().pnu()).stream().filter(complex -> recruits(supplyType, complex))
                    .forEach(complex -> found.putIfAbsent(complex.getId(), complex));
            RoadNumberAddress.parse(parcel.get().roadAddress()).ifPresent(key -> byRoad(key, supplyType)
                    .forEach(complex -> found.putIfAbsent(complex.getId(), complex)));
        }
        return new Found(List.copyOf(found.values()), searched);
    }

    private List<HousingComplex> byRoad(RoadNumberAddress key, RentalType supplyType) {
        return complexes.findAllActiveByRoad(key.road()).stream()
                .filter(complex -> recruits(supplyType, complex) && complex.getAddress() != null
                        && RoadNumberAddress.parse(complex.getAddress().getRoadAddress()).equals(Optional.of(key)))
                .toList();
    }

    private static boolean recruits(RentalType supplyType, HousingComplex complex) {
        return supplyType != null && supplyType.recruits(complex.getSupplyType());
    }
}
