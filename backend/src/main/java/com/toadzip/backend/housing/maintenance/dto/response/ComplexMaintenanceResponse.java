package com.toadzip.backend.housing.maintenance.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.toadzip.backend.housing.maintenance.domain.AverageUsageFee;
import com.toadzip.backend.housing.maintenance.domain.MaintenanceFee;
import java.time.YearMonth;

/**
 * 단지 관리비의 기준 월과 세대 평균 개별사용료. 주택형마다 다른 공용관리비는 주택형이나 공급 행의 {@code maintenanceFee}에 있다.
 *
 * @param averageUsageFee 전기·수도·난방처럼 쓴 만큼 내는 금액의 세대 평균. 공개되지 않은 단지는 내지 않는다.
 */
public record ComplexMaintenanceResponse(
        YearMonth month,
        @JsonInclude(JsonInclude.Include.NON_NULL) AverageUsageFee averageUsageFee
) {

    public static ComplexMaintenanceResponse of(MaintenanceFee fee) {
        return new ComplexMaintenanceResponse(fee.month(), fee.averageUsage().orElse(null));
    }
}
