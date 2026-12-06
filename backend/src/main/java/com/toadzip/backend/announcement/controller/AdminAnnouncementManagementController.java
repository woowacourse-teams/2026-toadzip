package com.toadzip.backend.announcement.controller;

import com.toadzip.backend.datachange.controller.AdminManagementApi;
import com.toadzip.backend.datachange.dto.AdminChangeResponse;
import com.toadzip.backend.housing.dto.response.AdminDataSummary;
import com.toadzip.backend.global.response.AdminPage;
import com.toadzip.backend.housing.dto.request.AdminSearch;
import com.toadzip.backend.announcement.dto.request.AdminAnnouncementUpdateRequest;
import com.toadzip.backend.announcement.dto.response.AdminAnnouncementDetail;
import com.toadzip.backend.announcement.service.AdminAnnouncementManagementService;
import com.toadzip.backend.global.response.ApiResponse;
import com.toadzip.backend.writeownership.service.WriteOwnershipService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import java.security.Principal;
import java.util.List;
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

@AdminManagementApi
@RestController
@RequestMapping("/api/admin/announcements")
public class AdminAnnouncementManagementController {
    private final AdminAnnouncementManagementService service;
    private final WriteOwnershipService ownership;
    public AdminAnnouncementManagementController(AdminAnnouncementManagementService service, WriteOwnershipService ownership) {
        this.service = service;
        this.ownership = ownership;
    }

    @GetMapping
    public ApiResponse<AdminPage<AdminDataSummary>> search(@Valid @ModelAttribute AdminSearch search,
            @RequestParam(defaultValue = "0") @Min(0) long complexId,
            @RequestParam(defaultValue = "") String applicationStatus,
            @RequestParam(defaultValue = "") String attention,
            @RequestParam(defaultValue = "") String stage) {
        return new ApiResponse<>(service.search(search, complexId, applicationStatus, attention, stage));
    }

    @GetMapping("/{id}")
    public ApiResponse<AdminAnnouncementDetail> detail(@PathVariable long id) {
        return new ApiResponse<>(service.detail(id));
    }

    @PutMapping("/{id}")
    public ApiResponse<AdminAnnouncementDetail> update(@PathVariable long id,
            @Valid @RequestBody AdminAnnouncementUpdateRequest request, Principal principal) {
        try (var lease = ownership.acquire()) {
            return new ApiResponse<>(service.update(id, request, principal.getName()));
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> trash(@PathVariable long id, @RequestParam @Min(0) long version,
            Principal principal) {
        try (var lease = ownership.acquire()) {
            service.trash(id, version, false, principal.getName());
            return ResponseEntity.noContent().build();
        }
    }

    @PostMapping("/{id}/restore")
    public ResponseEntity<Void> restore(@PathVariable long id, @RequestParam @Min(0) long version,
            Principal principal) {
        try (var lease = ownership.acquire()) {
            service.trash(id, version, true, principal.getName());
            return ResponseEntity.noContent().build();
        }
    }

    @PostMapping("/{id}/source-review/acknowledge")
    public ResponseEntity<Void> acknowledgeSourceReview(@PathVariable long id, @RequestParam @Min(0) long version,
            Principal principal) {
        try (var lease = ownership.acquire()) {
            service.acknowledgeSourceReview(id, version, principal.getName());
            return ResponseEntity.noContent().build();
        }
    }

    @GetMapping("/{id}/changes")
    public ApiResponse<List<AdminChangeResponse>> history(@PathVariable long id,
            @RequestParam(defaultValue = "0") @Min(0) int page) {
        return new ApiResponse<>(service.history(id, page));
    }
}
