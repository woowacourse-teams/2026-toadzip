package com.toadzip.backend.ingest.lh.translation;

/** LH 상세가 알려 준 준비 단지 힌트. 같은 단지 상세 행 가운데 주소·세대수가 있는 첫 값이고, 없으면 null이다. */
public record LhDetailComplex(String name, String roadAddress, Integer totalHouseholdCount) {
}
