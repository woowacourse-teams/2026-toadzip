package com.toadzip.backend.ingest.kapt.repository;

import com.toadzip.backend.ingest.kapt.domain.KaptMaintenanceFee;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface KaptMaintenanceFeeRepository extends JpaRepository<KaptMaintenanceFee, Long> {

    Optional<KaptMaintenanceFee> findByKaptCodeAndFeeMonth(String kaptCode, LocalDate feeMonth);

    List<KaptMaintenanceFee> findAllByFeeMonth(LocalDate feeMonth);

    /** 단지 한 곳의 금액이 올라온 관리비를 최근 달부터. */
    List<KaptMaintenanceFee> findAllByKaptCodeAndPublishedTrueAndFeeMonthGreaterThanEqualOrderByFeeMonthDesc(
            String kaptCode, LocalDate from);

    /** 금액이 올라온 관리비를 최근 달부터. */
    List<KaptMaintenanceFee> findAllByPublishedTrueAndFeeMonthGreaterThanEqualOrderByFeeMonthDesc(LocalDate from);
}
