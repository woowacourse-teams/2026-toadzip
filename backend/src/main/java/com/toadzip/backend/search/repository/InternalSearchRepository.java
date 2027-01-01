package com.toadzip.backend.search.repository;

import com.toadzip.backend.announcement.complex.repository.AnnouncementComplexLinkSql;
import com.toadzip.backend.announcement.complex.repository.UnlinkedComplexRegions;
import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import com.toadzip.backend.announcement.schedule.domain.ClosedAnnouncementFollowUp;
import com.toadzip.backend.announcement.schedule.repository.ApplicationScheduleSql;
import com.toadzip.backend.announcement.schedule.repository.ScheduleScope;
import com.toadzip.backend.global.persistence.LegacyStoredValue;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.search.domain.SearchSourceItem;
import com.toadzip.backend.search.domain.SearchType;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class InternalSearchRepository {

    private static final String LINKS = AnnouncementComplexLinkSql.LINKS;

    /** 수집하는 기관은 기관 이름으로도 검색한다. 기관 코드와 이름은 코드가 정한 상수라 SQL에 그대로 넣는다. */
    private static final String PROVIDER_NAME = AgencyCode.collected().stream()
            .map(agency -> "WHEN '%s' THEN '%s'".formatted(agency.name(), agency.displayName()))
            .collect(Collectors.joining(" ", "CASE announcement.provider ", " ELSE announcement.provider END"));

    private static final String LATEST_LEAF = """
            announcement.admin_deleted = false AND announcement.release_status = 'PUBLISHED' AND NOT EXISTS (
                SELECT 1 FROM announcements successor
                WHERE successor.previous_announcement_id = announcement.id AND successor.admin_deleted = false
                  AND successor.release_status = 'PUBLISHED'
            )
            """;

    private static final int PAST_ANNOUNCEMENT_PHASE = 2;

    private final JdbcClient jdbcClient;

    public InternalSearchRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public List<SearchSourceItem> findAnnouncements(IntegratedSearchCondition condition, int limit) {
        Map<String, Object> parameters = baseParameters(condition);
        parameters.put("limit", limit);
        parameters.put("followUpCutoff", ClosedAnnouncementFollowUp.cutoff(condition.today()));
        StringBuilder sql = new StringBuilder("""
                SELECT announcement.id,
                       announcement.name,
                       announcement.provider,
                       announcement.posted_date,
                       announcement.application_start_date,
                       announcement.application_end_date,
                       %s AS application_status,
                       %s AS announcement_phase,
                       COALESCE((
                           SELECT STRING_AGG(DISTINCT region_address.road_address, ' ')
                           FROM (
                               SELECT complex.road_address
                               FROM %s link
                               JOIN housing_complexes complex ON complex.id = link.housing_complex_id
                               WHERE link.announcement_id = announcement.id
                               UNION ALL
                               SELECT unlinked_address.road_address
                               FROM (%s) unlinked_address
                               WHERE unlinked_address.announcement_id = announcement.id
                           ) region_address
                       ), '') AS region_names,
                       (
                           SELECT complex.latitude
                           FROM %s link
                           JOIN housing_complexes complex ON complex.id = link.housing_complex_id
                           WHERE link.announcement_id = announcement.id
                             AND complex.latitude IS NOT NULL
                             AND complex.longitude IS NOT NULL
                           ORDER BY complex.id
                           LIMIT 1
                       ) AS latitude,
                       (
                           SELECT complex.longitude
                           FROM %s link
                           JOIN housing_complexes complex ON complex.id = link.housing_complex_id
                           WHERE link.announcement_id = announcement.id
                             AND complex.latitude IS NOT NULL
                             AND complex.longitude IS NOT NULL
                           ORDER BY complex.id
                           LIMIT 1
                       ) AS longitude
                FROM announcements announcement
                WHERE
                """.formatted(ApplicationScheduleSql.status("announcement", ScheduleScope.wholeAnnouncement()),
                        ApplicationScheduleSql.phase("announcement"),
                        LINKS, UnlinkedComplexRegions.ADDRESSES, LINKS, LINKS))
                .append(LATEST_LEAF);
        addAnnouncementFilters(sql, parameters, condition);
        addAnnouncementOrder(sql);
        sql.append(", announcement.posted_date DESC, announcement.id DESC LIMIT :limit");
        return jdbcClient.sql(sql.toString()).params(parameters).query(this::mapAnnouncement).list();
    }

    public List<SearchSourceItem> findComplexes(IntegratedSearchCondition condition, int limit) {
        Map<String, Object> parameters = baseParameters(condition);
        parameters.put("limit", limit);
        StringBuilder sql = new StringBuilder("""
                SELECT complex.id,
                       complex.name,
                       complex.road_address,
                       complex.latitude,
                       complex.longitude,
                       complex.city_county_district_code,
                       complex.supply_type
                FROM housing_complexes complex
                WHERE 1 = 1
                """);
        addComplexFilters(sql, parameters, condition);
        sql.append("""
                 ORDER BY CASE
                     WHEN LOWER(complex.name) = :exactQuery
                       OR LOWER(complex.road_address) = :exactQuery THEN 0
                     WHEN LOWER(complex.name) LIKE :prefixQuery ESCAPE '\\'
                       OR LOWER(complex.road_address) LIKE :prefixQuery ESCAPE '\\' THEN 1
                     ELSE 2
                 END, complex.name ASC, complex.id ASC LIMIT :limit
                """);
        return jdbcClient.sql(sql.toString()).params(parameters).query(this::mapComplex).list();
    }

    public long countAnnouncements(IntegratedSearchCondition condition) {
        Map<String, Object> parameters = baseParameters(condition);
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM announcements announcement WHERE ")
                .append(LATEST_LEAF);
        addAnnouncementFilters(sql, parameters, condition);
        return jdbcClient.sql(sql.toString()).params(parameters).query(Long.class).single();
    }

    public long countComplexes(IntegratedSearchCondition condition) {
        Map<String, Object> parameters = baseParameters(condition);
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM housing_complexes complex WHERE 1 = 1");
        addComplexFilters(sql, parameters, condition);
        return jdbcClient.sql(sql.toString()).params(parameters).query(Long.class).single();
    }

    private void addAnnouncementFilters(
            StringBuilder sql,
            Map<String, Object> parameters,
            IntegratedSearchCondition condition
    ) {
        addAnnouncementTokens(sql, parameters, condition);
        addRentalTypes(sql, parameters, "announcement.supply_type", condition);
        addAnnouncementStatuses(sql, parameters, condition);
    }

    private void addComplexFilters(
            StringBuilder sql,
            Map<String, Object> parameters,
            IntegratedSearchCondition condition
    ) {
        sql.append(" AND complex.admin_deleted = false");
        addComplexTokens(sql, parameters, condition);
        addRentalTypes(sql, parameters, "complex.supply_type", condition);
        addComplexAnnouncementFilter(sql, parameters, condition);
    }

    private Map<String, Object> baseParameters(IntegratedSearchCondition condition) {
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("today", condition.today());
        parameters.put("exactQuery", condition.match().normalizedQuery().toLowerCase(Locale.ROOT));
        parameters.put("prefixQuery", prefixLike(condition.match().normalizedQuery()));
        return parameters;
    }

    private void addAnnouncementTokens(
            StringBuilder sql,
            Map<String, Object> parameters,
            IntegratedSearchCondition condition
    ) {
        for (int index = 0; index < condition.match().tokens().size(); index++) {
            String parameter = "token" + index;
            sql.append("""
                     AND (
                         LOWER(announcement.name) LIKE :%s ESCAPE '\\'
                         OR LOWER(%s) LIKE :%s ESCAPE '\\'
                         OR EXISTS (
                             SELECT 1 FROM %s matched_link
                             JOIN housing_complexes matched_complex
                               ON matched_complex.id = matched_link.housing_complex_id
                             WHERE matched_link.announcement_id = announcement.id
                               AND LOWER(matched_complex.road_address) LIKE :%s ESCAPE '\\'
                         )
                         OR announcement.id IN (
                             SELECT unlinked_address.announcement_id FROM (%s) unlinked_address
                             WHERE LOWER(unlinked_address.road_address) LIKE :%s ESCAPE '\\'
                         )
                     )
                    """.formatted(parameter, PROVIDER_NAME, parameter, LINKS, parameter,
                            UnlinkedComplexRegions.ADDRESSES, parameter));
            parameters.put(parameter, like(condition.match().tokens().get(index)));
        }
    }

    private void addComplexTokens(
            StringBuilder sql,
            Map<String, Object> parameters,
            IntegratedSearchCondition condition
    ) {
        for (int index = 0; index < condition.match().tokens().size(); index++) {
            String parameter = "token" + index;
            sql.append(" AND (LOWER(complex.name) LIKE :")
                    .append(parameter)
                    .append(" ESCAPE '\\' OR LOWER(complex.road_address) LIKE :")
                    .append(parameter)
                    .append(" ESCAPE '\\')");
            parameters.put(parameter, like(condition.match().tokens().get(index)));
        }
    }

    private void addRentalTypes(
            StringBuilder sql,
            Map<String, Object> parameters,
            String column,
            IntegratedSearchCondition condition
    ) {
        if (condition.rentalTypes().isEmpty()) {
            return;
        }
        sql.append(" AND ").append(column).append(" IN (:rentalTypes)");
        parameters.put("rentalTypes", storedValues(condition.rentalTypes()));
    }

    private void addAnnouncementStatuses(
            StringBuilder sql,
            Map<String, Object> parameters,
            IntegratedSearchCondition condition
    ) {
        if (condition.applicationStatuses().isEmpty()) {
            return;
        }
        StringJoiner filters = new StringJoiner(" OR ", " AND (", ")");
        condition.applicationStatuses().forEach(status -> filters.add(announcementStatus(status)));
        sql.append(filters);
    }

    private String announcementStatus(ApplicationStatus status) {
        return ApplicationScheduleSql.status("announcement", ScheduleScope.wholeAnnouncement())
                + " = " + ApplicationScheduleSql.literal(status);
    }

    private void addComplexAnnouncementFilter(
            StringBuilder sql,
            Map<String, Object> parameters,
            IntegratedSearchCondition condition
    ) {
        if (condition.hasActiveAnnouncement() == null && condition.applicationStatuses().isEmpty()) {
            return;
        }
        String active = activeAnnouncementExists();
        if (Boolean.TRUE.equals(condition.hasActiveAnnouncement())) {
            sql.append(" AND EXISTS (").append(active).append(")");
        }
        if (Boolean.FALSE.equals(condition.hasActiveAnnouncement())) {
            sql.append(" AND NOT EXISTS (").append(active).append(")");
        }
        if (!condition.applicationStatuses().isEmpty()) {
            StringJoiner filters = new StringJoiner(" OR ", " AND (", ")");
            condition.applicationStatuses().stream()
                    .filter(status -> status != ApplicationStatus.CANCELLED)
                    .map(status -> "EXISTS (" + statusAnnouncementStart()
                            + " AND announcement.status NOT IN ('CANCELLATION', '취소공고')"
                            + " AND " + complexStatus(status) + ")")
                    .forEach(filters::add);
            if (condition.applicationStatuses().contains(ApplicationStatus.CANCELLED)) {
                filters.add("EXISTS (" + statusAnnouncementStart()
                        + " AND announcement.status IN ('CANCELLATION', '취소공고'))");
            }
            sql.append(filters);
        }
    }

    private String activeAnnouncementExists() {
        return statusAnnouncementStart() + " AND " + complexStatus(ApplicationStatus.APPLYING);
    }

    private String statusAnnouncementStart() {
        return "SELECT 1 FROM " + LINKS + " link JOIN announcements announcement"
                + " ON announcement.id = link.announcement_id"
                + " WHERE link.housing_complex_id = complex.id AND " + LATEST_LEAF;
    }

    private String complexStatus(ApplicationStatus status) {
        return ApplicationScheduleSql.status("announcement", ScheduleScope.complex("complex.id"))
                + " = " + ApplicationScheduleSql.literal(status);
    }

    private SearchSourceItem mapAnnouncement(ResultSet resultSet, int rowNumber) throws SQLException {
        return new SearchSourceItem(
                SearchType.ANNOUNCEMENT,
                resultSet.getString("id"),
                resultSet.getString("name"),
                providerName(resultSet.getString("provider")),
                resultSet.getString("region_names"),
                resultSet.getBigDecimal("latitude"),
                resultSet.getBigDecimal("longitude"),
                resultSet.getObject("posted_date", LocalDate.class),
                ApplicationStatus.find(resultSet.getString("application_status")).orElse(null),
                null,
                resultSet.getInt("announcement_phase") == PAST_ANNOUNCEMENT_PHASE
        );
    }

    private SearchSourceItem mapComplex(ResultSet resultSet, int rowNumber) throws SQLException {
        return new SearchSourceItem(
                SearchType.COMPLEX,
                resultSet.getString("id"),
                resultSet.getString("name"),
                resultSet.getString("road_address"),
                resultSet.getString("road_address"),
                resultSet.getBigDecimal("latitude"),
                resultSet.getBigDecimal("longitude"),
                null,
                null,
                resultSet.getString("city_county_district_code"),
                false
        );
    }

    private String providerName(String provider) {
        try {
            return AgencyCode.fromStoredValue(provider).displayName();
        } catch (IllegalArgumentException exception) {
            return provider;
        }
    }

    private Set<String> storedValues(Set<? extends LegacyStoredValue> values) {
        return values.stream()
                .flatMap(value -> value.storedValues().stream())
                .collect(Collectors.toUnmodifiableSet());
    }

    private String like(String token) {
        return "%" + token.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }

    private String prefixLike(String query) {
        return query.toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_") + "%";
    }

    private void addAnnouncementOrder(StringBuilder sql) {
        sql.append(" ORDER BY CASE WHEN LOWER(announcement.name) = :exactQuery")
                .append(" OR LOWER(").append(PROVIDER_NAME).append(") = :exactQuery")
                .append(" OR EXISTS (SELECT 1 FROM ").append(LINKS).append(" exact_link")
                .append(" JOIN housing_complexes exact_complex ON exact_complex.id = exact_link.housing_complex_id")
                .append(" WHERE exact_link.announcement_id = announcement.id")
                .append(" AND LOWER(exact_complex.road_address) = :exactQuery) THEN 0")
                .append(" WHEN LOWER(announcement.name) LIKE :prefixQuery ESCAPE '\\'")
                .append(" OR LOWER(").append(PROVIDER_NAME).append(") LIKE :prefixQuery ESCAPE '\\'")
                .append(" OR EXISTS (SELECT 1 FROM ").append(LINKS).append(" prefix_link")
                .append(" JOIN housing_complexes prefix_complex ON prefix_complex.id = prefix_link.housing_complex_id")
                .append(" WHERE prefix_link.announcement_id = announcement.id")
                .append(" AND LOWER(prefix_complex.road_address) LIKE :prefixQuery ESCAPE '\\') THEN 1")
                .append(" ELSE 2 END, announcement_phase");
    }
}
