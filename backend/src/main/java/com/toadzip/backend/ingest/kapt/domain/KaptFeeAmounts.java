package com.toadzip.backend.ingest.kapt.domain;

import com.toadzip.backend.housing.maintenance.domain.UsageFees;
import com.toadzip.backend.ingest.kapt.domain.KaptFeeItem.Category;
import java.util.Map;

/** 단지 한 곳의 한 달 관리비를 항목과 세부 이름으로 나눈 금액(원). */
public record KaptFeeAmounts(Map<KaptFeeItem, Map<String, Long>> items) {

    public KaptFeeAmounts {
        items = Map.copyOf(items);
    }

    /** 공용관리비가 한 푼도 없는 단지는 없으므로, 0원이면 아직 올리지 않은 달이다. */
    public boolean isPublished() {
        return commonTotal() != 0;
    }

    public long commonTotal() {
        return totalOf(Category.COMMON);
    }

    public UsageFees usage() {
        return new UsageFees(totalOf(Category.ELECTRICITY), totalOf(Category.WATER), totalOf(Category.HEATING),
                totalOf(Category.OTHER_USAGE));
    }

    private long totalOf(Category category) {
        return items.entrySet().stream().filter(entry -> entry.getKey().category() == category)
                .flatMap(entry -> entry.getValue().values().stream()).reduce(0L, Math::addExact);
    }
}
