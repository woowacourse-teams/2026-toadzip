package com.toadzip.backend.announcement.repository;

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

/**
 * V20261208_02가 공고문으로 확정하기 전 공고의 끝난 추출 작업과 임시저장·자동 공개 결정만 지워, 그 공고가 처리 단계
 * '추출 전'으로 돌아가 다시 추출되는지 본다. 확정한 공고의 기록과 진행 중인 작업은 남아야 한다.
 */
class DiscardPrePdfFirstExtractionsMigrationTest {

    @Test
    void 확정_전_공고의_끝난_추출_작업과_임시저장_결정만_지워_추출_전으로_돌린다() throws Exception {
        String database = "discard_extractions_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = connect("postgres"); Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + database);
            try {
                migration(database).target("20261208.01").load().migrate();
                try (Connection connection = connect(database); Statement seed = connection.createStatement()) {
                    seed(seed);
                }

                Flyway flyway = migration(database).target("20261208.02").load();
                assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
                flyway.validate();

                try (Connection connection = connect(database); Statement query = connection.createStatement()) {
                    // 공고 1(확정 전)의 성공·실패 작업 11·12만 지운다. 21은 확정한 공고, 31은 진행 중인 작업이다.
                    assertThat(rows(query, "SELECT id || '|' || status FROM ai_jobs ORDER BY id"))
                            .containsExactly("21|SUCCEEDED", "31|PENDING");
                    assertThat(rows(query, "SELECT job_id || '|' || outcome FROM pdf_publication_decisions"))
                            .containsExactly("21|PUBLISHED");
                    // 확정 전 공고 1·3의 임시저장은 추출 작업 번호가 없어도('이전 결과'를 불러온 것) 지운다. 확정한 공고 2의 것은 남는다.
                    assertThat(rows(query, "SELECT announcement_id || '|' || admin_login_identifier"
                            + " FROM announcement_correction_drafts ORDER BY admin_login_identifier"))
                            .containsExactly("2|admin", "2|other");
                    assertThat(rows(query, "SELECT a.id || '|' || " + AnnouncementProcessingStageSql.stage("a")
                            + " FROM announcements a " + AnnouncementProcessingStageSql.joins("a") + " ORDER BY a.id"))
                            .containsExactly("1|NOT_EXTRACTED", "2|CONFIRMED", "3|EXTRACTING");
                }
            } finally {
                statement.execute("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
            }
        }
    }

    /**
     * 공고 1: 확정 전, 자동 추출이 성공해 보류된 작업(11)과 실패한 작업(12), 그 결과 위의 임시저장. 2: 확정, 공개 결정이 붙은 작업(21)과
     * 임시저장 둘(하나는 추출 작업 번호 없음). 3: 확정 전, 진행 중인 작업(31)과 추출 작업 번호 없는 임시저장.
     */
    private static void seed(Statement seed) throws SQLException {
        seed.execute("""
                INSERT INTO announcements (id, name, original_url, posted_date, provider,
                    source_announcement_identifier, status, view_count, release_status, supply_confirmed_at,
                    admin_modified)
                VALUES (1, '공고 1', 'https://example.com/1', DATE '2026-11-01', 'LH', 'LH:1', 'ORIGINAL', 0,
                        'UNCONFIRMED', NULL, false),
                    (2, '공고 2', 'https://example.com/2', DATE '2026-11-01', 'LH', 'LH:2', 'ORIGINAL', 0,
                        'UNCONFIRMED', TIMESTAMPTZ '2026-11-02 00:00:00+00', false),
                    (3, '공고 3', 'https://example.com/3', DATE '2026-11-01', 'LH', 'LH:3', 'ORIGINAL', 0,
                        'UNCONFIRMED', NULL, false)
                """);
        seed.execute("""
                INSERT INTO announcement_attachments (announcement_id, display_order, file_name, file_url,
                    file_type)
                VALUES (1, 0, '공고문.pdf', 'https://example.com/1.pdf', 'ANNOUNCEMENT')
                """);
        seed.execute("""
                INSERT INTO ai_jobs (id, kind, announcement_id, request_source, status, next_attempt_at, file_name,
                    pdf_sha256, pdf, result, error_code, created_at, completed_at)
                VALUES (11, 'ANNOUNCEMENT_PDF_EXTRACTION', 1, 'BATCH', 'SUCCEEDED', now(), '공고문.pdf', 'a', NULL,
                        '{}', NULL, now(), now()),
                    (12, 'ANNOUNCEMENT_PDF_EXTRACTION', 1, 'ADMIN', 'FAILED', now(), '공고문.pdf', 'a', NULL,
                        NULL, 'MODEL_ERROR', now(), now()),
                    (21, 'ANNOUNCEMENT_PDF_EXTRACTION', 2, 'BATCH', 'SUCCEEDED', now(), '공고문.pdf', 'b', NULL,
                        '{}', NULL, now(), now()),
                    (31, 'ANNOUNCEMENT_PDF_EXTRACTION', 3, 'ADMIN', 'PENDING', now(), '공고문.pdf', 'c', '\\x00',
                        NULL, NULL, now(), NULL)
                """);
        seed.execute("""
                INSERT INTO pdf_publication_decisions (job_id, outcome, reason)
                VALUES (11, 'REVIEW', '보류'), (21, 'PUBLISHED', '공개')
                """);
        seed.execute("""
                INSERT INTO announcement_correction_drafts (announcement_id, admin_login_identifier, payload,
                    base_snapshot_token, pdf_sha256, extraction_id, revision, created_at, updated_at)
                VALUES (1, 'admin', '{}', 'token', 'a', 11, 1, now(), now()),
                    (2, 'admin', '{}', 'token', 'b', 21, 1, now(), now()),
                    (2, 'other', '{}', 'token', 'b', NULL, 1, now(), now()),
                    (3, 'admin', '{}', 'token', NULL, NULL, 1, now(), now())
                """);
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
