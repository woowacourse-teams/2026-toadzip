package com.toadzip.backend.region.domain;

import com.toadzip.backend.region.exception.InvalidRegionCodeException;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 시도(2자리)·시군구(5자리)·읍면동(10자리) 지역 코드. 읍면동은 단지의 법정동 코드와 앞 8자리로 비교한다.
 * 단지 주소가 읍면동 아래 리까지 적힌 코드(끝 두 자리)일 수 있어서다.
 */
public record RegionCode(String value) {

    private static final Pattern FORMAT = Pattern.compile("[0-9]{2}|[0-9]{5}|[0-9]{10}");
    private static final int NEIGHBORHOOD_LENGTH = 10;
    private static final int NEIGHBORHOOD_PREFIX_LENGTH = 8;
    private static final String NEIGHBORHOOD_SUFFIX = "00";

    public RegionCode {
        if (value == null || !FORMAT.matcher(value).matches()) {
            throw new InvalidRegionCodeException();
        }
    }

    public static RegionCode of(String value) {
        return new RegionCode(value);
    }

    public static Set<RegionCode> setOf(Collection<String> values) {
        return values.stream().map(RegionCode::new).collect(Collectors.toUnmodifiableSet());
    }

    public static Set<String> values(Collection<RegionCode> codes) {
        return codes.stream().map(RegionCode::value).collect(Collectors.toUnmodifiableSet());
    }

    /**
     * 읍면동 코드가 하나라도 있으면 그 코드들의 법정동 앞 8자리. 없으면 시군구 코드로 비교해야 하므로 비어 있다.
     * 선택한 지역을 푼 집합은 읍면동만이거나 시군구만이다. 둘이 섞이면 시군구 코드는 여기서 빠진다.
     */
    public static Optional<Set<String>> neighborhoodPrefixes(Collection<RegionCode> codes) {
        Set<String> prefixes = codes.stream().filter(RegionCode::isNeighborhood)
                .map(RegionCode::neighborhoodPrefix).collect(Collectors.toUnmodifiableSet());
        if (prefixes.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(prefixes);
    }

    public boolean isNeighborhood() {
        return value.length() == NEIGHBORHOOD_LENGTH;
    }

    /** 읍면동 아래 리까지 적힌 코드(끝 두 자리가 00이 아님)인지. 지역 선택은 읍면동까지만 받는다. */
    public boolean isBelowNeighborhood() {
        return isNeighborhood() && !value.endsWith(NEIGHBORHOOD_SUFFIX);
    }

    /** 이 지역이 주어진 법정동 코드·시군구 코드의 주소를 포함하는지. 읍면동이 아니면 시군구 코드가 같아야 한다. */
    public boolean contains(String legalDongCode, String cityCountyDistrictCode) {
        if (isNeighborhood()) {
            return legalDongCode.startsWith(neighborhoodPrefix());
        }
        return value.equals(cityCountyDistrictCode);
    }

    private String neighborhoodPrefix() {
        return value.substring(0, NEIGHBORHOOD_PREFIX_LENGTH);
    }
}
