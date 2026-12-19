package com.toadzip.backend.announcement.complex.repository;

import com.toadzip.backend.announcement.complex.domain.AgencyComplex;
import com.toadzip.backend.announcement.domain.Announcement;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AgencyComplexRepository extends JpaRepository<AgencyComplex, Long> {

    List<AgencyComplex> findAllByAnnouncementOrderByIdAsc(Announcement announcement);

    List<AgencyComplex> findAllByAnnouncementIdOrderByIdAsc(long announcementId);

    /** 휴지통이 아닌 공고에서 이 단지에 이어진 준비 단지. 단지 이름을 기관 단지명으로 맞출 때 공고마다 이름이 다른지 본다. */
    List<AgencyComplex> findAllByHousingComplexIdAndAnnouncementAdminDeletedFalse(long housingComplexId);

    /** 휴지통에 없는 공고의 준비 단지가 이 단지를 가리키는지. */
    boolean existsByHousingComplexIdAndAnnouncementAdminDeletedFalse(long housingComplexId);

    /** 이 공고의 준비 단지가 휴지통 단지를 가리키는지. */
    boolean existsByAnnouncementIdAndHousingComplexAdminDeletedTrue(long announcementId);
}
