package com.toadzip.backend.region.repository;

import java.util.Optional;
import java.util.Set;

@FunctionalInterface
public interface RegionCodeResolver {

    Optional<String> resolve(String provinceCode, String cityCountyDistrictCode);

    default Optional<Set<String>> equivalentProvinceCodes(String provinceCode) {
        return Optional.empty();
    }

    default Optional<Set<String>> equivalentCodes(String regionCode) {
        return Optional.empty();
    }

    default Optional<Set<String>> filterCodes(String regionCode) {
        return equivalentCodes(regionCode);
    }

    /** 법정동 코드가 속한 읍면동 이름("공덕동"). 리까지 적힌 코드도 읍면동으로 읽는다. */
    default Optional<String> neighborhoodName(String legalDongCode) {
        return Optional.empty();
    }

    /**
     * 주소 앞부분의 시도·시군구·읍면동 이름이 가리키는 가장 좁은 지역. 도로명주소는 시군구까지만 읽는다. 등록된 이름으로 시작하지 않으면
     * 비어 있다.
     */
    default Optional<RegionSearchResult> findByAddress(String address) {
        return Optional.empty();
    }

    default boolean isRegisteredProvinceCode(String provinceCode) {
        return false;
    }
}
