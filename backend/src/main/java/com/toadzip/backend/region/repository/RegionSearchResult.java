package com.toadzip.backend.region.repository;

public record RegionSearchResult(
        String regionCode,
        String provinceName,
        String districtName,
        String displayName
) {

    /** 이 지역이 속한 시군구 코드. 시도 하나만 가리키는 지역이면 시도 코드다. */
    public String districtCode() {
        return regionCode.substring(0, Math.min(regionCode.length(), 5));
    }
}
