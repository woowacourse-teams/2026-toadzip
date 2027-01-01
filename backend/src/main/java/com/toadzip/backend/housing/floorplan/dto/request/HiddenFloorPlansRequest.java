package com.toadzip.backend.housing.floorplan.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.Set;

/** @param imageUrls 이 단지에서 숨길 평면도 전부의 그림 주소. 여기서 빠진 것은 다시 보인다 */
public record HiddenFloorPlansRequest(
        @NotNull @PositiveOrZero Long version,
        @NotNull @Size(max = 200) Set<@NotBlank @Size(max = 1000) String> imageUrls
) {
}
