package com.toadzip.backend;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.toadzip.backend.global.config.PostgresTestDatabases;
import com.toadzip.backend.ingest.collection.fixture.repository.LhStorageFixtures;
import com.toadzip.backend.ingest.collection.history.domain.CollectionSource;
import com.toadzip.backend.ingest.collection.history.service.SourceCollectionRecordService;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogSourceView;
import com.toadzip.backend.ingest.lh.collection.detail.domain.LhAnnouncementDetailSourceView;
import com.toadzip.backend.ingest.lh.collection.detail.repository.LhDetailResponseParser;
import com.toadzip.backend.ingest.lh.collection.domain.LhAnnouncementQuery;
import com.toadzip.backend.ingest.lh.collection.dto.LhAnnouncementCollectionRequest;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.domain.LhLeaseCatalogSourceView;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementStorageService;
import com.toadzip.backend.ingest.lh.collection.supply.domain.LhAnnouncementSupplySourceSnapshot;
import com.toadzip.backend.ingest.lh.collection.supply.domain.LhAnnouncementSupplySourceView;
import com.toadzip.backend.ingest.myhome.collection.announcement.domain.projection.MyHomeAnnouncementSourceView;
import com.toadzip.backend.ingest.myhome.collection.complex.domain.projection.MyHomeComplexSourceView;
import com.toadzip.backend.ingest.lh.enrichment.domain.LhAnnouncementEnrichmentFailure;
import com.toadzip.backend.ingest.lh.enrichment.domain.LhAnnouncementEnrichmentFailureReason;
import com.toadzip.backend.ingest.lh.enrichment.domain.LhHouseholdEnrichmentFailure;
import com.toadzip.backend.ingest.lh.enrichment.domain.LhHouseholdEnrichmentFailureReason;
import com.toadzip.backend.ingest.lh.enrichment.repository.LhAnnouncementEnrichmentFailureRepository;
import com.toadzip.backend.ingest.lh.enrichment.repository.LhHouseholdEnrichmentFailureRepository;
import com.toadzip.backend.ingest.failure.domain.IngestFailure;
import com.toadzip.backend.ingest.failure.domain.IngestFailureStatus;
import com.toadzip.backend.ingest.myhome.mapping.domain.MyHomeAnnouncementMappingFailure;
import com.toadzip.backend.ingest.myhome.mapping.domain.MyHomeAnnouncementMappingFailureReason;
import com.toadzip.backend.ingest.myhome.mapping.domain.MyHomeComplexMappingFailure;
import com.toadzip.backend.ingest.myhome.mapping.domain.MyHomeComplexMappingFailureReason;
import com.toadzip.backend.ingest.myhome.mapping.repository.MyHomeAnnouncementMappingFailureRepository;
import com.toadzip.backend.ingest.myhome.mapping.repository.MyHomeComplexMappingFailureRepository;
import jakarta.persistence.EntityManagerFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class LocalProfileSchemaPersistenceTest {

    @Test
    void local_프로필은_Flyway로_스키마를_생성하고_종료_후에도_유지한다() throws Exception {
        String databaseName = "toadzip_local_profile_" + UUID.randomUUID().toString().replace("-", "");
        String jdbcUrl = primaryTestDatabaseUrl(databaseName);
        createDatabase(databaseName);

        try {
            try (ConfigurableApplicationContext applicationContext =
                    new SpringApplicationBuilder(BackendApplication.class)
                    .environment(createIsolatedEnvironment(jdbcUrl))
                    .run()) {
                String ddlAuto = applicationContext.getEnvironment().getProperty("spring.jpa.hibernate.ddl-auto");
                assertEquals("validate", ddlAuto);
                verifyFailurePersistence(applicationContext);
            }

            try (Connection connection = DriverManager.getConnection(jdbcUrl, "toadzip_test", "toadzip_test");
                    ResultSet tables = connection.getMetaData()
                            .getTables(null, null, "announcements", new String[] {"TABLE"});
                    Statement statement = connection.createStatement();
                    ResultSet history = statement.executeQuery(
                            "SELECT COUNT(*) FROM flyway_schema_history WHERE success"
                    )) {
                assertAll(
                        () -> assertEquals("PostgreSQL", connection.getMetaData().getDatabaseProductName()),
                        () -> assertTrue(tables.next()),
                        () -> assertEquals(1, countColumn(connection, "sh_announcement_source", "body_text")),
                        () -> assertEquals(1, countColumn(connection, "announcement_supply_targets", "admin_modified")),
                        () -> assertTrue(history.next()),
                        () -> assertEquals(migrationCount(), history.getInt(1)),
                        () -> assertEquals(1, countColumn(connection,
                                "notification_interest_events", "event_id")),
                        () -> assertEquals(0, countColumn(connection,
                                "notification_interest_events", "email")),
                        () -> assertEquals(1, countColumn(connection,
                                "notification_subscriptions", "expires_at")),
                        () -> assertEquals(0, countColumn(connection,
                                "notification_guest_subscriptions", "expires_at")),
                        () -> assertEquals(1, countColumn(connection,
                                "notification_subscriptions", "active")),
                        () -> assertEquals(1, countColumn(connection,
                                "notification_email_preferences", "email")),
                        () -> assertEquals(0, countColumn(connection,
                                "notification_guest_email_preferences", "email")),
                        () -> assertEquals(0, countColumn(connection,
                                "notification_guest_subscriptions", "active")),
                        () -> assertEquals(0, countColumn(connection,
                                "notification_guest_cancellation_requests", "code_hash")),
                        () -> assertEquals(0, countColumn(connection,
                                "notification_guest_cancellation_requests", "code_sent_at")),
                        () -> assertEquals(0, countColumn(connection,
                                "notification_guest_cancellation_requests", "code_sent_by")),
                        () -> assertTrue(constraintDefinition(connection,
                                "notification_interest_events_event_type_check").contains("CANCELLED")),
                        () -> assertEquals(1, countColumn(connection, "users", "email")),
                        () -> assertEquals(1, countColumn(connection, "announcement_schedules", "complex_name")),
                        () -> assertEquals(1, countColumn(connection, "housing_complexes", "deposit_min")),
                        () -> assertEquals(1, countColumn(connection, "housing_complexes", "monthly_rent_min")),
                        () -> assertEquals(1, countColumn(connection,
                                "announcement_views", "viewed_on")),
                        () -> assertEquals(1, countColumn(connection,
                                "admin_announcement_imports", "original_json")),
                        () -> assertEquals(1, countColumn(connection,
                                "lh_announcement_detail_source", "request_hash")),
                        () -> assertEquals(1, countColumn(connection,
                                "lh_announcement_supply_source", "request_hash")),
                        () -> assertEquals(1, countColumn(connection,
                                "lh_announcement_catalog_source", "present_in_latest_catalog"))
                );
            }
        }
        finally {
            dropDatabase(databaseName);
        }
    }

    private void verifyFailurePersistence(ConfigurableApplicationContext context) {
        Instant occurredAt = Instant.parse("2026-09-29T00:00:00Z");
        var complexRepository = context.getBean(MyHomeComplexMappingFailureRepository.class);
        verifyFailurePersistence(complexRepository, MyHomeComplexMappingFailure.create(
                "complex", "complex-id", MyHomeComplexMappingFailureReason.INVALID_VALUE, "실패", occurredAt
        ), () -> complexRepository.findAllByStatusOrderBySourceKeyAscIdAsc(
                IngestFailureStatus.PENDING, PageRequest.of(0, 10)));
        var announcementRepository = context.getBean(MyHomeAnnouncementMappingFailureRepository.class);
        verifyFailurePersistence(announcementRepository, MyHomeAnnouncementMappingFailure.create(
                "announcement", "announcement-id", 1, MyHomeAnnouncementMappingFailureReason.INVALID_VALUE,
                "실패", occurredAt
        ), () -> announcementRepository.findAllByStatusOrderBySourceKeyAscIdAsc(
                IngestFailureStatus.PENDING, PageRequest.of(0, 10)));
        var enrichmentRepository = context.getBean(LhAnnouncementEnrichmentFailureRepository.class);
        verifyFailurePersistence(enrichmentRepository, LhAnnouncementEnrichmentFailure.create(
                "enrichment", "announcement-id", "pan-id", LhAnnouncementEnrichmentFailureReason.INVALID_VALUE,
                "실패", occurredAt
        ), () -> enrichmentRepository.findAllByStatusOrderBySourceKeyAscIdAsc(
                IngestFailureStatus.PENDING, PageRequest.of(0, 10)));
        var householdRepository = context.getBean(LhHouseholdEnrichmentFailureRepository.class);
        verifyFailurePersistence(householdRepository, LhHouseholdEnrichmentFailure.create(
                "household", "서울", "국민임대", "단지", LhHouseholdEnrichmentFailureReason.INVALID_SOURCE,
                "실패", occurredAt
        ), () -> householdRepository.findAllByStatusOrderBySourceKeyAscIdAsc(
                IngestFailureStatus.PENDING, PageRequest.of(0, 10)));
    }

    private <T extends IngestFailure<T>> void verifyFailurePersistence(
            JpaRepository<T, Long> repository, T observed, Supplier<List<T>> pendingQuery
    ) {
        UUID firstExecution = UUID.randomUUID();
        UUID resolvedExecution = UUID.randomUUID();
        observed.attachFirstExecution(firstExecution);
        T stored = repository.saveAndFlush(observed);
        Long id = stored.getId();
        T reloaded = repository.findById(id).orElseThrow();
        assertEquals(observed.getSourceKey(), reloaded.getSourceKey());
        assertEquals(observed.getReason(), reloaded.getReason());
        assertEquals(firstExecution, reloaded.getFirstExecutionId());
        Instant resolvedAt = observed.getOccurredAt().plusSeconds(60);
        reloaded.resolve(resolvedAt, resolvedExecution);
        repository.saveAndFlush(reloaded);
        assertTrue(pendingQuery.get().isEmpty());

        T resolved = repository.findById(id).orElseThrow();
        resolved.observe(observed, null);
        repository.saveAndFlush(resolved);
        List<T> pending = pendingQuery.get();
        assertEquals(1, pending.size());
        T recurred = pending.getFirst();
        assertEquals(id, recurred.getId());
        assertEquals(2, recurred.getOccurrenceCount());
        assertEquals(1, recurred.getRecurrenceCount());
        assertEquals(observed.getOccurredAt(), recurred.getOccurredAt());
        assertEquals(resolvedAt, recurred.getLastResolvedAt());
        assertEquals(resolvedExecution, recurred.getLastResolvedExecutionId());
    }

    @Test
    void 기존_스키마는_별도_Flyway_도입_후_개인정보_앱을_기동한다() throws Exception {
        String databaseName = "toadzip_reconciliation_" + UUID.randomUUID().toString().replace("-", "");
        String jdbcUrl = primaryTestDatabaseUrl(databaseName);
        createDatabase(databaseName);

        try {
            try (Connection connection = DriverManager.getConnection(jdbcUrl, "toadzip_test", "toadzip_test");
                    Statement statement = connection.createStatement()) {
                ScriptUtils.executeSqlScript(connection, MigrationSqlSection.productionSchemaSnapshot());
                statement.executeUpdate("""
                        INSERT INTO lh_announcement_detail_source (pan_id, source_order, dataset_type)
                        VALUES ('legacy-pan', 0, 'ETC_INFO')
                        """);
                statement.executeUpdate("""
                        INSERT INTO lh_announcement_supply_source (pan_id, source_order)
                        VALUES ('legacy-pan', 0)
                        """);
            }

            RuntimeException rejected = assertThrows(RuntimeException.class,
                    () -> new SpringApplicationBuilder(BackendApplication.class)
                            .environment(createIsolatedEnvironment(jdbcUrl)).run());
            Throwable cause = NestedExceptionUtils.getMostSpecificCause(rejected);
            assertTrue(cause instanceof SQLException);
            assertEquals("P0001", ((SQLException) cause).getSQLState());
            assertTrue(cause.getMessage().contains("Application Flyway history is missing"));
            try (Connection connection = DriverManager.getConnection(jdbcUrl, "toadzip_test", "toadzip_test");
                    Statement statement = connection.createStatement();
                    ResultSet history = statement.executeQuery("""
                            SELECT to_regclass('public.flyway_schema_history') IS NULL,
                                   to_regclass('public.privacy_flyway_schema_history') IS NULL
                            """)) {
                assertTrue(history.next());
                assertTrue(history.getBoolean(1));
                assertTrue(history.getBoolean(2));
                assertEquals(1, countAllRows(connection, "lh_announcement_detail_source"));
                assertEquals(1, countAllRows(connection, "lh_announcement_supply_source"));
            }

            // Existing-schema adoption is an explicit, separately reviewed operation, not privacy startup.
            Flyway.configure().dataSource(jdbcUrl, "toadzip_test", "toadzip_test")
                    .locations("classpath:db/migration")
                    .baselineOnMigrate(true).baselineVersion("20260922.00").load().migrate();

            try (Connection connection = DriverManager.getConnection(jdbcUrl, "toadzip_test", "toadzip_test");
                    Statement statement = connection.createStatement()) {
                statement.executeUpdate("""
                        INSERT INTO data_pipeline_executions
                            (execution_id, type, status, started_at, heartbeat_at)
                        VALUES ('00000000-0000-0000-0000-000000000001',
                                'ANNOUNCEMENT_REFINEMENT', 'COMPLETED_WARNINGS', now(), now())
                        """);
            }

            try (ConfigurableApplicationContext applicationContext =
                    new SpringApplicationBuilder(BackendApplication.class)
                    .environment(createIsolatedEnvironment(jdbcUrl))
                    .run();
                    Connection connection = DriverManager.getConnection(jdbcUrl, "toadzip_test", "toadzip_test");
                    Statement statement = connection.createStatement();
                    ResultSet history = statement.executeQuery("""
                            SELECT string_agg(type || ':' || version, ',' ORDER BY installed_rank)
                            FROM flyway_schema_history
                            """)) {
                assertEquals(0, applicationContext.getBeanNamesForType(LhStorageFixtures.class).length);
                var managedTypes = applicationContext.getBean(EntityManagerFactory.class).getMetamodel().getEntities()
                        .stream().map(entity -> entity.getJavaType()).toList();
                assertFalse(managedTypes.contains(LhAnnouncementDetailSourceView.class));
                assertFalse(managedTypes.contains(LhAnnouncementSupplySourceView.class));
                assertFalse(managedTypes.contains(LhLeaseCatalogSourceView.class));
                assertFalse(managedTypes.contains(LhAnnouncementCatalogSourceView.class));
                assertFalse(managedTypes.contains(MyHomeComplexSourceView.class));
                assertFalse(managedTypes.contains(MyHomeAnnouncementSourceView.class));
                var query = new LhAnnouncementQuery("legacy-pan", "03", "06", "07", "062");
                var detailRequest = new LhAnnouncementCollectionRequest(null, CollectionSource.LH_ANNOUNCEMENT_DETAIL,
                        query, 6, Instant.now().minusSeconds(1));
                var supplyRequest = new LhAnnouncementCollectionRequest(null, CollectionSource.LH_ANNOUNCEMENT_SUPPLY,
                        query, 6, Instant.now().minusSeconds(1));
                var records = applicationContext.getBean(SourceCollectionRecordService.class);
                var storage = applicationContext.getBean(LhAnnouncementStorageService.class);
                JsonNode detailResponse = JsonMapper.builder().build().readTree(
                        "[{\"dsEtcInfo\":[{\"CRC_RSN\":\"재수집\"}]}]");
                storage.completeDetail(records.start(detailRequest), detailRequest, Instant.now(),
                        new LhDetailResponseParser().parse(detailResponse));
                storage.completeSupply(records.start(supplyRequest), supplyRequest, Instant.now(), List.of(
                        new LhAnnouncementSupplySourceSnapshot(
                                "재수집 단지", "46A", "46.8", "67.0", "100", "20", null, null)));
                assertEquals(1,
                        countRequestRows(connection, "lh_announcement_detail_rows", detailRequest.requestHash()));
                assertEquals(1,
                        countRequestRows(connection, "lh_announcement_supply_rows", supplyRequest.requestHash()));
                assertTrue(history.next());
                assertEquals("BASELINE:20260922.00," + versionedMigrationHistory(), history.getString(1));
                assertEquals(1, countColumn(connection, "verified_lh_supply_replacements", "evidence_url"));
                assertEquals(0, countColumn(connection, "supply_rows", "total_supply_household_count"));
                assertEquals(1, countColumn(connection, "admin_announcement_imports", "original_json"));
                assertEquals(1, countColumn(connection, "notification_interest_events", "event_id"));
                assertEquals(0, countColumn(connection, "announcements", "lh_reception_place_owned"));
                assertEquals(1, countColumn(connection, "announcements", "application_schedule_reviewed"));
                assertEquals(1, countColumn(connection, "announcements", "lh_pan_id_reviewed"));
                assertEquals(1, countColumn(connection, "ingest_execution_ownership", "generation"));
                assertEquals(1, countColumn(connection, "ingest_execution_ownership", "owner_id"));
                assertEquals(1, countColumn(connection, "data_pipeline_executions", "stop_requested"));
                assertEquals(1, countColumn(connection, "data_pipeline_executions", "work_progress"));
                assertEquals(1, countColumn(connection, "data_pipeline_executions", "external_request_count"));
                assertEquals(1, countAllRows(connection, "ingest_execution_ownership"));
                assertEquals(0, countAllRows(connection, "announcement_application_schedules"));
                assertEquals(1, countColumn(connection, "myhome_complex_links", "approved_household_count"));
                assertEquals(1, countColumn(connection, "myhome_complex_merges", "before_state"));
                assertEquals(1, countColumn(connection, "housing_complex_aliases", "housing_complex_id"));
                assertEquals(0, countColumn(connection, "supply_rows", "lh_match_status"));
                assertEquals(1, countColumn(connection, "supply_rows", "housing_type_name"));
                assertEquals(1, countColumn(connection, "lh_announcement_detail_source", "request_hash"));
                assertEquals(1, countColumn(connection, "lh_announcement_detail_rows", "winner_announcement_date"));
                assertEquals(1, countColumn(connection, "lh_announcement_supply_source", "request_hash"));
                assertEquals("UNIQUE (source_id, source_order)",
                        constraintDefinition(connection, "lh_announcement_detail_rows_source_id_source_order_key"));
                assertEquals("UNIQUE (source_id, source_order)",
                        constraintDefinition(connection, "lh_announcement_supply_rows_source_id_source_order_key"));
            }
        }
        finally {
            dropDatabase(databaseName);
        }
    }

    @Test
    void 단지_임대료_범위는_최소와_최대를_함께_저장한다() throws Exception {
        String databaseName = "toadzip_price_range_" + UUID.randomUUID().toString().replace("-", "");
        String jdbcUrl = primaryTestDatabaseUrl(databaseName);
        createDatabase(databaseName);
        try {
            Flyway.configure().dataSource(jdbcUrl, "toadzip_test", "toadzip_test")
                    .locations("classpath:db/migration").load().migrate();

            try (Connection connection = DriverManager.getConnection(jdbcUrl, "toadzip_test", "toadzip_test");
                    Statement statement = connection.createStatement()) {
                statement.executeUpdate("""
                        INSERT INTO housing_complexes (id, city_county_district_code, latitude, legal_dong_code,
                            longitude, pnu, province_code, road_address, name, parking_space_count, provider,
                            source_complex_identifier, supply_type, total_household_count, admin_modified,
                            deposit_min, deposit_max)
                        VALUES (1, '11110', 37.5, '1111010100', 126.9, '1111010100100010000', '11',
                            '서울 테스트로 1', '테스트 단지', 80, 'LH', '123:NATIONAL_RENTAL', 'NATIONAL_RENTAL',
                            200, TRUE, 10000000, 30000000)
                        """);
                assertEquals("23514", assertThrows(SQLException.class, () -> statement.executeUpdate("""
                        UPDATE housing_complexes SET deposit_min = NULL WHERE id = 1
                        """)).getSQLState());
                assertEquals("23514", assertThrows(SQLException.class, () -> statement.executeUpdate("""
                        UPDATE housing_complexes SET deposit_max = NULL WHERE id = 1
                        """)).getSQLState());
                assertEquals("23514", assertThrows(SQLException.class, () -> statement.executeUpdate("""
                        UPDATE housing_complexes SET monthly_rent_min = 100000 WHERE id = 1
                        """)).getSQLState());
                assertEquals(1, statement.executeUpdate("""
                        UPDATE housing_complexes SET deposit_min = NULL, deposit_max = NULL WHERE id = 1
                        """));
            }
        }
        finally {
            dropDatabase(databaseName);
        }
    }

    private int countColumn(Connection connection, String tableName, String columnName) throws Exception {
        try (var columns = connection.getMetaData().getColumns(null, "public", tableName, columnName)) {
            return columns.next() ? 1 : 0;
        }
    }

    private int countAllRows(Connection connection, String tableName) throws Exception {
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT COUNT(*) FROM " + tableName)) {
            rows.next();
            return rows.getInt(1);
        }
    }

    private int countRequestRows(Connection connection, String tableName, String requestHash) throws Exception {
        try (var statement = connection.prepareStatement(
                "SELECT COUNT(*) FROM " + tableName + " rows JOIN lh_announcement_query_sources source"
                        + " ON source.id = rows.source_id"
                        + " WHERE source.pan_id = 'legacy-pan' AND source.request_hash = ?"
        )) {
            statement.setString(1, requestHash);
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }

    private String constraintDefinition(Connection connection, String constraintName) throws Exception {
        try (var statement = connection.prepareStatement("""
                SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = ?
                """)) {
            statement.setString(1, constraintName);
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                return result.getString(1);
            }
        }
    }

    private void createDatabase(String databaseName) throws Exception {
        try (Connection connection = adminConnection();
                Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE " + databaseName);
        }
    }

    private void dropDatabase(String databaseName) throws Exception {
        try (Connection connection = adminConnection();
                Statement statement = connection.createStatement()) {
            statement.execute("DROP DATABASE " + databaseName + " WITH (FORCE)");
        }
    }

    private Connection adminConnection() throws Exception {
        return DriverManager.getConnection(primaryTestDatabaseUrl("postgres"), "toadzip_test", "toadzip_test");
    }

    private ConfigurableEnvironment createIsolatedEnvironment(String jdbcUrl) {
        ConfigurableEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addFirst(new MapPropertySource(
                "isolatedTestProperties",
                Map.of(
                        "spring.datasource.url", jdbcUrl,
                        "spring.datasource.username", "toadzip_test",
                        "spring.datasource.password", "toadzip_test",
                        "spring.datasource.driver-class-name", "org.postgresql.Driver",
                        "app.datasource.shared.url", sharedTestDatabaseUrl(),
                        "app.datasource.shared.username", "toadzip_shared_test",
                        "app.datasource.shared.password", "toadzip_shared_test",
                        "app.datasource.shared.driver-class-name", "org.postgresql.Driver",
                        "spring.main.web-application-type", "none"
                )
        ));
        environment.setActiveProfiles("local");
        return environment;
    }

    private String sharedTestDatabaseUrl() {
        return PostgresTestDatabases.sharedUrl();
    }

    private int migrationCount() throws Exception {
        try (Stream<Path> migrations = Files.list(Path.of("src/main/resources/db/migration"))) {
            return Math.toIntExact(migrations.map(path -> path.getFileName().toString())
                    .filter(name -> name.endsWith(".sql") && (name.startsWith("V") || name.startsWith("R__")))
                    .count());
        }
    }

    private String versionedMigrationHistory() throws Exception {
        return versionedMigrations().stream().map(name -> "SQL:" + name.substring(1, name.indexOf("__"))
                .replace('_', '.')).collect(Collectors.joining(","));
    }

    private List<String> versionedMigrations() throws Exception {
        try (Stream<Path> migrations = Files.list(Path.of("src/main/resources/db/migration"))) {
            return migrations.map(path -> path.getFileName().toString())
                    .filter(name -> name.startsWith("V") && name.endsWith(".sql")).sorted().toList();
        }
    }

    private String primaryTestDatabaseUrl(String databaseName) {
        return PostgresTestDatabases.primaryUrl(databaseName);
    }
}
