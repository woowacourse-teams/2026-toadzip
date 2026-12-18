package com.toadzip.backend.search.dto.request;

import com.toadzip.backend.search.domain.LocationSearchType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record LocationSearchRequest(
        String query,
        @NotNull(message = "위치 검색 유형이 필요합니다.") LocationSearchType type,
        @Min(value = 0, message = "0 이상이어야 합니다.") @Max(value = 100, message = "100 이하여야 합니다.") Integer page,
        @Min(value = 1, message = "1 이상이어야 합니다.") @Max(value = 15, message = "15 이하여야 합니다.") Integer size
) {
}
