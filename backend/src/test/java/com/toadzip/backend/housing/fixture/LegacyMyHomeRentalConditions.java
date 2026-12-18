package com.toadzip.backend.housing.fixture;

import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.domain.MyHomeRentalCondition;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 지원을 종료한 마이홈 단지 정제가 남긴 기본 임대조건을 주택형에 넣는다. 코드는 더 이상 이 값을 쓰지 않지만 DB에는 남아 있어
 * 조회·화면 응답이 그대로 읽는지 확인할 때 쓴다.
 */
public final class LegacyMyHomeRentalConditions {

    private LegacyMyHomeRentalConditions() {
    }

    public static void apply(HousingType type, MyHomeRentalCondition condition) {
        ReflectionTestUtils.setField(type, "basicRentalCondition", condition);
        ReflectionTestUtils.setField(type, "rentalConditionSource", "MYHOME");
    }
}
