package com.toadzip.backend.ingest.kapt.domain;

import java.math.BigDecimal;

/**
 * 공동주택 기본정보에서 쓰는 값.
 *
 * @param roadAddress 도로명주소. 두 곳이면 쉼표로 이어져 있고 없으면 빈 문자열이다.
 * @param householdCount 세대수({@code hoCnt}). {@code kaptdaCnt}는 임대 단지에서 실제보다 큰 곳이 있어 쓰지 않는다.
 * @param exclusiveAreaTotal 전용면적의 합({@code privArea}). 관리비부과면적({@code kaptMarea})은 공용면적까지 더한 값이다.
 */
public record KaptBasicInfo(String roadAddress, int householdCount, BigDecimal exclusiveAreaTotal) {
}
