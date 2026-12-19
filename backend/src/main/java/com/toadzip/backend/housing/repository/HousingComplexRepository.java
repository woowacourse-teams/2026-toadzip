package com.toadzip.backend.housing.repository;

import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalType;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface HousingComplexRepository extends JpaRepository<HousingComplex, Long> {
    List<HousingComplex> findByNameAndProviderInAndAdminDeletedFalse(String name, List<AgencyCode> providers);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT complex FROM HousingComplex complex WHERE complex.id = :id")
    Optional<HousingComplex> findByIdForUpdate(@Param("id") long id);

    @Query("""
            SELECT complex
            FROM HousingComplex complex
            WHERE complex.adminDeleted = false AND complex.address.pnu = :pnu
              AND complex.supplyType = :supplyType
            """)
    List<HousingComplex> findAllByPnuAndSupplyType(
            @Param("pnu") String pnu,
            @Param("supplyType") RentalType supplyType
    );

    @Query("""
            SELECT complex
            FROM HousingComplex complex
            WHERE complex.adminDeleted = false AND complex.address.pnu = :pnu
            ORDER BY complex.totalHouseholdCount DESC NULLS LAST, complex.id
            """)
    List<HousingComplex> findAllByPnu(@Param("pnu") String pnu);

    /** 같은 시도에서 도로명이 들어간 휴지통 밖 단지. 같은 건물번호인지는 호출한 쪽이 주소 키로 다시 확인한다. */
    @Query("""
            SELECT complex
            FROM HousingComplex complex
            WHERE complex.adminDeleted = false AND complex.address.provinceCode = :provinceCode
              AND REPLACE(complex.address.roadAddress, ' ', '') LIKE CONCAT('%', :road, '%')
            ORDER BY complex.id
            """)
    List<HousingComplex> findAllActiveByRoadName(@Param("provinceCode") String provinceCode, @Param("road") String road);

    /** 도로명이 들어간 휴지통 밖 단지. 시도 코드 없이 주소 글자만 있을 때 쓴다. 같은 (시도, 도로명, 건물번호)인지는 호출한 쪽이 다시 확인한다. */
    @Query("""
            SELECT complex
            FROM HousingComplex complex
            WHERE complex.adminDeleted = false AND REPLACE(complex.address.roadAddress, ' ', '') LIKE CONCAT('%', :road, '%')
            ORDER BY complex.id
            """)
    List<HousingComplex> findAllActiveByRoad(@Param("road") String road);
}
