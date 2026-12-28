package com.toadzip.backend.housing.floorplan.controller;

import com.toadzip.backend.global.response.ApiResponse;
import com.toadzip.backend.housing.floorplan.dto.request.HiddenFloorPlansRequest;
import com.toadzip.backend.housing.floorplan.dto.request.HousingTypeFloorPlansRequest;
import com.toadzip.backend.housing.floorplan.dto.response.AdminComplexFloorPlansResponse;
import com.toadzip.backend.housing.floorplan.service.AdminFloorPlanService;
import com.toadzip.backend.writeownership.controller.WriteLocked;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/housing-complexes/{id}")
public class AdminFloorPlanController {

    private final AdminFloorPlanService service;

    @GetMapping("/floor-plans")
    public ApiResponse<AdminComplexFloorPlansResponse> get(@PathVariable long id) {
        return new ApiResponse<>(service.get(id));
    }

    @PutMapping("/housing-types/{typeId}/floor-plans")
    @WriteLocked
    public ApiResponse<AdminComplexFloorPlansResponse> decide(@PathVariable long id, @PathVariable long typeId,
            @Valid @RequestBody HousingTypeFloorPlansRequest request, Principal principal) {
        return new ApiResponse<>(service.decide(id, typeId, request, principal.getName()));
    }

    @DeleteMapping("/housing-types/{typeId}/floor-plans")
    @WriteLocked
    public ApiResponse<AdminComplexFloorPlansResponse> followRule(@PathVariable long id, @PathVariable long typeId,
            @RequestParam @Min(0) long version, Principal principal) {
        return new ApiResponse<>(service.followRule(id, typeId, version, principal.getName()));
    }

    @PutMapping("/hidden-floor-plans")
    @WriteLocked
    public ApiResponse<AdminComplexFloorPlansResponse> hide(@PathVariable long id,
            @Valid @RequestBody HiddenFloorPlansRequest request, Principal principal) {
        return new ApiResponse<>(service.hide(id, request, principal.getName()));
    }
}
