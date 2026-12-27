package com.toadzip.backend.eligibility.controller;

import com.toadzip.backend.eligibility.dto.EligibilityGuideResponse;
import com.toadzip.backend.eligibility.service.EligibilityGuideService;
import com.toadzip.backend.global.response.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** 로그인 없이 읽는 신청자격 안내. 회원 조건과의 비교는 {@link EligibilityController}가 맡는다. */
@RestController
public class EligibilityGuideController {
    private final EligibilityGuideService guides;

    public EligibilityGuideController(EligibilityGuideService guides) {
        this.guides = guides;
    }

    @GetMapping("/api/v2/announcements/{announcementId}/eligibility-guide")
    public ApiResponse<EligibilityGuideResponse> guide(@PathVariable long announcementId) {
        return new ApiResponse<>(guides.guide(announcementId));
    }
}
