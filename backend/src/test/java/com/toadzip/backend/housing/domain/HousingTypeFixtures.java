package com.toadzip.backend.housing.domain;

import java.math.BigDecimal;

/**
 * 테스트 데이터로 단지 주택형을 바로 만든다. 운영 코드는 이름 불변식을 지키도록 {@link ComplexHousingTypes}로만 만들지만, 테스트는
 * 준비 데이터를 만들 때 같은 단지 주택형을 읽어 오지 않고 만든다.
 */
public final class HousingTypeFixtures {

    private HousingTypeFixtures() {
    }

    public static HousingType create(HousingComplex complex, String name, BigDecimal exclusiveArea, BigDecimal supplyArea,
            int totalHouseholdCount, String floorPlanUrl, boolean duplex, BigDecimal maintenanceFee) {
        return HousingType.create(complex, name, exclusiveArea, supplyArea, totalHouseholdCount, floorPlanUrl, duplex,
                maintenanceFee);
    }

    public static HousingType createByAdmin(HousingComplex complex, String sourceIdentifier, String name,
            BigDecimal exclusiveArea, BigDecimal supplyArea, Integer householdCount) {
        return HousingType.createByAdmin(complex, sourceIdentifier, name, exclusiveArea, supplyArea, householdCount);
    }

    public static HousingType createFromAnnouncement(HousingComplex complex, String sourceIdentifier, String name,
            BigDecimal exclusiveArea, BigDecimal supplyArea, Integer householdCount) {
        return HousingType.createFromAnnouncement(complex, sourceIdentifier, name, exclusiveArea, supplyArea,
                householdCount);
    }
}
