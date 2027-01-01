package com.toadzip.backend.housing.dto.response;

import com.toadzip.backend.announcement.home.dto.HomeResponse;
import java.util.List;

/**
 * 현재 공고 하나가 이 건물에서 모집하는 집. 공고의 주택목록 순서다. groups는 이 집들을 묶어 신청받는 주택군이고, 집마다 따로 신청하면 비어 있다.
 */
public record CurrentAnnouncementHomesResponse(long announcementId, List<Group> groups, List<HomeResponse> homes) {

    public CurrentAnnouncementHomesResponse {
        groups = List.copyOf(groups);
        homes = List.copyOf(homes);
    }

    /** 주택군 하나. waitlistCount는 이 건물만이 아니라 주택군 전체의 예비입주자 모집인원이고, 모르면 null이다. */
    public record Group(String name, Integer waitlistCount) {
    }
}
