package com.toadzip.backend.housing.repository;

import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalType;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface HousingComplexRepository extends JpaRepository<HousingComplex, Long> {
    List<HousingComplex> findByNameAndProviderInAndAdminDeletedFalse(String name, List<AgencyCode> providers);

    /**
     * 단지명은 공백·'-'와 블록 접미어(BL·블록·블럭)를 빼고도 비교한다. 공고문은 "동탄2 A63BL", 단지는 "화성동탄2 A63블록"처럼
     * 블록 표기가 달라서다. 키워드 패턴의 이스케이프(!)는 그대로 남는다.
     */
    String ADMIN_SEARCH_FROM = " FROM housing_complexes c " + ComplexVerificationSql.LATEST_REVIEW + """
            WHERE c.admin_deleted = :deleted
              AND (:review = false OR c.source_review_required = true)
              AND (lower(c.name) LIKE :keyword ESCAPE '!' OR lower(c.road_address) LIKE :keyword ESCAPE '!'
                  OR regexp_replace(lower(c.name), '[[:space:]-]', '', 'g') LIKE regexp_replace(
                      regexp_replace(:keyword, '([0-9])(bl|블록|블럭)($|[^a-z])', '\\1\\3', 'g'), '[[:space:]-]', '', 'g') ESCAPE '!'
                  OR lower(c.source_complex_identifier) = :identifier)
              AND (:provider = '' OR c.provider IN (:provider, :providerLegacy))
              AND (:rental = '' OR c.supply_type IN (:rental, :rentalLegacy))
              AND (:region = '' OR c.province_code = :region OR c.city_county_district_code = :region)
            """ + " AND (:verification = '' OR (" + ComplexVerificationSql.STATUS + ") = :verification)";

    @Query(value = "SELECT c.*" + ADMIN_SEARCH_FROM + " ORDER BY c.created_at DESC NULLS LAST, c.id DESC",
            countQuery = "SELECT count(*)" + ADMIN_SEARCH_FROM, nativeQuery = true)
    Page<HousingComplex> searchAdmin(String keyword, String identifier, String provider, String providerLegacy,
            String rental, String rentalLegacy, String region, boolean deleted, boolean review, String verification,
            Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT complex FROM HousingComplex complex WHERE complex.id = :id")
    Optional<HousingComplex> findByIdForUpdate(@Param("id") long id);

    Optional<HousingComplex> findBySourceComplexIdentifier(String sourceComplexIdentifier);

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
