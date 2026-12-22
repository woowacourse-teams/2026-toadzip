package com.toadzip.backend.housing.dto.response;

import com.toadzip.backend.announcement.home.dto.HomeResponse;
import java.util.List;

/** 현재 공고 하나가 이 건물에서 모집하는 집. 공고의 주택목록 순서다. */
public record CurrentAnnouncementHomesResponse(long announcementId, List<HomeResponse> homes) {

    public CurrentAnnouncementHomesResponse {
        homes = List.copyOf(homes);
    }
}
