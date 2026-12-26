package com.toadzip.backend.announcement.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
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
        List<SupplyComplexResponse> complexes
) {

    public SupplyRowResponse {
        targets = List.copyOf(targets);
        complexes = List.copyOf(complexes);
    }

    public record SharedRecruitment(long id, Integer householdCount) { }

    public SupplyRowResponse(long supplyRowId, String sourceComplexName, String sourceHousingTypeName,
            SupplyComplexResponse complex, HousingTypeResponse housingType, YearMonth occupancyExpectedYearMonth,
            SupplyType supplyType, Integer totalSupplyHouseholdCount, List<SupplyTargetResponse> targets) {
        this(supplyRowId, sourceComplexName, sourceHousingTypeName, complex, housingType, occupancyExpectedYearMonth,
                supplyType, totalSupplyHouseholdCount, targets, null, null, null, false, sourceHousingTypeName,
                complex == null ? List.of() : List.of(complex));
    }
}
