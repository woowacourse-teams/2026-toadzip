package com.toadzip.backend.search.domain;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 지역 검색 규칙: 여러 단어로 찾으면 모든 단어에 걸린 지역만 남기고, 10자리 지역 코드는 읍면동이다. */
public final class RegionKeywordMatch {
    private static final int NEIGHBORHOOD_CODE_LENGTH = 10;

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

    public static boolean isNeighborhood(String regionCode) {
        return regionCode.length() == NEIGHBORHOOD_CODE_LENGTH;
    }
}
