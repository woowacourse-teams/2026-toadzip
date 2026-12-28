package com.toadzip.backend.announcement.result.repository;

import com.toadzip.backend.announcement.result.domain.PublishedRecruitmentResult;
import com.toadzip.backend.announcement.result.domain.PurchasedRentalProgram;
import com.toadzip.backend.announcement.result.domain.RecruitmentPlace;
import com.toadzip.backend.announcement.result.domain.RecruitmentResult;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface RecruitmentResultRepository extends JpaRepository<PublishedRecruitmentResult, Long> {

    /** 저장된 자료의 기준일. 받은 적이 없으면 비어 있다. */
    @Query("SELECT max(row.dataDate) FROM PublishedRecruitmentResult row")
    Optional<LocalDate> findDataDate();

    @Query("""
            SELECT row.result FROM PublishedRecruitmentResult row
            WHERE row.result.program = :program AND row.result.place IN :places
            """)
    List<RecruitmentResult> findAllIn(PurchasedRentalProgram program, Collection<RecruitmentPlace> places);
}
