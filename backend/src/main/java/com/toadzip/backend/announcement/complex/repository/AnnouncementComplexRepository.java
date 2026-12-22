package com.toadzip.backend.announcement.complex.repository;

import com.toadzip.backend.announcement.complex.domain.AnnouncementComplex;
import com.toadzip.backend.announcement.domain.Announcement;
import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AnnouncementComplexRepository extends JpaRepository<AnnouncementComplex, Long> {

    List<AnnouncementComplex> findAllByAnnouncementOrderByIdAsc(Announcement announcement);

    /** 휴지통에 없는 공고의 공고 단지가 이 단지를 가리키는지. 공개 연결 규칙과 달리 제외 행만 남은 공고 단지도 센다. */
    boolean existsByHousingComplexesIdAndAnnouncementAdminDeletedFalse(long housingComplexId);

    /** 이 공고의 공고 단지가 휴지통 단지를 가리키는지. 공개 연결 규칙과 달리 제외 행만 남은 공고 단지도 센다. */
    boolean existsByAnnouncementIdAndHousingComplexesAdminDeletedTrue(long announcementId);

    /** 이 공고 단지의 주택목록에 있는 집의 건물(단지 ID). 주택목록이 없으면 비어 있다. */
    @Query(value = """
            SELECT DISTINCT home.housing_complex_id
            FROM recruited_homes home
            JOIN supply_rows supply_row ON supply_row.id = home.supply_row_id
            WHERE supply_row.announcement_complex_id = :announcementComplexId
            """, nativeQuery = true)
    Set<Long> findHomeBuildingIds(@Param("announcementComplexId") long announcementComplexId);
}
