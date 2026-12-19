package com.toadzip.backend.housing.fixture;

import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalPriceRange;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 지원을 종료한 마이홈 단지 정제가 단지에 남긴 옛 금액 범위를 넣는다. 코드는 더 이상 이 값을 쓰지 않지만 DB에는 남아 있어
 * 조회가 이 값을 읽지 않는지 확인할 때 쓴다.
 */
public final class LegacyRentalPriceRanges {

    private LegacyRentalPriceRanges() {
    }

    public static void apply(HousingComplex complex, RentalPriceRange range) {
        ReflectionTestUtils.setField(complex, "rentalPriceRange", range);
    }
}
