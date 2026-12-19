package com.toadzip.backend.announcement.controller;

import com.toadzip.backend.announcement.dto.request.AdminAnnouncementCreateRequest;
import com.toadzip.backend.announcement.dto.request.AdminAnnouncementUpdateRequest;
import com.toadzip.backend.announcement.dto.response.AdminAnnouncementCreateResponse;
import com.toadzip.backend.announcement.dto.response.AdminAnnouncementDetail;
import com.toadzip.backend.announcement.query.domain.AnnouncementProcessingStage;
import com.toadzip.backend.announcement.registration.service.AdminAnnouncementRegistrationService;
import com.toadzip.backend.announcement.service.AdminAnnouncementManagementService;
import com.toadzip.backend.datachange.controller.AdminManagementApi;
import com.toadzip.backend.datachange.dto.AdminChangeResponse;
import com.toadzip.backend.global.response.AdminPage;
import com.toadzip.backend.global.response.ApiResponse;
import com.toadzip.backend.housing.dto.request.AdminSearch;
import com.toadzip.backend.housing.dto.response.AdminDataSummary;
import com.toadzip.backend.writeownership.controller.WriteLocked;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.security.Principal;
import java.util.List;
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

@AdminManagementApi
@RestController
@RequestMapping("/api/admin/announcements")
public class AdminAnnouncementController {

    private final AdminAnnouncementRegistrationService registrationService;
    private final AdminAnnouncementManagementService service;

    public AdminAnnouncementController(AdminAnnouncementRegistrationService registrationService,
            AdminAnnouncementManagementService service) {
        this.registrationService = registrationService;
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<AdminAnnouncementCreateResponse>> registerAnnouncement(
            @Valid @RequestBody AdminAnnouncementCreateRequest request,
            Principal principal
    ) {
        AdminAnnouncementCreateResponse registered = registrationService.register(request, principal.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(new ApiResponse<>(registered));
    }

    @GetMapping
    public ApiResponse<AdminPage<AdminDataSummary>> search(@Valid @ModelAttribute AdminSearch search,
            @RequestParam(defaultValue = "0") @Min(0) long complexId,
            @RequestParam(defaultValue = "")
            @Pattern(regexp = "|OPEN|BEFORE_APPLICATION|APPLYING|CLOSED|CONDITIONAL|CANCELLED|UNKNOWN",
                    message = "허용하지 않는 신청 상태입니다.") String applicationStatus,
            @RequestParam(defaultValue = "")
            @Pattern(regexp = "|ANY|SCHEDULE_MISSING|SUPPLY_MISSING|UNCONFIRMED",
                    message = "허용하지 않는 확인 필요 조건입니다.") String attention,
            @RequestParam(defaultValue = "")
            @Pattern(regexp = AnnouncementProcessingStage.FILTER_PATTERN,
                    message = "허용하지 않는 처리 단계입니다.") String stage) {
        return new ApiResponse<>(service.search(search, complexId, applicationStatus, attention, stage));
    }

    @GetMapping("/{id}")
    public ApiResponse<AdminAnnouncementDetail> detail(@PathVariable long id) {
        return new ApiResponse<>(service.detail(id));
    }

    @PutMapping("/{id}")
    @WriteLocked
    public ApiResponse<AdminAnnouncementDetail> update(@PathVariable long id,
            @Valid @RequestBody AdminAnnouncementUpdateRequest request, Principal principal) {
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

    @PostMapping("/{id}/source-review/acknowledge")
    @WriteLocked
    public ResponseEntity<Void> acknowledgeSourceReview(@PathVariable long id, @RequestParam @Min(0) long version,
            Principal principal) {
        service.acknowledgeSourceReview(id, version, principal.getName());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/changes")
    public ApiResponse<List<AdminChangeResponse>> history(@PathVariable long id,
            @RequestParam(defaultValue = "0") @Min(0) int page) {
        return new ApiResponse<>(service.history(id, page));
    }
}
