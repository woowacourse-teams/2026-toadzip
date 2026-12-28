package com.toadzip.backend.housing.maintenance.domain;

import static java.math.RoundingMode.HALF_UP;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.Objects;

/**
 * 단지 한 곳의 한 달 공용관리비. 공개된 값은 단지 전체 금액이라 전용면적만큼 나눠 한 집의 값을 어림한다.
 *
 * @param commonTotal 청소비·경비비·관리 인건비처럼 단지가 함께 쓰는 공용관리비 전체(원)
 * @param exclusiveAreaTotal 단지 전용면적의 합(㎡)
 * @param sourceKey 관리비를 공개한 곳에서 이 단지를 가리키는 키
 */
public record MaintenanceFee(YearMonth month, long commonTotal, BigDecimal exclusiveAreaTotal, String sourceKey) {

    /** 어림한 값이라 100원 아래는 뜻이 없다. */
    private static final BigDecimal UNIT = BigDecimal.valueOf(100);
    /** 전용면적 1㎡의 한 달 공용관리비가 이 범위를 벗어나면 금액이나 면적이 잘못 공개된 단지로 본다. */
    private static final BigDecimal LEAST_PER_AREA = BigDecimal.valueOf(500);
    private static final BigDecimal MOST_PER_AREA = BigDecimal.valueOf(10_000);
    private static final int AREA_SCALE = 4;

    public MaintenanceFee {
        Objects.requireNonNull(month, "관리비 기준 월은 필수입니다.");
        Objects.requireNonNull(sourceKey, "관리비 원천 키는 필수입니다.");
        if (exclusiveAreaTotal == null || exclusiveAreaTotal.signum() <= 0) {
            throw new IllegalArgumentException("단지 전용면적의 합은 0보다 커야 합니다.");
        }
        exclusiveAreaTotal = exclusiveAreaTotal.setScale(AREA_SCALE, HALF_UP);
    }

    /** 사용자에게 보일 만한 값인지. */
    public boolean isPlausible() {
        BigDecimal common = BigDecimal.valueOf(commonTotal);
        return common.compareTo(LEAST_PER_AREA.multiply(exclusiveAreaTotal)) >= 0
                && common.compareTo(MOST_PER_AREA.multiply(exclusiveAreaTotal)) <= 0;
    }

    /** 전용면적 1㎡의 공용관리비. */
    public long commonFeePerArea() {
        return BigDecimal.valueOf(commonTotal).divide(exclusiveAreaTotal, 0, HALF_UP).longValueExact();
    }

    /** 전용면적이 이만한 집의 공용관리비. */
    public long commonFeeOf(BigDecimal exclusiveArea) {
        return BigDecimal.valueOf(commonTotal).multiply(exclusiveArea)
                .divide(exclusiveAreaTotal.multiply(UNIT), 0, HALF_UP).multiply(UNIT).longValueExact();
    }
}
