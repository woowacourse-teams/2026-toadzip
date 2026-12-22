package com.toadzip.backend.announcement.home.dto;

import java.util.List;

/**
 * 올린 주택목록을 읽은 결과와, 저장을 요청할 때 고를 값. registered는 list.buildings와 같은 순서로 같은 도로명주소에 이미 등록된 단지다.
 * supplyRows는 지금 공급표의 주택형이다.
 */
public record HomeListPreview(long version, HomeList list, List<List<RegisteredBuilding>> registered,
        List<SupplyRowOption> supplyRows) {

    public HomeListPreview {
        registered = registered.stream().map(List::copyOf).toList();
        supplyRows = List.copyOf(supplyRows);
    }

    public record RegisteredBuilding(long housingComplexId, String name, String roadAddress, String rentalType) {
    }

    public record SupplyRowOption(long supplyRowId, String complexName, String housingTypeName,
            List<RecruitedHomesRequest.Target> targets) {

        public SupplyRowOption {
            targets = List.copyOf(targets);
        }
    }
}
