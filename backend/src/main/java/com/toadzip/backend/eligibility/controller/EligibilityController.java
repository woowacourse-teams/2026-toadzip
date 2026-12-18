package com.toadzip.backend.eligibility.controller;

import com.toadzip.backend.eligibility.dto.EligibilityDetail;
import com.toadzip.backend.eligibility.dto.EligibilityProcessingResponses.Discoveries;
import com.toadzip.backend.eligibility.dto.EligibilityProcessingResponses.Progress;
import com.toadzip.backend.eligibility.service.EligibilityQueryService;
import com.toadzip.backend.global.response.ApiResponse;
import com.toadzip.backend.global.security.LoginUser;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class EligibilityController {
    private final EligibilityQueryService queries;

    public EligibilityController(EligibilityQueryService queries) {
        this.queries = queries;
    }

    @GetMapping("/api/v2/eligibility/processing")
    public ResponseEntity<ApiResponse<Progress>> progress(@LoginUser long userId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new ApiResponse<>(
                queries.progress(userId)));
    }

    @GetMapping("/api/v2/eligibility/discoveries")
    public ResponseEntity<ApiResponse<Discoveries>> discoveries(@LoginUser long userId,
            @RequestParam(defaultValue = "0") long afterAnnouncementId, @RequestParam(defaultValue = "25") int limit) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new ApiResponse<>(
                queries.discoveries(userId, afterAnnouncementId, limit)));
    }

    @PostMapping("/api/v2/eligibility/discoveries/{rootAnnouncementId}/ack")
    public ResponseEntity<Void> acknowledge(@LoginUser long userId, @PathVariable long rootAnnouncementId,
            @RequestParam UUID eventId) {
        queries.acknowledge(userId, rootAnnouncementId, eventId);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/api/v2/announcements/{announcementId}/eligibility")
    public ResponseEntity<ApiResponse<EligibilityDetail>> detail(@LoginUser long userId,
            @PathVariable long announcementId, @RequestParam(required = false) String region) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new ApiResponse<>(
                queries.detail(userId, announcementId, region)));
    }

    @GetMapping("/api/v2/eligibility/announcements")
    public ResponseEntity<ApiResponse<List<EligibilityDetail>>> details(@LoginUser long userId,
            @RequestParam List<Long> announcementIds, @RequestParam(required = false) String region) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new ApiResponse<>(
                queries.details(userId, announcementIds, region)));
    }
}
