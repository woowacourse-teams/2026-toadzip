package com.toadzip.backend.housing.floorplan.domain;

import com.toadzip.backend.housing.domain.AgencyCode;
import java.time.LocalDate;

/**
 * 평면도를 내놓은 기관 공고나 공공데이터.
 *
 * @param key 기관 안에서 원천 하나를 가리키는 값
 * @param publishedDate 게시일. 모르면 비어 있다
 */
public record FloorPlanSource(
        AgencyCode agency, FloorPlanSourceKind kind, String key, String name, LocalDate publishedDate, String url
) {

    public static FloorPlanSource announcement(
            AgencyCode agency, String key, String name, LocalDate postedDate, String url
    ) {
        return new FloorPlanSource(agency, FloorPlanSourceKind.ANNOUNCEMENT, key, name, postedDate, url);
    }
}
