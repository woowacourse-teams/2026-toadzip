package com.toadzip.backend.announcement.result.repository;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 공고에서 모집하는 신청할 곳과 그 건물의 주소. */
@Repository
@RequiredArgsConstructor
public class RecruitingUnitRepository {

    private final JdbcClient jdbc;

    /** 제외하지 않은 공급행이 있는 신청할 곳만 읽는다. 건물이 여럿이면 주소마다 한 줄이다. */
    public List<UnitAddress> findAllByAnnouncementId(long announcementId) {
        return jdbc.sql("""
                SELECT DISTINCT unit.id AS unit_id, unit.source_complex_name AS unit_name, building.road_address
                FROM announcement_complexes unit
                JOIN announcement_complex_links link ON link.announcement_complex_id = unit.id
                JOIN housing_complexes building ON building.id = link.housing_complex_id
                WHERE unit.announcement_id = :announcementId
                  AND EXISTS (SELECT 1 FROM supply_rows supply_row
                      WHERE supply_row.announcement_complex_id = unit.id AND supply_row.admin_excluded = false)
                ORDER BY unit.id, building.road_address
                """).param("announcementId", announcementId).query(UnitAddress.class).list();
    }

    public record UnitAddress(long unitId, String unitName, String roadAddress) {
    }
}
