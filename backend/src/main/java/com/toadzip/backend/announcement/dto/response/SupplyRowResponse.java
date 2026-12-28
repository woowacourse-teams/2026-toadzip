package com.toadzip.backend.announcement.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.toadzip.backend.announcement.home.dto.HomeResponse;
import com.toadzip.backend.announcement.supply.domain.SupplyType;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

public record SupplyRowResponse(
        long supplyRowId,
        // 공고문의 단지명(공고 단지 이름)과 신청형 이름. 원천 시절 이름 열을 지운 뒤로 응답 모양만 남겼다.
        String sourceComplexName,
        String sourceHousingTypeName,
        // 이 행이 단지 한 곳의 것일 때 그 단지. 여러 곳을 함께 모집하는 행은 null이고 complexes에만 있다.
        SupplyComplexResponse complex,
        HousingTypeResponse housingType,
        YearMonth occupancyExpectedYearMonth,
        SupplyType supplyType,
        Integer totalSupplyHouseholdCount,
        List<SupplyTargetResponse> targets,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        SharedRecruitment sharedRecruitment,
        BigDecimal exclusiveArea,
        BigDecimal supplyArea,
        boolean corrected,
        // 화면 표시 이름: 공고 공급표의 신청형 이름
        String displayHousingTypeName,
        // 이 행이 모집하는 단지 전부. 매입임대 주택군처럼 여러 곳이면 모집수와 금액은 이 단지들을 합친 것이다.
        List<SupplyComplexResponse> complexes,
        // 이 행으로 모집하는 집들. 집마다 면적과 금액이 다른 공고(매입임대)에만 있고, 그때 행의 면적과 금액은 비어 있다.
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        List<HomeResponse> homes,
        // true면 homes를 한데 묶어 신청받는 주택군, false면 집 한 채에 따로 신청하는 행이다. homes가 있을 때만 있다.
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean homesGrouped,
        // 단지 공용관리비를 이 행의 전용면적만큼 나눈 값. 기준 월은 complex의 maintenance에 있다. 단지나 면적이 하나로 정해지지 않으면 내지 않는다.
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Long maintenanceFee
) {

    public SupplyRowResponse {
        targets = List.copyOf(targets);
        complexes = List.copyOf(complexes);
        homes = List.copyOf(homes);
    }

    public record SharedRecruitment(long id, Integer householdCount) { }

    public SupplyRowResponse(long supplyRowId, String sourceComplexName, String sourceHousingTypeName,
            SupplyComplexResponse complex, HousingTypeResponse housingType, YearMonth occupancyExpectedYearMonth,
            SupplyType supplyType, Integer totalSupplyHouseholdCount, List<SupplyTargetResponse> targets) {
        this(supplyRowId, sourceComplexName, sourceHousingTypeName, complex, housingType, occupancyExpectedYearMonth,
                supplyType, totalSupplyHouseholdCount, targets, null, null, null, false, sourceHousingTypeName,
                complex == null ? List.of() : List.of(complex), List.of(), null, null);
    }
}
