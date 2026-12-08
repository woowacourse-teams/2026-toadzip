package com.toadzip.backend.announcement.controller;

import com.toadzip.backend.datachange.controller.AdminManagementApi;
import com.toadzip.backend.announcement.dto.correction.SupplyCorrection;
import com.toadzip.backend.announcement.service.SupplyCorrectionService;
import com.toadzip.backend.global.response.ApiResponse;
import com.toadzip.backend.writeownership.service.WriteOwnershipService;
import jakarta.validation.Valid;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@AdminManagementApi
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/announcements/{id}/supply-corrections")
public class SupplyCorrectionController {
    private final SupplyCorrectionService service;
    private final WriteOwnershipService ownership;

    @GetMapping
    public ApiResponse<SupplyCorrection.Workspace> workspace(@PathVariable long id) {
        return new ApiResponse<>(service.workspace(id));
    }

    @PostMapping("/preview")
    public ApiResponse<SupplyCorrection.Preview> preview(@PathVariable long id,
            @Valid @RequestBody SupplyCorrection.Request request) {
        return new ApiResponse<>(service.preview(id, request));
    }

    /** 공고문 PDF 단지마다 어느 단지인지 찾는다. 자동 공개와 같은 규칙이다. */
    @PostMapping("/complex-resolutions")
    public ApiResponse<SupplyCorrection.ComplexResolutions> complexResolutions(@PathVariable long id,
            @Valid @RequestBody SupplyCorrection.ComplexResolutionRequest request) {
        return new ApiResponse<>(service.resolveComplexes(id, request));
    }

    /** 공고 단지 하나의 연결 단지를 관리자가 바꾼다. 그 공고 단지의 공급행도 새 단지로 옮긴다. */
    @PostMapping("/announcement-complexes/{announcementComplexId}/link")
    public ApiResponse<SupplyCorrection.Workspace> linkAnnouncementComplex(@PathVariable long id, @PathVariable long announcementComplexId,
            @Valid @RequestBody SupplyCorrection.ComplexLinkRequest request, Principal principal) {
        try (var lease = ownership.acquire()) {
            return new ApiResponse<>(service.linkAnnouncementComplex(id, announcementComplexId, request, principal.getName()));
        }
    }

    /** 정본을 확정하지 않은 공고의 기관 준비 데이터를 공고 공급표(정본)로 복사해 확정한다. */
    @PostMapping("/start-from-staging")
    public ApiResponse<SupplyCorrection.Workspace> startFromStaging(@PathVariable long id,
            @Valid @RequestBody SupplyCorrection.StartFromStaging request, Principal principal) {
        try (var lease = ownership.acquire()) {
            return new ApiResponse<>(service.startFromStaging(id, request, principal.getName()));
        }
    }

    @PostMapping
    public ApiResponse<SupplyCorrection.Applied> apply(@PathVariable long id,
            @Valid @RequestBody SupplyCorrection.Apply request, Principal principal) {
        try (var lease = ownership.acquire()) {
            return new ApiResponse<>(service.apply(id, request, principal.getName()));
        }
    }
}
