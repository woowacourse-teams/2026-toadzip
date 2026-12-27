package com.toadzip.backend.search.domain;

import java.util.Map;

/**
 * 검색창과 공고문에 흔히 적지만 정식 이름에 그대로 들어 있지 않은 시·도 이름. '서울'이나 '전남'처럼 정식 이름의 일부면 적지 않는다.
 * '광주시'와 '제주시'는 같은 이름의 시가 따로 있어 시·도로 읽지 않는다.
 */
public final class ProvinceAlias {

    private static final Map<String, String> OFFICIAL_NAMES = Map.ofEntries(
            Map.entry("서울시", "서울특별시"), Map.entry("부산시", "부산광역시"), Map.entry("대구시", "대구광역시"),
            Map.entry("인천시", "인천광역시"), Map.entry("대전시", "대전광역시"), Map.entry("울산시", "울산광역시"),
            Map.entry("세종시", "세종특별자치시"), Map.entry("광주광역시", "전남광주통합특별시"),
            Map.entry("전라남도", "전남광주통합특별시"), Map.entry("전라북도", "전북특별자치도"),
            Map.entry("강원도", "강원특별자치도"), Map.entry("제주도", "제주특별자치도"),
            Map.entry("충북", "충청북도"), Map.entry("충남", "충청남도"),
            Map.entry("경북", "경상북도"), Map.entry("경남", "경상남도"));

    private ProvinceAlias() {
    }

    public static String officialName(String word) {
        return OFFICIAL_NAMES.getOrDefault(word, word);
    }
}
