package com.toadzip.backend.announcement.home.dto;

import java.util.List;

/**
 * 주택목록을 읽은 결과와 저장을 요청할 때 고를 값. buildings는 list.buildings와, groups는 list.groups와 같은 순서다. agencyHomeCount는 기관이
 * 따로 알려 준 이 공고의 집 수이고 모르면 null이다.
 */
public record HomeListPreview(long version, HomeList list, List<BuildingMatch> buildings, List<GroupMatch> groups,
        Integer agencyHomeCount) {

    public HomeListPreview {
        buildings = List.copyOf(buildings);
        groups = List.copyOf(groups);
    }

    /**
     * 건물 하나를 단지로 정할 근거. registered는 같은 도로명주소에 이미 등록된 단지다. pnu와 totalHouseholdCount는 마이홈의 매입임대 건물에서 찾은
     * 필지와 임대 세대수이고, 없으면 null이다.
     */
    public record BuildingMatch(List<RegisteredBuilding> registered, String pnu, Integer totalHouseholdCount) {

        public BuildingMatch {
            registered = List.copyOf(registered);
        }
    }

    public record RegisteredBuilding(long housingComplexId, String name, String roadAddress, String rentalType) {
    }

    /**
     * 주택군 하나의 집 수. agencyHomeCount는 기관이 따로 알려 준 공급호수이고 모르면 null이다. reserveCount는 예비입주자 모집인원이고, 두 집 수가
     * 같을 때만 채운다. 다르면 목록과 기관 값 가운데 어느 쪽이 지금 모집인지 알 수 없다. savedReserveCount는 앞서 이 공고의 같은 주택군에 저장해 둔
     * 모집인원이고 없으면 null이다. 저장하면 공급표를 새로 쓰므로, 화면이 이 값을 이어 쓰지 않으면 지워진다.
     */
    public record GroupMatch(int homeCount, Integer agencyHomeCount, Integer reserveCount, Integer savedReserveCount) {
    }
}
