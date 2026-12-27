package com.toadzip.backend.housing.repository;

import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.dto.request.AdminSearch;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.query.domain.ComplexSort;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ComplexSummaryQueryRepository {

    /**
     * 단지는 원천 갱신이 없어 원천 검토가 생기지 않는다. 그래서 원천 검토 필터(review)를 켜면 단지가 하나도 나오지 않는다.
     * 단지명은 공백·'-'와 블록 접미어(BL·블록·블럭)를 빼고도 비교한다. 공고문은 "동탄2 A63BL", 단지는 "화성동탄2 A63블록"처럼
     * 블록 표기가 달라서다. 키워드 패턴의 이스케이프(!)는 그대로 남는다.
     */
    private static final String ADMIN_SEARCH_FROM = " FROM housing_complexes c " + ComplexVerificationSql.LATEST_REVIEW + """
            WHERE c.admin_deleted = :deleted
              AND :review = false
              AND (lower(c.name) LIKE :keyword ESCAPE '!' OR lower(c.road_address) LIKE :keyword ESCAPE '!'
                  OR regexp_replace(lower(c.name), '[[:space:]-]', '', 'g') LIKE regexp_replace(
                      regexp_replace(:keyword, '([0-9])(bl|블록|블럭)($|[^a-z])', '\\1\\3', 'g'), '[[:space:]-]', '', 'g') ESCAPE '!'
                  OR lower(c.source_complex_identifier) = :identifier)
              AND (:provider = '' OR c.provider IN (:provider, :providerLegacy))
              AND (:rental = '' OR c.supply_type IN (:rental, :rentalLegacy))
              AND (:region = '' OR c.province_code = :region OR c.city_county_district_code = :region)
            """ + " AND (:verification = '' OR (" + ComplexVerificationSql.STATUS + ") = :verification)";

    /** IN 목록은 비울 수 없어 늘 넣어 두는, 어느 단지도 갖지 않는 ID. */
    private static final long NO_COMPLEX = 0;

    private static final String ADMIN_COUNTS_SQL = """
            SELECT COUNT(*) AS total, COUNT(*) FILTER (WHERE %s) AS recruiting,
                COUNT(*) FILTER (WHERE h.latitude IS NULL OR h.longitude IS NULL) AS missing_coordinates%s
            FROM housing_complexes h WHERE h.admin_deleted = false
            """.formatted(ComplexRecruitingSql.predicate("h"), agencyCountColumns());

    private final EntityManager entities;
    private final JdbcClient jdbcClient;

    private final ComplexSummarySqlBuilder sqlBuilder;

    public ComplexSummaryQueryRepository(JdbcClient jdbcClient, ComplexSummarySqlBuilder sqlBuilder,
            EntityManager entities) {
        this.entities = entities;
        this.jdbcClient = jdbcClient;
        this.sqlBuilder = sqlBuilder;
    }

    /** @param within 이 단지들 안에서만 찾는다. null이면 모든 단지 */
    public Page<HousingComplex> searchAdmin(AdminSearch search, String verification, boolean recruiting,
            boolean missingCoordinates, Collection<Long> within, LocalDate today) {
        String where = ADMIN_SEARCH_FROM
                + " AND (:recruiting = false OR " + ComplexRecruitingSql.predicate("c") + ")"
                + " AND (:missingCoordinates = false OR c.latitude IS NULL OR c.longitude IS NULL)"
                + " AND (:anywhere = true OR c.id IN (:within))";
        Query count = bindAdmin(entities.createNativeQuery("SELECT count(*)" + where), search, verification,
                recruiting, missingCoordinates, within, today);
        Query query = bindAdmin(entities.createNativeQuery("SELECT c.*" + where
                + " ORDER BY c.created_at DESC NULLS LAST, c.id DESC", HousingComplex.class), search, verification,
                recruiting, missingCoordinates, within, today);
        query.setFirstResult(search.page() * search.pageSize()).setMaxResults(search.pageSize());
        @SuppressWarnings("unchecked")
        List<HousingComplex> items = query.getResultList();
        return new PageImpl<>(items, PageRequest.of(search.page(), search.pageSize()),
                ((Number) count.getSingleResult()).longValue());
    }

    private Query bindAdmin(Query query, AdminSearch search, String verification, boolean recruiting,
            boolean missingCoordinates, Collection<Long> within, LocalDate today) {
        Set<Long> complexIds = new HashSet<>(Set.of(NO_COMPLEX));
        if (within != null) {
            complexIds.addAll(within);
        }
        return query.setParameter("keyword", search.pattern()).setParameter("identifier", search.identifier())
                .setParameter("provider", search.providerCode()).setParameter("providerLegacy", search.providerLegacy())
                .setParameter("rental", search.rentalCode()).setParameter("rentalLegacy", search.rentalLegacy())
                .setParameter("region", search.regionCode()).setParameter("deleted", search.deleted())
                .setParameter("review", search.review()).setParameter("verification", verification)
                .setParameter("recruiting", recruiting).setParameter("missingCoordinates", missingCoordinates)
                .setParameter("anywhere", within == null).setParameter("within", complexIds)
                .setParameter("today", today);
    }

    public List<ComplexSummaryRow> findAll(HousingComplexSearchCondition condition) {
        ComplexSummarySqlQuery query = sqlBuilder.buildMapQuery(condition);
        return execute(query);
    }

    public List<ComplexSummaryRow> findPage(
            HousingComplexSearchCondition condition,
            ComplexSort sort,
            ComplexSummaryCursor cursor,
            int limit
    ) {
        ComplexSummarySqlQuery query = sqlBuilder.buildListQuery(condition, sort, cursor, limit);
        return execute(query);
    }

    public long count(HousingComplexSearchCondition condition) {
        ComplexSummarySqlQuery query = sqlBuilder.buildCountQuery(condition);
        return jdbcClient.sql(query.sql()).params(query.parameters()).query(Long.class).single();
    }

    /** 단지는 원천 갱신이 없어 원천 검토 필요 단지는 늘 0이다. 응답 필드는 관리자 화면 호환을 위해 둔다. */
    public AdminCounts countForAdmin(LocalDate today) {
        return jdbcClient.sql(ADMIN_COUNTS_SQL).param("today", today).query((row, index) -> new AdminCounts(
                row.getLong("total"), row.getLong("recruiting"), row.getLong("missing_coordinates"),
                0L, agencyCounts(row))).single();
    }

    /** 공고 원천을 수집하는 기관마다 단지 수 열 하나. 옛 저장값(기관 이름)으로 남은 단지도 함께 센다. */
    private static String agencyCountColumns() {
        return AgencyCode.collected().stream()
                .map(agency -> ",%n    COUNT(*) FILTER (WHERE h.provider IN ('%s', '%s')) AS %s".formatted(
                        agency.name(), agency.legacyStoredValue(), agencyCountColumn(agency)))
                .collect(Collectors.joining());
    }

    private static String agencyCountColumn(AgencyCode agency) {
        return "agency_" + agency.name().toLowerCase(Locale.ROOT);
    }

    private static Map<AgencyCode, Long> agencyCounts(ResultSet row) throws SQLException {
        Map<AgencyCode, Long> counts = new EnumMap<>(AgencyCode.class);
        for (AgencyCode agency : AgencyCode.collected()) {
            counts.put(agency, row.getLong(agencyCountColumn(agency)));
        }
        return counts;
    }

    private ComplexSummaryRow mapRow(ResultSet resultSet, int rowNumber) throws SQLException {
        return new ComplexSummaryRow(
                resultSet.getLong("complex_id"),
                resultSet.getString("name"),
                resultSet.getString("image_url"),
                resultSet.getString("province_code"),
                resultSet.getString("city_county_district_code"),
                resultSet.getString("legal_dong_code"),
                resultSet.getString("rental_type"),
                resultSet.getString("agency_code"),
                resultSet.getBigDecimal("latitude"),
                resultSet.getBigDecimal("longitude"),
                resultSet.getBigDecimal("exclusive_area_min"),
                resultSet.getBigDecimal("exclusive_area_max"),
                resultSet.getBigDecimal("deposit_min"),
                resultSet.getBigDecimal("deposit_max"),
                resultSet.getBigDecimal("monthly_rent_min"),
                resultSet.getBigDecimal("monthly_rent_max"),
                resultSet.getObject("announcement_id", Long.class),
                resultSet.getString("publication_type"),
                resultSet.getObject("posted_date", LocalDate.class),
                resultSet.getObject("application_start_date", LocalDate.class),
                resultSet.getObject("application_end_date", LocalDate.class),
                resultSet.getObject("completion_date", LocalDate.class),
                ApplicationStatus.find(resultSet.getString("application_status")).orElse(null),
                resultSet.getObject("confirmed_application_end_date", LocalDate.class)
        );
    }

    private List<ComplexSummaryRow> execute(ComplexSummarySqlQuery query) {
        return jdbcClient.sql(query.sql())
                .params(query.parameters())
                .query(this::mapRow)
                .list();
    }

    /** @param agencies 공고 원천을 수집하는 기관별 단지 수 */
    public record AdminCounts(long total, long recruiting, long missingCoordinates, long reviewRequired,
            Map<AgencyCode, Long> agencies) {
    }
}
