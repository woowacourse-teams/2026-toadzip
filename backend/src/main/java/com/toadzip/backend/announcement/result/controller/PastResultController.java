package com.toadzip.backend.announcement.result.controller;

import com.toadzip.backend.announcement.result.dto.PastResultsResponse;
import com.toadzip.backend.announcement.result.service.PastResultQueryService;
import com.toadzip.backend.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class PastResultController {

    private final PastResultQueryService service;

    @Operation(summary = "공고의 지난 모집 결과 조회", description = "LH가 공개한 매입임대(청년, 신혼·신생아, 든든전세) 모집 결과에서 "
            + "이 공고와 같은 유형·같은 시군구의 지난 모집을 돌려줍니다. 견줄 결과가 없으면 빈 목록입니다.")
    @GetMapping("/api/v1/announcements/{announcementId}/past-results")
    public ApiResponse<PastResultsResponse> getPastResults(@PathVariable long announcementId) {
        return new ApiResponse<>(service.get(announcementId));
    }
}
