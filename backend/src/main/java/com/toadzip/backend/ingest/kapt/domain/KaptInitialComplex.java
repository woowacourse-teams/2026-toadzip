package com.toadzip.backend.ingest.kapt.domain;

import java.time.YearMonth;
import java.util.Map;

/**
 * K-apt 자료실 엑셀에서 뽑은 단지 한 곳의 처음 채울 값.
 *
 * @param commonTotals 달마다 공용관리비 합계(원). 엑셀에 금액이 없는 달은 들어 있지 않다.
 */
public record KaptInitialComplex(String kaptCode, KaptBasicInfo info, Map<YearMonth, Long> commonTotals) {

    public KaptInitialComplex {
        commonTotals = Map.copyOf(commonTotals);
    }
}
