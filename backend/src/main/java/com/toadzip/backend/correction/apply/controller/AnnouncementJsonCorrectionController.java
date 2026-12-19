package com.toadzip.backend.correction.apply.controller;

import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection;
import com.toadzip.backend.correction.apply.service.AnnouncementCorrectionApplyService;
import com.toadzip.backend.correction.apply.service.AnnouncementJsonCorrectionService;
import com.toadzip.backend.datachange.controller.AdminManagementApi;
import com.toadzip.backend.global.response.ApiResponse;
import com.toadzip.backend.writeownership.controller.WriteLocked;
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
@RequestMapping("/api/admin/announcements/{id}/json-corrections")
public class AnnouncementJsonCorrectionController {
    private final AnnouncementJsonCorrectionService service;
    private final AnnouncementCorrectionApplyService applies;

    @GetMapping
    public ApiResponse<AnnouncementJsonCorrection.Workspace> workspace(@PathVariable long id) {
        return new ApiResponse<>(service.workspace(id));
    }

    @PostMapping("/preview")
    public ApiResponse<AnnouncementJsonCorrection.Preview> preview(@PathVariable long id,
            @Valid @RequestBody AnnouncementJsonCorrection.Request request) {
        return new ApiResponse<>(service.preview(id, request));
    }

    @PostMapping
    @WriteLocked
    public ApiResponse<AnnouncementJsonCorrection.Applied> apply(@PathVariable long id,
            @Valid @RequestBody AnnouncementJsonCorrection.Apply request, Principal principal) {
        return new ApiResponse<>(applies.apply(id, request, principal.getName()));
    }
}
