package com.toadzip.backend.ingest.kapt.repository;

import com.toadzip.backend.ingest.kapt.domain.KaptComplex;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface KaptComplexRepository extends JpaRepository<KaptComplex, Long> {

    Optional<KaptComplex> findByKaptCode(String kaptCode);

    List<KaptComplex> findAllByLegalDongCodeOrderByNameAscKaptCodeAsc(String legalDongCode);

    /** 단지 목록을 마지막으로 받은 시각. 받은 적이 없으면 비어 있다. */
    @Query("SELECT MAX(complex.listedAt) FROM KaptComplex complex")
    Optional<Instant> findLastListedAt();
}
