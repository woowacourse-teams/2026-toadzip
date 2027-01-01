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

    /**
     * 시·군·구부터 적은 주소("강남구 도곡로 242") 앞에 시도를 붙인다. 맨 앞 시·군·구 이름이 한 시도에만 있을 때만 붙이고, 여러 시도에
     * 있는 이름("중구")이나 시도부터 적은 주소는 그대로 돌려준다. "광주시"는 뒤에 구가 없으면 경기도 광주시로 본다.
     */
    default String withProvince(String address) {
        return address;
    }

    default boolean isRegisteredProvinceCode(String provinceCode) {
        return false;
    }
}
