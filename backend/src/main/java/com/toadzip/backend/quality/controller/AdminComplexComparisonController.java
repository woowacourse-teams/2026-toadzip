package com.toadzip.backend.quality.controller;

import com.toadzip.backend.datachange.controller.AdminManagementApi;
import com.toadzip.backend.global.response.ApiResponse;
import com.toadzip.backend.quality.dto.ComplexComparisonLinkRequest;
import com.toadzip.backend.quality.dto.ComplexComparisonUpdateRequest;
import com.toadzip.backend.quality.dto.ComplexComparisonResponse;
import com.toadzip.backend.quality.service.ComplexComparisonService;
import com.toadzip.backend.writeownership.controller.WriteLocked;
import jakarta.validation.Valid;
import java.security.Principal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@AdminManagementApi
@RestController
@RequestMapping("/api/admin/housing-complexes/{id}/verification/comparison")
public class AdminComplexComparisonController {
    private final ComplexComparisonService comparison;

    public AdminComplexComparisonController(ComplexComparisonService comparison) {
        this.comparison = comparison;
    }

    @GetMapping
    public ApiResponse<ComplexComparisonResponse> detail(@PathVariable long id) {
        return new ApiResponse<>(comparison.detail(id));
    }

    @PutMapping
    @WriteLocked
    public ApiResponse<ComplexComparisonResponse> update(@PathVariable long id,
            @Valid @RequestBody ComplexComparisonUpdateRequest request, Principal principal) {
        return new ApiResponse<>(comparison.update(id, request, principal.getName()));
    }

    @PostMapping("/sources")
    @WriteLocked
    public ApiResponse<ComplexComparisonResponse> link(@PathVariable long id,
            @Valid @RequestBody ComplexComparisonLinkRequest request, Principal principal) {
        return new ApiResponse<>(comparison.link(id, request, principal.getName()));
    }

    @DeleteMapping("/sources")
    @WriteLocked
    public ApiResponse<ComplexComparisonResponse> unlink(@PathVariable long id,
            @Valid @RequestBody ComplexComparisonLinkRequest request, Principal principal) {
        return new ApiResponse<>(comparison.unlink(id, request, principal.getName()));
    }
}
