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
 * V20261208_01이 기관 준비 줄 테이블과 공급 재확인·LH 접수처 소유 열을 지우고, LH 상세가 준 접수처는 공고문으로 확정하기 전이고
 * 관리자가 고치지 않은 공고에서만 지우는지 본다. 확정한 공고와 관리자가 고친 공고의 접수처는 공고문이나 사람이 정한 값이라 남아야 한다.
 */
class PdfFirstAnnouncementValuesMigrationTest {

    @Test
    void 확정_전이고_관리자가_고치지_않은_공고의_LH_접수처만_지우고_준비_줄_테이블과_공급_재확인_열을_지운다() throws Exception {
        String database = "pdf_first_values_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = connect("postgres"); Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + database);
            try {
                migration(database).target("20261207.01").load().migrate();
                try (Connection connection = connect(database); Statement seed = connection.createStatement()) {
                    seedOldShape(seed);
                }

                Flyway flyway = migration(database).target("20261208.01").load();
                assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
                flyway.validate();

                try (Connection connection = connect(database); Statement query = connection.createStatement()) {
                    // 공고 1(확정 전·LH 소유·관리자 미수정)의 접수처 두 곳만 지운다. 2는 확정, 3은 관리자 수정, 4는 LH 소유가 아니다.
                    assertThat(rows(query, "SELECT announcement_id || '|' || display_order || '|' || name"
                            + " FROM announcement_reception_places ORDER BY announcement_id, display_order"))
                            .containsExactly("2|0|확정한 공고 접수처", "3|0|관리자가 고친 접수처", "4|0|게시판 접수처");
                    // 접수처만 지우고 공고와 준비 단지는 그대로다.
                    assertThat(rows(query, "SELECT id::text FROM announcements ORDER BY id"))
                            .containsExactly("1", "2", "3", "4");
                    assertThat(rows(query,
                            "SELECT announcement_id || '|' || source_complex_name FROM agency_complexes"))
                            .containsExactly("1|행복단지");
                    assertThat(rows(query, "SELECT COALESCE(to_regclass('agency_supply_lines')::text, '-')"))
                            .containsExactly("-");
                    assertThat(rows(query, """
                            SELECT column_name FROM information_schema.columns
                            WHERE table_name = 'announcements' AND column_name IN ('lh_supply_fingerprint',
                                'supply_recheck_required', 'lh_reception_place_owned')
                            """)).isEmpty();
                }
            } finally {
                statement.execute("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
            }
        }
    }

    /**
     * 공고 1: 확정 전, LH가 접수처를 맡음(접수처 둘, 준비 단지와 준비 줄). 2: LH가 맡았지만 정본을 확정함. 3: LH가 맡았지만 관리자가
     * 고침. 4: LH가 맡지 않은 확정 전 공고.
     */
    private static void seedOldShape(Statement seed) throws SQLException {
        seed.execute("""
                INSERT INTO announcements (id, name, original_url, posted_date, provider,
                    source_announcement_identifier, status, view_count, release_status, lh_reception_place_owned,
                    supply_confirmed_at, admin_modified, lh_supply_fingerprint, supply_recheck_required)
                VALUES (1, '공고 1', 'https://example.com/1', DATE '2026-11-01', 'LH', 'LH:1', 'ORIGINAL', 0,
                        'UNCONFIRMED', true, NULL, false, 'fingerprint', false),
                    (2, '공고 2', 'https://example.com/2', DATE '2026-11-01', 'LH', 'LH:2', 'ORIGINAL', 0,
                        'UNCONFIRMED', true, TIMESTAMPTZ '2026-11-02 00:00:00+00', false, 'fingerprint', true),
                    (3, '공고 3', 'https://example.com/3', DATE '2026-11-01', 'LH', 'LH:3', 'ORIGINAL', 0,
                        'UNCONFIRMED', true, NULL, true, NULL, false),
                    (4, '공고 4', 'https://example.com/4', DATE '2026-11-01', 'GH', 'GH:4', 'ORIGINAL', 0,
                        'UNCONFIRMED', false, NULL, false, NULL, false)
                """);
        seed.execute("""
                INSERT INTO announcement_reception_places (announcement_id, display_order, name, method, address,
                    contact)
                VALUES (1, 0, 'LH 접수처', 'VISIT', '경기도 화성시 리츠로 1', '031-000-0000'),
                    (1, 1, '관리사무소', 'VISIT', '경기도 화성시 리츠로 2', NULL),
                    (2, 0, '확정한 공고 접수처', 'VISIT', '경기도 화성시 리츠로 3', NULL),
                    (3, 0, '관리자가 고친 접수처', 'ONLINE', NULL, NULL),
                    (4, 0, '게시판 접수처', 'ONLINE', NULL, NULL)
                """);
        seed.execute("""
                INSERT INTO agency_complexes (id, announcement_id, source_complex_name, present_in_source)
                VALUES (101, 1, '행복단지', true)
                """);
        seed.execute("""
                INSERT INTO agency_supply_lines (id, announcement_id, agency_complex_id, agency, source_line_key,
                    display_order, complex_name, housing_type_name, supply_category)
                VALUES (1, 1, 101, 'LH', 'LH:1', 0, '행복단지', '26A', 'NEW_SUPPLY')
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
