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

    List<HousingComplex> findAllBySupplyTypeAndAdminDeletedFalseOrderByIdAsc(RentalType supplyType);

    /**
     * 도로명주소·공급유형·단지명이 같은 휴지통 밖 단지의 ID. 주소와 이름은 공백을 빼고 비교한다. 유니크 인덱스
     * uk_housing_complexes_place_supply_name과 같은 기준이다.
     */
    @Query("""
            SELECT complex.id
            FROM HousingComplex complex
            WHERE complex.adminDeleted = false AND complex.supplyType = :supplyType
              AND REPLACE(complex.address.roadAddress, ' ', '') = REPLACE(:roadAddress, ' ', '')
              AND REPLACE(complex.name, ' ', '') = REPLACE(:name, ' ', '')
            """)
    List<Long> findActiveIdsBySamePlaceAndName(
            @Param("roadAddress") String roadAddress,
            @Param("supplyType") RentalType supplyType,
            @Param("name") String name
    );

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

    /** 필지가 같은 단지. 휴지통 단지도 함께 찾는다. */
    @Query("SELECT complex FROM HousingComplex complex WHERE complex.address.pnu = :pnu ORDER BY complex.id")
    List<HousingComplex> findAllIncludingTrashByPnu(@Param("pnu") String pnu);

    /** 공백을 뺀 저장 주소에 part(도로명이나 동·번지)가 들어간 단지. 휴지통 단지도 함께 찾는다. 같은 곳인지는 호출한 쪽이 다시 확인한다. */
    @Query("""
            SELECT complex
            FROM HousingComplex complex
            WHERE REPLACE(complex.address.roadAddress, ' ', '') LIKE CONCAT('%', :part, '%')
            ORDER BY complex.id
            """)
    List<HousingComplex> findAllIncludingTrashByAddressPart(@Param("part") String part);
}
