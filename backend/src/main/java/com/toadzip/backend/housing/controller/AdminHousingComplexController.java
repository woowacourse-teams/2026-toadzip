package com.toadzip.backend.housing.controller;

import com.toadzip.backend.datachange.dto.AdminChangeResponse;
import com.toadzip.backend.housing.dto.response.AdminDataSummary;
import com.toadzip.backend.global.response.AdminPage;
import com.toadzip.backend.housing.dto.request.AdminSearch;
import com.toadzip.backend.global.response.ApiResponse;
import com.toadzip.backend.housing.domain.ComplexVerificationStatus;
import com.toadzip.backend.housing.dto.request.AdminHousingComplexUpdateRequest;
import com.toadzip.backend.housing.dto.request.AdminHousingComplexCreateRequest;
import com.toadzip.backend.housing.dto.response.AdminHousingComplexCreateResponse;
import com.toadzip.backend.housing.dto.response.AdminHousingComplexDetail;
import com.toadzip.backend.housing.floorplan.service.AdminFloorPlanService;
import com.toadzip.backend.housing.service.AdminHousingComplexManagementService;
import com.toadzip.backend.housing.service.AdminHousingComplexRegistrationService;
import com.toadzip.backend.writeownership.controller.WriteLocked;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import java.security.Principal;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/housing-complexes")
public class AdminHousingComplexController {

    private final AdminHousingComplexRegistrationService registrationService;
    private final AdminHousingComplexManagementService service;
    private final AdminFloorPlanService floorPlans;

    public AdminHousingComplexController(AdminHousingComplexRegistrationService registrationService,
            AdminHousingComplexManagementService service, AdminFloorPlanService floorPlans) {
        this.registrationService = registrationService;
        this.service = service;
        this.floorPlans = floorPlans;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<AdminHousingComplexCreateResponse>> registerHousingComplex(
            @Valid @RequestBody AdminHousingComplexCreateRequest request
    ) {
        AdminHousingComplexCreateResponse registered = registrationService.register(request);
        ApiResponse<AdminHousingComplexCreateResponse> response = new ApiResponse<>(registered);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    public ApiResponse<AdminPage<AdminDataSummary>> search(@Valid @ModelAttribute AdminSearch search,
            @RequestParam(required = false) ComplexVerificationStatus verification,
            @RequestParam(defaultValue = "false") boolean recruiting,
            @RequestParam(defaultValue = "false") boolean missingCoordinates,
            @RequestParam(defaultValue = "false") boolean floorPlanReview) {
        Set<Long> within = null;
        if (floorPlanReview) {
            within = floorPlans.findComplexIdsToReview();
        }
        return new ApiResponse<>(service.search(search, verification, recruiting, missingCoordinates, within));
    }

    @GetMapping("/{id}")
    public ApiResponse<AdminHousingComplexDetail> detail(@PathVariable long id) {
        return new ApiResponse<>(service.detail(id));
    }

    @PutMapping("/{id}")
    @WriteLocked
    public ApiResponse<AdminHousingComplexDetail> update(@PathVariable long id,
            @Valid @RequestBody AdminHousingComplexUpdateRequest request, Principal principal) {
        return new ApiResponse<>(service.update(id, request, principal.getName()));
    }

    @DeleteMapping("/{id}")
    @WriteLocked
    public ResponseEntity<Void> trash(@PathVariable long id, @RequestParam @Min(0) long version,
            Principal principal) {
        service.trash(id, version, false, principal.getName());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/restore")
    @WriteLocked
    public ResponseEntity<Void> restore(@PathVariable long id, @RequestParam @Min(0) long version,
            Principal principal) {
        service.trash(id, version, true, principal.getName());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/changes")
    public ApiResponse<List<AdminChangeResponse>> history(@PathVariable long id,
            @RequestParam(defaultValue = "0") @Min(0) int page) {
        return new ApiResponse<>(service.history(id, page));
    }
}
