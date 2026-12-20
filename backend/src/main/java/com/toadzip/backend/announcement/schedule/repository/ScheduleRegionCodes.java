package com.toadzip.backend.announcement.schedule.repository;

import com.toadzip.backend.region.domain.RegionCode;
import java.util.Optional;
import java.util.Set;

/**
 * 요청 지역을 {@link ScheduleScope#regions} 범위에 넘길 인자로 바꾼 값. 읍면동이 하나라도 있으면 읍면동 앞 8자리만, 없으면 시군구
 * 코드만 쓴다. 두 값은 쉼표로 이은 문자열이고, 쓰지 않는 쪽은 빈 문자열이라 SQL의 {@code string_to_array(값, ',')}에서 빈 배열이 된다.
 */
public record ScheduleRegionCodes(String neighborhoodPrefixes, String cityCountyDistrictCodes) {

    public static ScheduleRegionCodes of(Set<RegionCode> codes) {
        Optional<Set<String>> prefixes = RegionCode.neighborhoodPrefixes(codes);
        if (prefixes.isPresent()) {
            return new ScheduleRegionCodes(String.join(",", prefixes.get()), "");
        }
        return new ScheduleRegionCodes("", String.join(",", RegionCode.values(codes)));
    }
}
