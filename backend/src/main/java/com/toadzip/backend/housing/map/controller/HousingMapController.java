package com.toadzip.backend.housing.map.controller;

import com.toadzip.backend.global.response.ApiResponse;
import com.toadzip.backend.housing.dto.request.HousingComplexSearchRequest;
import com.toadzip.backend.housing.map.domain.MapClusteringProfile;
import com.toadzip.backend.housing.map.dto.HousingMapResponse;
import com.toadzip.backend.housing.map.service.HousingMapQueryService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.math.BigDecimal;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v2/complexes")
public class HousingMapController {

    private final HousingMapQueryService queryService;

    public HousingMapController(HousingMapQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping("/map")
    public ApiResponse<HousingMapResponse> getMap(
            @Valid @ParameterObject @ModelAttribute HousingComplexSearchRequest request,
            @RequestParam @DecimalMin(value = "0", message = "0 이상이어야 합니다.") BigDecimal zoom,
            @RequestParam(required = false)
            @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 4, message = "4 이하여야 합니다.") Integer previousResolvedStage,
            @RequestParam(defaultValue = "DEFAULT") MapClusteringProfile clusteringProfile
    ) {
        return new ApiResponse<>(queryService.getMap(request, zoom, previousResolvedStage, clusteringProfile));
    }
}
