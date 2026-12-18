package com.toadzip.backend.ingest.refinement.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.global.config.PostgresTestDatabases;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.Test;

/** V20261219_03이 정제 실패의 기관별 칸(SH·GH 원천 식별자, LH 공고 ID)을 원천 키 한 칸으로 옮기는지 본다. */
class AnnouncementRefinementFailureMigrationTest {

    @Test
    void 정제_실패의_SH_GH_원천_식별자와_LH_공고_ID를_원천_키로_옮기고_원천을_못_읽은_실패는_비워_둔다() throws Exception {
        String database = "refinement_failure_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = connect("postgres"); Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + database);
            try {
                migration(database).target("20261219.02").load().migrate();
                try (Connection connection = connect(database); Statement seed = connection.createStatement()) {
                    seed.execute("""
                            INSERT INTO announcement_refinement_failures (id, provider, source_key,
                                source_announcement_identifier, pan_id, reason, detail, occurred_at, last_occurred_at,
                                occurrence_count, recurrence_count, status)
                            VALUES
                                (1, 'LH', '01:06:10:2026000123', NULL, '2026000123', 'SOURCE_REFINEMENT_FAILED',
                                    '실패', now(), now(), 1, 0, 'PENDING'),
                                (2, 'SH', 'SH:9', 'SH:9', NULL, 'SOURCE_REFINEMENT_FAILED',
                                    '실패', now(), now(), 1, 0, 'PENDING'),
                                (3, 'GH', 'GH:801', 'GH:801', NULL, 'SOURCE_REFINEMENT_FAILED',
                                    '실패', now(), now(), 1, 0, 'RESOLVED'),
                                (4, 'GH', 'GH 페이지 7', NULL, NULL, 'SOURCE_LOOKUP_FAILED',
                                    '실패', now(), now(), 1, 0, 'PENDING')
                            """);
                }

                Flyway flyway = migration(database).target("20261219.03").load();
                assertThat(flyway.migrate().migrationsExecuted).isOne();
                flyway.validate();

                try (Connection connection = connect(database); Statement query = connection.createStatement()) {
                    assertThat(rows(query, """
                            SELECT id || '|' || coalesce(source_announcement_key, '-')
                            FROM announcement_refinement_failures ORDER BY id
                            """)).containsExactly("1|LH:2026000123", "2|SH:9", "3|GH:801", "4|-");
                    assertThat(rows(query, """
                            SELECT column_name FROM information_schema.columns
                            WHERE table_name = 'announcement_refinement_failures'
                                AND column_name IN ('pan_id', 'source_announcement_identifier')
                            """)).isEmpty();
                }
            } finally {
                statement.execute("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
            }
        }
    }

    private static List<String> rows(Statement query, String sql) throws SQLException {
        List<String> values = new ArrayList<>();
        try (var result = query.executeQuery(sql)) {
            while (result.next()) {
                values.add(result.getString(1));
            }
        }
        return values;
    }

    private FluentConfiguration migration(String database) {
        return Flyway.configure().dataSource(url(database), "toadzip_test", "toadzip_test")
                .locations("classpath:db/migration");
    }

    private Connection connect(String database) throws SQLException {
        return DriverManager.getConnection(url(database), "toadzip_test", "toadzip_test");
    }

    private String url(String database) {
        return PostgresTestDatabases.primaryUrl(database);
    }
}
