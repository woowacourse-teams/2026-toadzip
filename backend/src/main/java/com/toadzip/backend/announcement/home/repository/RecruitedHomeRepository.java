package com.toadzip.backend.announcement.home.repository;

import com.toadzip.backend.announcement.home.domain.RecruitedHome;
import com.toadzip.backend.announcement.home.dto.HomeCount;
import com.toadzip.backend.announcement.home.dto.SavedReserve;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RecruitedHomeRepository extends JpaRepository<RecruitedHome, Long> {

    /** 공고의 집을 주택목록 순서로 읽는다. 금액과 건물도 함께 읽는다. */
    @Query("""
            SELECT DISTINCT home
            FROM RecruitedHome home
            JOIN FETCH home.building
            LEFT JOIN FETCH home.leases lease
            LEFT JOIN FETCH lease.cell cell
            LEFT JOIN FETCH cell.target
            WHERE home.announcement.id = :announcementId
            ORDER BY home.displayOrder ASC, home.id ASC
            """)
    List<RecruitedHome> findAllByAnnouncementId(@Param("announcementId") long announcementId);

    /** 한 건물에서 주어진 공고들이 모집하는 집을 공고마다 주택목록 순서로 읽는다. */
    @Query("""
            SELECT DISTINCT home
            FROM RecruitedHome home
            JOIN FETCH home.building
            LEFT JOIN FETCH home.leases lease
            LEFT JOIN FETCH lease.cell cell
            LEFT JOIN FETCH cell.target
            WHERE home.building.id = :complexId AND home.announcement.id IN :announcementIds
            ORDER BY home.displayOrder ASC, home.id ASC
            """)
    List<RecruitedHome> findAllByBuildingAndAnnouncements(@Param("complexId") long complexId,
            @Param("announcementIds") Collection<Long> announcementIds);

    /** 공고 단지마다 모집하는 집 수. 집이 없는 공고 단지는 나오지 않는다. */
    @Query("""
            SELECT new com.toadzip.backend.announcement.home.dto.HomeCount(home.supplyRow.announcementComplex.id, COUNT(home))
            FROM RecruitedHome home
            WHERE home.announcement.id = :announcementId
            GROUP BY home.supplyRow.announcementComplex.id
            """)
    List<HomeCount> countByAnnouncementComplex(@Param("announcementId") long announcementId);

    /** 집을 저장한 주택군마다 함께 저장한 예비입주자 모집인원. 비워 둔 주택군은 나오지 않는다. */
    @Query("""
            SELECT new com.toadzip.backend.announcement.home.dto.SavedReserve(MAX(complex.sourceComplexName), MAX(quota.householdCount))
            FROM SupplyQuota quota
            JOIN quota.members cell
            JOIN cell.supplyRow supplyRow
            JOIN supplyRow.announcementComplex complex
            WHERE quota.announcement.id = :announcementId
                AND quota.kind = com.toadzip.backend.announcement.supply.domain.SupplyQuota.Kind.RESERVE
                AND EXISTS (SELECT home.id FROM RecruitedHome home WHERE home.supplyRow = supplyRow)
            GROUP BY quota.id
            """)
    List<SavedReserve> findReservesByAnnouncementId(@Param("announcementId") long announcementId);

    /** 금액은 외래키가 함께 지운다. 새 목록을 넣기 전에 DB에서 먼저 지워 같은 집의 유일 제약에 걸리지 않게 한다. */
    @Modifying(flushAutomatically = true)
    @Query(value = "DELETE FROM recruited_homes WHERE announcement_id = :announcementId", nativeQuery = true)
    int deleteAllByAnnouncementId(@Param("announcementId") long announcementId);
}
