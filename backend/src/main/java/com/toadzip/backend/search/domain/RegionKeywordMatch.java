package com.toadzip.backend.search.domain;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 지역 검색 규칙: 여러 단어로 찾으면 모든 단어에 걸린 지역만 남기고, 자기 이름으로 걸린 지역을 상위 지역 이름으로
 * 걸린 지역보다 앞에 둔다. 지역 코드는 2자리 시도, 5자리 시군구, 10자리 읍면동이다.
 */
public final class RegionKeywordMatch {
    private static final int PROVINCE_CODE_LENGTH = 2;
    private static final int NEIGHBORHOOD_CODE_LENGTH = 10;
    private static final String WHOLE_PROVINCE_SUFFIX = " 전체";

    private RegionKeywordMatch() {
    }

    /** 단어별로 찾은 지역 목록에서 모든 단어에 걸린 지역만 남긴다. 단어가 없으면 비어 있다. */
    public static <T> List<T> matchingAllTokens(List<List<T>> matchesByToken, Function<T, String> regionCode) {
        Set<String> matchingCodes = null;
        Map<String, T> regions = new LinkedHashMap<>();
        for (List<T> matches : matchesByToken) {
            Set<String> tokenCodes = matches.stream().map(regionCode).collect(Collectors.toSet());
            matches.forEach(region -> regions.put(regionCode.apply(region), region));
            if (matchingCodes == null) {
                matchingCodes = new HashSet<>(tokenCodes);
            } else {
                matchingCodes.retainAll(tokenCodes);
            }
        }
        if (matchingCodes == null) {
            return List.of();
        }
        return matchingCodes.stream().map(regions::get).filter(Objects::nonNull).toList();
    }

    /**
     * 지역 자신의 이름이 검색어의 한 단어로 시작하는가. '수원'에 '수원시'는 맞고 '가수원동'과 '수원시 장안구'는 아니다.
     * 시도는 '전남광주통합특별시'처럼 합쳐진 이름이 있어 단어가 이름 가운데에 있어도 맞다.
     */
    static boolean isNamedBy(SearchMatch match, String regionCode, String displayName) {
        String name = ownName(displayName);
        if (regionCode.length() == PROVINCE_CODE_LENGTH) {
            return match.tokens().stream().anyMatch(name::contains);
        }
        return match.tokens().stream().anyMatch(name::startsWith);
    }

    private static String ownName(String displayName) {
        String fullName = displayName;
        if (fullName.endsWith(WHOLE_PROVINCE_SUFFIX)) {
            fullName = fullName.substring(0, fullName.length() - WHOLE_PROVINCE_SUFFIX.length());
        }
        return fullName.substring(fullName.lastIndexOf(' ') + 1);
    }

    public static boolean isNeighborhood(String regionCode) {
        return regionCode.length() == NEIGHBORHOOD_CODE_LENGTH;
    }
}
