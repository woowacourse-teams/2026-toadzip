package com.toadzip.backend.correction.automation.controller;

import com.toadzip.backend.correction.automation.dto.AutoRunChangeRequest;
import com.toadzip.backend.correction.automation.dto.AutoRunStatus;
import com.toadzip.backend.correction.automation.service.AutoRunSettingService;
import com.toadzip.backend.datachange.controller.AdminManagementApi;
import com.toadzip.backend.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@AdminManagementApi
@RequiredArgsConstructor
@RequestMapping("/api/admin/operations/auto-run")
public class AutoRunSettingController {
    private final AutoRunSettingService service;

    @GetMapping
    public ApiResponse<AutoRunStatus> status() {
        return new ApiResponse<>(service.status());
    }

    @PutMapping
    public ApiResponse<AutoRunStatus> change(@Valid @RequestBody AutoRunChangeRequest request,
            Authentication authentication) {
        return new ApiResponse<>(service.change(request.enabled(), authentication.getName()));
    }
}
