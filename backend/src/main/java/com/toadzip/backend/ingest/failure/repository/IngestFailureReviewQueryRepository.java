package com.toadzip.backend.ingest.failure.repository;

import com.toadzip.backend.announcement.complex.repository.AnnouncementComplexLinkSql;
import com.toadzip.backend.ingest.failure.dto.IngestFailureReviewPageResponse;
import com.toadzip.backend.ingest.failure.dto.IngestFailureReviewPageResponse.Item;
import com.toadzip.backend.ingest.failure.dto.IngestFailureReviewPageResponse.Product;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Repository
public class IngestFailureReviewQueryRepository {

    private static final TypeReference<Map<String, Object>> METADATA_TYPE = new TypeReference<>() {};
    // 실패가 가리키는 제품은 기관 공고 정제 실패의 공고뿐이다.
    private static final String ANNOUNCEMENT_RESOURCE = "announcements";
    private static final String PAGE_SQL = """
            WITH latest_collection_failures AS (
                SELECT DISTINCT ON (source, request_description) *
                FROM external_data_collection_failures
                WHERE CAST(:failureId AS bigint) IS NULL OR id = :failureId
                ORDER BY source, request_description, id DESC
            ), failures AS (%s), filtered AS (
                SELECT failure.*, catalog.announcement_name AS catalog_name
                FROM failures failure
                LEFT JOIN lh_announcement_catalog_entries catalog
                    ON failure.category = 'refinement' AND failure.source = 'LH_ANNOUNCEMENT'
                    AND catalog.source_key = failure.source_key
                WHERE (:domain = 'all' OR domain_value = :domain)
                    AND (:category = 'all' OR category = :category)
                    AND (:status = 'ALL' OR failure.status = :status)
                    AND (CAST(:executionId AS uuid) IS NULL OR last_execution_id = :executionId)
                    AND (CAST(:failureId AS bigint) IS NULL OR failure.id = :failureId)
                    AND (:keyword = '' OR failure.source_key ILIKE :pattern ESCAPE '!'
                        OR catalog.announcement_name ILIKE :pattern ESCAPE '!'
                        OR source_announcement_identifier ILIKE :pattern ESCAPE '!'
                        OR metadata::jsonb ->> 'panId' ILIKE :pattern ESCAPE '!'
                        OR EXISTS (
                            SELECT 1 FROM announcements announcement
                            WHERE failure.category = 'refinement'
                                AND announcement.source_announcement_identifier = failure.source_announcement_identifier
                                AND announcement.name ILIKE :pattern ESCAPE '!'
                        ))
            ), page_failures AS (
                SELECT * FROM filtered
                ORDER BY last_occurred_at DESC, id DESC, category ASC
                LIMIT :size OFFSET :offset
            )
            SELECT totals.total_elements, failure.*,
                COALESCE(announcement.name, NULLIF(BTRIM(failure.catalog_name), '')) AS target_name_value,
                announcement.id AS product_id,
                announcement.name AS product_name,
                announcement.admin_deleted AS product_deleted,
                CASE WHEN announcement.id IS NOT NULL THEN
                    (SELECT COUNT(*) FROM """ + AnnouncementComplexLinkSql.LINKS + """
                     link WHERE link.announcement_id = announcement.id) END AS linked_complex_count,
                CASE WHEN announcement.id IS NOT NULL THEN
                    (SELECT COUNT(*) FROM supply_rows WHERE admin_excluded = false AND announcement_id = announcement.id) END AS supply_row_count,
                CASE WHEN announcement.id IS NOT NULL THEN
                    (SELECT COUNT(*) FROM announcement_application_schedules WHERE announcement_id = announcement.id)
                END AS application_schedule_count,
                CASE WHEN announcement.id IS NOT NULL THEN
                    (SELECT COUNT(*) FROM announcement_attachments WHERE announcement_id = announcement.id)
                END AS attachment_count,
                announcement.application_start_date, announcement.application_end_date,
                announcement.application_schedule_reviewed,
                NOT announcement.admin_deleted AND announcement.release_status = 'PUBLISHED' AS public_detail_available,
                NOT announcement.admin_deleted
                    AND announcement.release_status = 'PUBLISHED'
                    AND (announcement.status IN ('ORIGINAL', '원공고')
                         OR (announcement.status IN ('CORRECTION', '정정공고')
                             AND announcement.previous_announcement_id IS NOT NULL))
                    AND NOT successor.exists_value AS public_list_eligible,
                ARRAY_REMOVE(ARRAY[
                    CASE WHEN announcement.admin_deleted THEN 'ADMIN_DELETED' END,
                    CASE WHEN announcement.id IS NOT NULL
                            AND announcement.status NOT IN ('ORIGINAL', '원공고', 'CORRECTION', '정정공고')
                         THEN 'NOT_LISTABLE_PUBLICATION_TYPE' END,
                    CASE WHEN announcement.status IN ('CORRECTION', '정정공고')
                            AND announcement.previous_announcement_id IS NULL
                         THEN 'MISSING_PREVIOUS_ANNOUNCEMENT' END,
                    CASE WHEN successor.exists_value THEN 'HAS_SUCCESSOR' END,
                    CASE WHEN announcement.release_status = 'UNCONFIRMED' THEN 'UNCONFIRMED' END
                ], NULL) AS list_exclusion_reasons
            FROM (SELECT COUNT(*) AS total_elements FROM filtered) totals
            LEFT JOIN page_failures failure ON TRUE
            LEFT JOIN announcements announcement ON failure.category = 'refinement'
                AND NULLIF(BTRIM(failure.source_announcement_identifier), '') IS NOT NULL
                AND announcement.source_announcement_identifier = failure.source_announcement_identifier
            LEFT JOIN LATERAL (
                SELECT EXISTS(SELECT 1 FROM announcements next_announcement
                    WHERE next_announcement.previous_announcement_id = announcement.id
                        AND next_announcement.admin_deleted = FALSE
                        AND next_announcement.release_status = 'PUBLISHED') AS exists_value
            ) successor ON TRUE
            ORDER BY failure.last_occurred_at DESC, failure.id DESC, failure.category ASC
            """;

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public IngestFailureReviewQueryRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public IngestFailureReviewPageResponse findReviews(
            String domain, String category, String status, int page, int size, String keyword, UUID executionId
    ) {
        return query(domain, category, status, page, size, keyword.strip(), executionId, null);
    }

    public Optional<Item> findReview(String category, long id) {
        return query("all", category, "ALL", 0, 1, "", null, id).items().stream().findFirst();
    }

    private IngestFailureReviewPageResponse query(
            String domain, String category, String status, int page, int size,
            String keyword, UUID executionId, Long failureId
    ) {
        List<ReviewRow> rows = jdbc.sql(PAGE_SQL.formatted(failureUnion()))
                .param("domain", domain).param("category", category).param("status", status)
                .param("keyword", keyword).param("pattern", searchPattern(keyword))
                .param("executionId", executionId).param("failureId", failureId)
                .param("size", size).param("offset", (long) page * size)
                .query((row, index) -> reviewRow(row)).list();
        long total = rows.getFirst().total();
        List<Item> items = rows.stream().map(ReviewRow::item).filter(item -> item != null).toList();
        long totalPages = (total + size - 1) / size;
        return new IngestFailureReviewPageResponse(items, page, total, totalPages, (long) page + 1 < totalPages);
    }

    private String searchPattern(String keyword) {
        return "%" + keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    private String failureUnion() {
        return failureQueries().stream().map(this::failureSelect).collect(Collectors.joining(" UNION ALL "));
    }

    private List<FailureQuery> failureQueries() {
        return List.of(
                new FailureQuery("latest_collection_failures", "collection", """
                        CASE WHEN source IN ('MYHOME_COMPLEX', 'LH_LEASE_CATALOG')
                            THEN 'complex' ELSE 'announcement' END
                        """, "source", "request_description", "NULL::text", "error_type", "reason", "resolved_at",
                        "resolved_execution_id",
                        "jsonb_build_object('attemptCount', attempt_count, 'errorType', error_type)"),
                // LH 세대수 보강은 되면 쓰고 안 되면 마이홈 세대수를 쓰는 선택 보강이라 관리자가 처리할 실패로 보이지 않는다.
                // LH 공고 ID 하나에 정정공고까지 공고가 여럿일 수 있어 그 원천을 따르는 가장 최근 공고로 잇는다. SH·GH 원천 키는 그 원천이
                // 만든 공고의 원천 식별자와 같다.
                new FailureQuery("announcement_refinement_failures", "refinement", "'announcement'",
                        "provider || '_ANNOUNCEMENT'", "source_key", """
                        CASE WHEN provider = 'LH' THEN (
                            SELECT latest.source_announcement_identifier FROM announcements latest
                            WHERE latest.followed_source_key = announcement_refinement_failures.source_announcement_key
                            ORDER BY latest.id DESC LIMIT 1)
                        ELSE source_announcement_key END
                        """, "reason", "detail", "last_resolved_at", "last_resolved_execution_id", """
                        jsonb_build_object('panId', CASE WHEN provider = 'LH'
                            THEN substring(source_announcement_key FROM 4) END)
                        """)
        );
    }

    private String failureSelect(FailureQuery query) {
        return """
                SELECT id, '%s'::text AS category, %s AS domain_value, %s AS source, %s AS source_key,
                    %s AS source_announcement_identifier, %s AS reason, %s AS detail, status, occurred_at,
                    last_occurred_at, occurrence_count, recurrence_count, %s AS last_resolved_at, first_execution_id,
                    last_execution_id, %s AS last_resolved_execution_id,
                    jsonb_strip_nulls(%s)::text AS metadata
                FROM %s
                """.formatted(query.category(), query.domain(), query.source(), query.sourceKey(),
                        query.announcementIdentifier(), query.reason(), query.detail(), query.resolvedAt(),
                        query.resolvedExecutionId(), query.metadata(), query.table());
    }

    private ReviewRow reviewRow(ResultSet row) throws SQLException {
        if (row.getObject("id") == null) {
            return new ReviewRow(row.getLong("total_elements"), null);
        }
        Product product = product(row);
        Item item = new Item(row.getLong("id"), row.getString("category"), row.getString("source_key"),
                row.getString("source"), row.getString("reason"), row.getString("detail"), row.getString("status"),
                instant(row, "occurred_at"), instant(row, "last_occurred_at"), row.getInt("occurrence_count"),
                row.getInt("recurrence_count"), instant(row, "last_resolved_at"), uuid(row, "first_execution_id"),
                uuid(row, "last_execution_id"), uuid(row, "last_resolved_execution_id"),
                row.getString("source_announcement_identifier"),
                row.getString("target_name_value"), json.readValue(row.getString("metadata"), METADATA_TYPE),
                productLinkStatus(row, product), product);
        return new ReviewRow(row.getLong("total_elements"), item);
    }

    private Product product(ResultSet row) throws SQLException {
        if (row.getObject("product_id") == null) {
            return null;
        }
        return new Product(row.getLong("product_id"), row.getString("product_name"), ANNOUNCEMENT_RESOURCE,
                row.getBoolean("product_deleted"), row.getObject("linked_complex_count", Long.class),
                row.getObject("supply_row_count", Long.class), row.getObject("application_schedule_count", Long.class),
                row.getObject("attachment_count", Long.class), row.getObject("application_start_date", LocalDate.class),
                row.getObject("application_end_date", LocalDate.class),
                row.getObject("application_schedule_reviewed", Boolean.class),
                row.getBoolean("public_detail_available"),
                row.getBoolean("public_list_eligible"),
                List.copyOf(Arrays.asList((String[]) row.getArray("list_exclusion_reasons").getArray())));
    }

    private String productLinkStatus(ResultSet row, Product product) throws SQLException {
        if (product != null) {
            return "EXISTS";
        }
        String identifier = row.getString("source_announcement_identifier");
        if (identifier == null || identifier.isBlank()) {
            return "UNKNOWN";
        }
        return "NOT_FOUND";
    }

    private Instant instant(ResultSet row, String column) throws SQLException {
        Timestamp timestamp = row.getTimestamp(column);
        if (timestamp == null) {
            return null;
        }
        return timestamp.toInstant();
    }

    private UUID uuid(ResultSet row, String column) throws SQLException {
        return row.getObject(column, UUID.class);
    }

    private record ReviewRow(long total, Item item) {
    }

    private record FailureQuery(
            String table, String category, String domain, String source, String sourceKey,
            String announcementIdentifier, String reason, String detail, String resolvedAt,
            String resolvedExecutionId, String metadata
    ) {
    }
}
