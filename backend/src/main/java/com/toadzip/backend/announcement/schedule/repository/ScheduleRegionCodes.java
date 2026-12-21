package com.toadzip.backend.announcement.schedule.repository;

import com.toadzip.backend.region.domain.RegionCode;
import java.util.Optional;
import java.util.Set;

/**
 * 요청 지역을 {@link ScheduleScope#regions} 범위에 넘길 인자로 바꾼 값. 읍면동이 하나라도 있으면 읍면동 앞 8자리만, 없으면 시군구
 * 코드만 쓴다. 두 값은 쉼표로 이은 문자열이고, 쓰지 않는 쪽은 빈 문자열이다. 이 문자열을 SQL 배열로 푸는 범위는 {@link #scope}가
 * 만든다.
 */
public record ScheduleRegionCodes(String neighborhoodPrefixes, String cityCountyDistrictCodes) {

    private static final String SEPARATOR = ",";

    public static ScheduleRegionCodes of(Set<RegionCode> codes) {
        Optional<Set<String>> prefixes = RegionCode.neighborhoodPrefixes(codes);
        if (prefixes.isPresent()) {
            return new ScheduleRegionCodes(String.join(SEPARATOR, prefixes.get()), "");
        }
        return new ScheduleRegionCodes("", String.join(SEPARATOR, RegionCode.values(codes)));
    }

    /**
     * {@link #of}가 낸 두 문자열을 받는 text SQL 식(인자나 열)으로 요청 지역 범위를 만든다. 빈 문자열은 빈 배열이 되어 그쪽 조건은
     * 아무 단지도 고르지 않는다.
     */
    public static ScheduleScope scope(String neighborhoodPrefixesExpression, String cityCountyDistrictCodesExpression) {
        return ScheduleScope.regions(array(neighborhoodPrefixesExpression), array(cityCountyDistrictCodesExpression));
    }

    private static String array(String textExpression) {
        return "string_to_array(" + textExpression + ", '" + SEPARATOR + "')";
    }
}
