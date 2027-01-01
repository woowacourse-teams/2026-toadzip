package com.toadzip.backend.eligibility.domain;

import java.util.List;

/** 새로 지원 가능해진 발견이 지금도 유효한지와, 그 공고의 최신 정정본, 지원 가능한 신청 단위가 남아 있는 지역. */
public record RegionalDiscovery(State state, long announcementId, List<String> regions) {
    public RegionalDiscovery {
        regions = List.copyOf(regions);
    }

    public static RegionalDiscovery gone() {
        return new RegionalDiscovery(State.GONE, 0, List.of());
    }

    public static RegionalDiscovery rechecking() {
        return new RegionalDiscovery(State.RECHECKING, 0, List.of());
    }

    public static RegionalDiscovery current(long announcementId, List<String> regions) {
        return new RegionalDiscovery(State.CURRENT, announcementId, regions);
    }

    public enum State {
        CURRENT,
        /** 공고나 회원 조건이 바뀌어 다시 판정하는 중이다. */
        RECHECKING,
        /** 더는 지원할 수 없거나 회원이 이미 확인했다. */
        GONE
    }
}
