package com.toadzip.backend.announcement.home.dto;

import com.toadzip.backend.housing.domain.BuildingType;
import com.toadzip.backend.housing.dto.request.AdminHousingComplexCreateRequest.AddressRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * 주택목록 저장 요청. 공급표를 이 목록으로 새로 만든다. list는 미리보기가 읽어 준 목록 그대로이고, buildings는 list.buildings와 같은 순서로 고른
 * 단지, reserveCounts는 list.groups와 같은 순서의 예비입주자 모집인원(모르면 null)이다.
 */
public record RecruitedHomesRequest(
        @NotNull(message = "필수 값입니다.") @Min(value = 0, message = "0 이상이어야 합니다.") Long version,
        @NotNull(message = "필수 값입니다.") @Valid HomeList list,
        @NotEmpty(message = "한 개 이상이어야 합니다.") @Size(max = 2000, message = "2000개 이하여야 합니다.")
        List<@NotNull(message = "필수 값입니다.") @Valid Building> buildings,
        @NotNull(message = "필수 값입니다.") @Size(max = 2000, message = "2000개 이하여야 합니다.")
        List<@PositiveOrZero(message = "0 이상이어야 합니다.") Integer> reserveCounts,
        boolean publish) {

    /** 이미 있는 단지(housingComplexId)를 고르거나 새 건물(name·address)을 만든다. 둘 중 하나만 채운다. */
    public record Building(
            Long housingComplexId,
            @Size(max = 255, message = "255자 이하여야 합니다.") String name,
            BuildingType buildingType,
            Boolean hasElevator,
            @PositiveOrZero(message = "0 이상이어야 합니다.") Integer totalHouseholdCount,
            @Valid AddressRequest address) {
    }
}
