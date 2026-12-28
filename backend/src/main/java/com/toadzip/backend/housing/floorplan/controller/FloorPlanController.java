package com.toadzip.backend.housing.floorplan.controller;

import com.toadzip.backend.global.response.ApiResponse;
import com.toadzip.backend.housing.floorplan.dto.response.ComplexFloorPlansResponse;
import com.toadzip.backend.housing.floorplan.service.FloorPlanQueryService;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class FloorPlanController {

    private final FloorPlanQueryService service;

    @Operation(summary = "단지 평면도 조회", description = "기관이 모집 공고나 공공데이터로 내놓은 평면도와 투시도의 "
            + "주소를 돌려줍니다. 기관 서버에 있는 그림은 열리지 않을 수 있습니다. 평면도가 없으면 빈 목록입니다.")
    @GetMapping("/api/v1/complexes/{complexId}/floor-plans")
    public ApiResponse<ComplexFloorPlansResponse> getFloorPlans(@PathVariable long complexId) {
        return new ApiResponse<>(service.get(complexId));
    }
}
