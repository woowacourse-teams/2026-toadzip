package com.toadzip.backend.eligibility.controller;

import com.toadzip.backend.eligibility.dto.EligibilityResponses.BasicComparisonDetail;
import com.toadzip.backend.eligibility.dto.EligibilityResponses.BasicComparisonSummary;
import com.toadzip.backend.eligibility.service.BasicComparisonQueryService;
import com.toadzip.backend.global.response.ApiResponse;
import com.toadzip.backend.global.security.LoginUser;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Preserves the basic-condition comparison contract separately from eligibility decisions. */
@RestController
@RequestMapping("/api/v2")
public class BasicComparisonController {
    private final BasicComparisonQueryService queries;

    public BasicComparisonController(BasicComparisonQueryService queries) {
        this.queries = queries;
    }

    @GetMapping("/announcements/{announcementId}/basic-comparison")
    public ResponseEntity<ApiResponse<BasicComparisonDetail>> detail(
            @LoginUser long userId, @PathVariable long announcementId) {
        return privateResponse(queries.detail(userId, announcementId));
    }

    @GetMapping("/eligibility/summary")
    public ResponseEntity<ApiResponse<BasicComparisonSummary>> summary(@LoginUser long userId) {
        return privateResponse(queries.summary(userId));
    }

    private <T> ResponseEntity<ApiResponse<T>> privateResponse(T data) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new ApiResponse<>(data));
    }
}
