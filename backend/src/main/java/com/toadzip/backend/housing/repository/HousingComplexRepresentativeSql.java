package com.toadzip.backend.housing.repository;

import com.toadzip.backend.announcement.complex.repository.AnnouncementComplexLinkSql;

/**
 * 단지 검색 조회(목록·지도·지도 집계)가 함께 시작하는 WITH 절. 지도 집계 SQL(MapClusteringAggregateSqlBuilder)도 이 CTE 이름
 * representative와 단지 별칭 housing_complex에 문자열로 기댄다. 금액 범위와 금액 필터가 쓰는 현재 공급조건·집 CTE도 여기에 두어
 * 필터 술어를 쓰는 모든 조회에서 보인다. {@code :today}가 필요하다.
 */
public final class HousingComplexRepresentativeSql {

    public static final String WITH_CLAUSE = """
            WITH latest_leaf AS (
                SELECT announcement.*
                FROM announcements announcement
                WHERE announcement.admin_deleted = false AND announcement.release_status = 'PUBLISHED' AND NOT EXISTS (
                    SELECT 1 FROM announcements successor
                    WHERE successor.previous_announcement_id = announcement.id AND successor.admin_deleted = false
                      AND successor.release_status = 'PUBLISHED'
                )
                  AND announcement.status NOT IN ('CANCELLATION', '취소공고')
            ), representative AS (
                SELECT DISTINCT ON (link.housing_complex_id)
                       link.housing_complex_id,
                       announcement.id AS announcement_id,
                       announcement.id,
                       announcement.status,
                       announcement.application_schedule_reviewed,
                       announcement.status AS publication_type,
                       announcement.recruitment_type,
                       announcement.posted_date,
                       announcement.application_start_date,
                       announcement.application_end_date
                FROM %s link
                JOIN latest_leaf announcement ON announcement.id = link.announcement_id
                ORDER BY link.housing_complex_id, announcement.posted_date DESC, announcement.id DESC
            )
            """.formatted(AnnouncementComplexLinkSql.LINKS) + HousingTypePriceSql.CURRENT_SUPPLY_CTE
            + HousingTypePriceSql.CURRENT_HOME_CTE;

    public static final String LEFT_JOIN = """
            LEFT JOIN representative ON representative.housing_complex_id = housing_complex.id
            """;

    private HousingComplexRepresentativeSql() {
    }
}
