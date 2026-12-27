package com.toadzip.backend.announcement.home.service;

import com.toadzip.backend.announcement.home.domain.RecruitedHome;
import com.toadzip.backend.announcement.home.dto.HomeResponse;
import com.toadzip.backend.announcement.home.repository.RecruitedHomeRepository;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 공고와 단지 상세가 모집하는 집을 읽는 입구. 집이 속한 공급행 ID마다 주택목록 순서로 돌려주고, 집이 없는 공급행은 나오지 않는다. 공급표에 없는
 * 공급행(관리자가 뺀 행)의 집은 부르는 쪽이 공급표를 따라 읽으며 저절로 빠진다. 호출하는 쪽의 트랜잭션 안에서 쓴다.
 */
@Component
@RequiredArgsConstructor
public class RecruitedHomes {

    private final RecruitedHomeRepository homes;

    /** 공고 하나가 모집하는 모든 집. */
    public Map<Long, List<HomeResponse>> ofAnnouncement(long announcementId) {
        return bySupplyRow(homes.findAllByAnnouncementId(announcementId));
    }

    /** 주어진 공고들이 단지 하나에서 모집하는 집. */
    public Map<Long, List<HomeResponse>> ofComplex(long complexId, Collection<Long> announcementIds) {
        return bySupplyRow(homes.findAllByBuildingAndAnnouncements(complexId, announcementIds));
    }

    /**
     * 공급행이 여러 집을 묶어 신청받는 주택군인지. 집마다 따로 신청하는 공고는 공급행이 집 한 채이고 이름도 그 집 이름이다({@link HomeSupplySheet}).
     * 공고와 단지 상세가 같은 답을 내도록 여기서만 가린다.
     */
    public static boolean grouped(String supplyRowName, List<HomeResponse> homesOfRow) {
        return homesOfRow.stream().anyMatch(home -> !home.name().equals(supplyRowName));
    }

    private static Map<Long, List<HomeResponse>> bySupplyRow(List<RecruitedHome> found) {
        return found.stream().collect(Collectors.groupingBy(home -> home.getSupplyRow().getId(),
                Collectors.mapping(HomeResponse::from, Collectors.toList())));
    }
}
