package com.toadzip.backend.quality.controller;

import com.toadzip.backend.datachange.controller.AdminManagementApi;
import com.toadzip.backend.quality.domain.QualityResource;
import com.toadzip.backend.quality.dto.QualityComparison;
import com.toadzip.backend.quality.dto.QualityComparisonRequest;
import com.toadzip.backend.quality.service.QualityComparisonService;
import com.toadzip.backend.global.response.ApiResponse;
import com.toadzip.backend.writeownership.controller.WriteLocked;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import java.security.Principal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@AdminManagementApi
@RestController
@RequestMapping("/api/admin/quality/{resource}/{id}/comparison")
public class QualityComparisonController {
    private final QualityComparisonService comparison;

    public QualityComparisonController(QualityComparisonService comparison) {
        this.comparison = comparison;
    }

    @GetMapping
    public ApiResponse<QualityComparison> detail(@PathVariable QualityResource resource, @PathVariable long id,
            @RequestParam(defaultValue = "basic")
            @Pattern(regexp = QualityComparisonRequest.TARGET) String target) {
        return new ApiResponse<>(comparison.detail(resource, id, target));
    }

    @PutMapping
    @WriteLocked
    public ApiResponse<QualityComparison> update(@PathVariable QualityResource resource, @PathVariable long id,
            @Valid @RequestBody QualityComparisonRequest.Update request, Principal actor) {
        return new ApiResponse<>(comparison.update(resource, id, request, actor.getName()));
    }

    @PostMapping("/sources")
    @WriteLocked
    public ApiResponse<QualityComparison> link(@PathVariable QualityResource resource, @PathVariable long id,
            @Valid @RequestBody QualityComparisonRequest.Link request, Principal actor) {
        return new ApiResponse<>(comparison.link(resource, id, request, actor.getName()));
    }

    @DeleteMapping("/sources")
    @WriteLocked
    public ApiResponse<QualityComparison> unlink(@PathVariable QualityResource resource, @PathVariable long id,
            @Valid @RequestBody QualityComparisonRequest.Link request, Principal actor) {
        return new ApiResponse<>(comparison.unlink(resource, id, request, actor.getName()));
    }

    @PostMapping("/checks")
    @WriteLocked
    public ApiResponse<QualityComparison> check(@PathVariable QualityResource resource, @PathVariable long id,
            @Valid @RequestBody QualityComparisonRequest.Check request, Principal actor) {
        return new ApiResponse<>(comparison.check(resource, id, request, actor.getName()));
    }
}
