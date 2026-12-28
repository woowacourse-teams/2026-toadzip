package com.toadzip.backend.ingest.kapt.domain;

/**
 * K-apt 관리비 공개 API의 항목. API 하나가 항목 하나만 돌려주므로 단지 한 곳의 한 달 관리비를 알려면 모두 불러야 한다. 장기수선충당금은
 * 임차인이 아니라 소유자가 내므로 받지 않는다.
 */
public enum KaptFeeItem {
    LABOR(Category.COMMON, "getHsmpLaborCostInfoV3"),
    OFFICE(Category.COMMON, "getHsmpOfcrkCostInfoV3"),
    TAX(Category.COMMON, "getHsmpTaxdueInfoV3"),
    CLOTHING(Category.COMMON, "getHsmpClothingCostInfoV3"),
    TRAINING(Category.COMMON, "getHsmpEduTraingCostInfoV3"),
    VEHICLE(Category.COMMON, "getHsmpVhcleMntncCostInfoV3"),
    ETC(Category.COMMON, "getHsmpEtcCostInfoV3"),
    CLEANING(Category.COMMON, "getHsmpCleaningCostInfoV3"),
    GUARD(Category.COMMON, "getHsmpGuardCostInfoV3"),
    DISINFECTION(Category.COMMON, "getHsmpDisinfectionCostInfoV3"),
    ELEVATOR(Category.COMMON, "getHsmpElevatorMntncCostInfoV3"),
    HOME_NETWORK(Category.COMMON, "getHsmpHomeNetworkMntncCostInfoV3"),
    REPAIR(Category.COMMON, "getHsmpRepairsCostInfoV3"),
    FACILITY(Category.COMMON, "getHsmpFacilityMntncCostInfoV3"),
    SAFETY_CHECK(Category.COMMON, "getHsmpSafetyCheckUpCostInfoV3"),
    DISASTER_PREVENTION(Category.COMMON, "getHsmpDisasterPreventionCostInfoV3"),
    CONSIGNMENT(Category.COMMON, "getHsmpConsignManageFeeInfoV3"),
    HEATING(Category.HEATING, "getHsmpHeatCostInfoV3"),
    HOT_WATER(Category.HEATING, "getHsmpHotWaterCostInfoV3"),
    GAS(Category.HEATING, "getHsmpGasRentalFeeInfoV3"),
    ELECTRICITY(Category.ELECTRICITY, "getHsmpElectricityCostInfoV3"),
    WATER(Category.WATER, "getHsmpWaterCostInfoV3"),
    SEPTIC_TANK(Category.OTHER_USAGE, "getHsmpWaterPurifierTankFeeInfoV3"),
    WASTE(Category.OTHER_USAGE, "getHsmpDomesticWasteFeeInfoV3"),
    RESIDENT_COUNCIL(Category.OTHER_USAGE, "getHsmpMovingInRepresentationMtgInfoV3"),
    INSURANCE(Category.OTHER_USAGE, "getHsmpBuildingInsuranceFeeInfoV3"),
    ELECTION(Category.OTHER_USAGE, "getHsmpElectionOrpnsInfoV3");

    private final Category category;
    private final String operation;

    KaptFeeItem(Category category, String operation) {
        this.category = category;
        this.operation = operation;
    }

    public Category category() {
        return category;
    }

    public String path() {
        if (category == Category.COMMON) {
            return "AptCmnuseManageCostServiceV3/" + operation;
        }
        return "AptIndvdlzManageCostServiceV3/" + operation;
    }

    /** COMMON은 공용관리비, 나머지는 쓴 만큼 나오는 개별사용료다. */
    public enum Category {
        COMMON,
        ELECTRICITY,
        WATER,
        HEATING,
        OTHER_USAGE
    }
}
