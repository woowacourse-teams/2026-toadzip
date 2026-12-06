package com.toadzip.backend.quality.controller;

import com.toadzip.backend.datachange.controller.AdminManagementApi;
import com.toadzip.backend.global.response.ApiResponse;
import com.toadzip.backend.quality.dto.ComplexReviewRequest;
import com.toadzip.backend.quality.dto.ComplexVerificationResponse;
import com.toadzip.backend.quality.service.ComplexVerificationService;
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
@RequestMapping("/api/admin/housing-complexes/{id}/verification")
public class ComplexVerificationController {
    private final ComplexVerificationService verification;
    private final WriteOwnershipService ownership;

    @GetMapping
    public ApiResponse<ComplexVerificationResponse> verification(@PathVariable long id) {
        return new ApiResponse<>(verification.detail(id));
    }

    @PostMapping("/reviews")
    public ApiResponse<ComplexVerificationResponse> review(@PathVariable long id,
            @Valid @RequestBody ComplexReviewRequest request, Principal principal) {
        try (var lease = ownership.acquire()) {
            return new ApiResponse<>(verification.review(id, request, principal.getName()));
        }
    }
}
