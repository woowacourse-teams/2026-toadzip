package com.toadzip.backend.ingest.kapt.domain;

/** K-apt 공용관리비 공개 API의 항목. API 하나가 항목 하나만 돌려주므로 단지 한 곳의 한 달 공용관리비를 알려면 모두 불러야 한다. */
public enum KaptFeeItem {
    LABOR("getHsmpLaborCostInfoV3"),
    OFFICE("getHsmpOfcrkCostInfoV3"),
    TAX("getHsmpTaxdueInfoV3"),
    CLOTHING("getHsmpClothingCostInfoV3"),
    TRAINING("getHsmpEduTraingCostInfoV3"),
    VEHICLE("getHsmpVhcleMntncCostInfoV3"),
    ETC("getHsmpEtcCostInfoV3"),
    CLEANING("getHsmpCleaningCostInfoV3"),
    GUARD("getHsmpGuardCostInfoV3"),
    DISINFECTION("getHsmpDisinfectionCostInfoV3"),
    ELEVATOR("getHsmpElevatorMntncCostInfoV3"),
    HOME_NETWORK("getHsmpHomeNetworkMntncCostInfoV3"),
    REPAIR("getHsmpRepairsCostInfoV3"),
    FACILITY("getHsmpFacilityMntncCostInfoV3"),
    SAFETY_CHECK("getHsmpSafetyCheckUpCostInfoV3"),
    DISASTER_PREVENTION("getHsmpDisasterPreventionCostInfoV3"),
    CONSIGNMENT("getHsmpConsignManageFeeInfoV3");

    private final String operation;

    KaptFeeItem(String operation) {
        this.operation = operation;
    }

    public String path() {
        return "AptCmnuseManageCostServiceV3/" + operation;
    }
}
