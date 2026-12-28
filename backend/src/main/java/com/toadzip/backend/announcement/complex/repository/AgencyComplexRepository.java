package com.toadzip.backend.announcement.complex.repository;

import com.toadzip.backend.announcement.complex.domain.AgencyComplex;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.complex.domain.LinkedAgencyComplex;
import com.toadzip.backend.housing.domain.AgencyCode;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface AgencyComplexRepository extends JpaRepository<AgencyComplex, Long> {

    List<AgencyComplex> findAllByAnnouncementOrderByIdAsc(Announcement announcement);

    List<AgencyComplex> findAllByAnnouncementIdOrderByIdAsc(long announcementId);

    /** 휴지통이 아닌 공고에서 이 단지에 이어진 준비 단지. 단지 이름을 기관 단지명으로 맞출 때 공고마다 이름이 다른지 본다. */
    List<AgencyComplex> findAllByHousingComplexIdAndAnnouncementAdminDeletedFalse(long housingComplexId);

    /** 휴지통에 없는 공고의 준비 단지가 이 단지를 가리키는지. */
    boolean existsByHousingComplexIdAndAnnouncementAdminDeletedFalse(long housingComplexId);

    /** 이 공고의 준비 단지가 휴지통 단지를 가리키는지. */
    boolean existsByAnnouncementIdAndHousingComplexAdminDeletedTrue(long announcementId);

    /** 이 기관 공고의 준비 단지와 거기에 이어진 제품 단지. 휴지통 단지는 뺀다. */
    @Query("""
            SELECT new com.toadzip.backend.announcement.complex.domain.LinkedAgencyComplex(
                announcement.sourceAnnouncementIdentifier, complex.sourceComplexName, complex.roadAddress, housing.id)
            FROM AgencyComplex complex JOIN complex.announcement announcement JOIN complex.housingComplex housing
            WHERE announcement.provider = :agency AND housing.adminDeleted = false
            """)
    List<LinkedAgencyComplex> findAllLinked(AgencyCode agency);
}
