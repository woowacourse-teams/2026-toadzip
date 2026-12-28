package com.toadzip.backend.ingest.kapt.controller;

import com.toadzip.backend.global.response.ApiResponse;
import com.toadzip.backend.ingest.kapt.dto.AdminKaptLinkResponse;
import com.toadzip.backend.ingest.kapt.dto.KaptLinkRequest;
import com.toadzip.backend.ingest.kapt.service.AdminKaptLinkService;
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
@RequestMapping("/api/admin/housing-complexes/{id}/kapt-link")
public class AdminKaptLinkController {

    private final AdminKaptLinkService service;

    @GetMapping
    public ApiResponse<AdminKaptLinkResponse> get(@PathVariable long id) {
        return new ApiResponse<>(service.get(id));
    }

    @PutMapping
    @WriteLocked
    public ApiResponse<AdminKaptLinkResponse> decide(@PathVariable long id,
            @Valid @RequestBody KaptLinkRequest request, Principal principal) {
        return new ApiResponse<>(service.decide(id, request, principal.getName()));
    }

    @DeleteMapping
    @WriteLocked
    public ApiResponse<AdminKaptLinkResponse> followRule(@PathVariable long id, @RequestParam @Min(0) long version,
            Principal principal) {
        return new ApiResponse<>(service.followRule(id, version, principal.getName()));
    }
}
