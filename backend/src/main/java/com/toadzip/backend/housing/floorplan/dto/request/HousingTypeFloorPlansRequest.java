package com.toadzip.backend.housing.floorplan.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.Set;

/** @param imageUrls 이 주택형을 그린 평면도의 그림 주소. 맞는 평면도가 없으면 비운다 */
public record HousingTypeFloorPlansRequest(
        @NotNull @PositiveOrZero Long version,
        @NotNull @Size(max = 50) Set<@NotBlank @Size(max = 1000) String> imageUrls
) {
}
