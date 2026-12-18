package com.toadzip.backend.housing.controller;

import com.toadzip.backend.datachange.controller.AdminManagementApi;
import com.toadzip.backend.global.response.ApiResponse;
import com.toadzip.backend.housing.dto.request.AdminHousingTypeCreateRequest;
import com.toadzip.backend.housing.dto.request.AdminHousingTypeUpdateRequest;
import com.toadzip.backend.housing.dto.response.AdminHousingComplexDetail;
import com.toadzip.backend.housing.dto.response.HousingTypeImpact;
import com.toadzip.backend.housing.service.AdminHousingComplexManagementService;
import com.toadzip.backend.housing.service.HousingTypeImpactService;
import com.toadzip.backend.writeownership.controller.WriteLocked;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import java.security.Principal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@AdminManagementApi
@RestController
@RequestMapping("/api/admin/housing-complexes/{id}/housing-types")
public class AdminHousingTypeController {

    private final AdminHousingComplexManagementService service;
    private final HousingTypeImpactService typeImpacts;

    public AdminHousingTypeController(AdminHousingComplexManagementService service,
            HousingTypeImpactService typeImpacts) {
        this.service = service;
        this.typeImpacts = typeImpacts;
    }

    @GetMapping("/{typeId}/impact")
    public ApiResponse<HousingTypeImpact> typeImpact(
            @PathVariable long id, @PathVariable long typeId) {
        return new ApiResponse<>(typeImpacts.detail(id, typeId));
    }

    @PostMapping
    @WriteLocked
    public ApiResponse<AdminHousingComplexDetail> createHousingType(@PathVariable long id,
            @Valid @RequestBody AdminHousingTypeCreateRequest request,
            Principal principal) {
        return new ApiResponse<>(service.createHousingType(id, request, principal.getName()));
    }

    @PutMapping("/{typeId}")
    @WriteLocked
    public ApiResponse<AdminHousingComplexDetail> updateHousingType(@PathVariable long id,
            @PathVariable long typeId, @Valid @RequestBody AdminHousingTypeUpdateRequest request,
            Principal principal) {
        return new ApiResponse<>(service.updateHousingType(id, typeId, request, principal.getName()));
    }

    @DeleteMapping("/{typeId}")
    @WriteLocked
    public ApiResponse<AdminHousingComplexDetail> trashHousingType(@PathVariable long id, @PathVariable long typeId,
            @RequestParam @Min(0) long version, Principal principal) {
        return new ApiResponse<>(service.trashHousingType(id, typeId, version, false, principal.getName()));
    }

    @PostMapping("/{typeId}/restore")
    @WriteLocked
    public ApiResponse<AdminHousingComplexDetail> restoreHousingType(@PathVariable long id, @PathVariable long typeId,
            @RequestParam @Min(0) long version, Principal principal) {
        return new ApiResponse<>(service.trashHousingType(id, typeId, version, true, principal.getName()));
    }
}
