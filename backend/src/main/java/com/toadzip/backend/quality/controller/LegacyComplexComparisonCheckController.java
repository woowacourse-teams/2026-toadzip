package com.toadzip.backend.quality.controller;

import com.toadzip.backend.datachange.controller.AdminManagementApi;
import com.toadzip.backend.global.response.ApiResponse;
import com.toadzip.backend.quality.dto.QualityComparison;
import com.toadzip.backend.quality.dto.QualityComparisonRequest;
import com.toadzip.backend.quality.service.QualityComparisonService;
import com.toadzip.backend.writeownership.controller.WriteLocked;
import jakarta.validation.Valid;
import java.security.Principal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** 단지 기본 비교 확인. 경로가 단지(COMPLEX)만 받으므로 다른 대상은 매핑되지 않는다. */
@AdminManagementApi
@RestController
public class LegacyComplexComparisonCheckController {
    private final QualityComparisonService comparison;

    public LegacyComplexComparisonCheckController(QualityComparisonService comparison) {
        this.comparison = comparison;
    }

    @PostMapping("/api/admin/quality/COMPLEX/{id}/comparison/checks/legacy")
    @WriteLocked
    public ApiResponse<QualityComparison> checkComplex(@PathVariable long id,
            @Valid @RequestBody QualityComparisonRequest.Check request, Principal actor) {
        return new ApiResponse<>(comparison.checkComplex(id, request, actor.getName()));
    }
}
