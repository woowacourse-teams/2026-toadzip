package com.toadzip.backend.ingest.kapt.domain;

import java.util.Map;

/** 단지 한 곳의 한 달 공용관리비를 항목과 세부 이름으로 나눈 금액(원). */
public record KaptFeeAmounts(Map<KaptFeeItem, Map<String, Long>> items) {

    public KaptFeeAmounts {
        items = Map.copyOf(items);
    }

    /** 공용관리비가 한 푼도 없는 단지는 없으므로, 0원이면 아직 올리지 않은 달이다. */
    public boolean isPublished() {
        return commonTotal() != 0;
    }

    public long commonTotal() {
        return items.values().stream().flatMap(amounts -> amounts.values().stream()).reduce(0L, Math::addExact);
    }
}
