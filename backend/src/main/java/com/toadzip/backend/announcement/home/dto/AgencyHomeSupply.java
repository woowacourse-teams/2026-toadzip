package com.toadzip.backend.announcement.home.dto;

import java.util.List;

/**
 * 기관이 주택목록과 따로 알려 주는 공급 규모. groups는 주택군으로 모집하는 공고의 주택군이고, homeCount는 이 공고의 집 수다. 모르는 수는 null이다.
 */
public record AgencyHomeSupply(List<Group> groups, Integer homeCount) {

    public AgencyHomeSupply {
        groups = List.copyOf(groups);
    }

    /** reserveCount는 예비입주자 모집인원이다. 공급하는 집 수의 몇 배를 뽑으므로 집 수와 다르다. */
    public record Group(String name, Integer homeCount, Integer reserveCount) {
    }
}
