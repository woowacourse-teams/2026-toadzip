package com.toadzip.backend.announcement.complex.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.announcement.complex.domain.AnnouncementHousingComplex;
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
 * V20261223_01이 공고 단지의 연결 단지를 연결 표로 옮긴 뒤에도 사용자 화면의 공고↔단지 연결과 관리자의 연결 기록(방법·사람·시각)이 그대로인지
 * 본다. 옮기기 전 공개 규칙은 확정한 공고의 제외하지 않은 공급행이 있는 공고 단지다(LINKS_BEFORE).
 */
class AnnouncementComplexLinksMigrationTest {

    private static final String LINKS_BEFORE = """
            SELECT DISTINCT link.announcement_id || ' ' || link.housing_complex_id FROM announcement_complexes link
            WHERE link.housing_complex_id IS NOT NULL AND EXISTS (SELECT 1 FROM supply_rows link_row
                WHERE link_row.announcement_complex_id = link.id AND link_row.admin_excluded = false)
            ORDER BY 1
            """;
    private static final String LINKS_AFTER = "SELECT announcement_id || ' ' || housing_complex_id FROM ("
            + AnnouncementHousingComplex.LINKS + ") link ORDER BY 1";
    private static final String RECORDS = """
            SELECT id || '|' || COALESCE(housing_complex_id::text, '-') || '|' || COALESCE(link_method, '-') || '|'
                || COALESCE(linked_by, '-') || '|' || COALESCE(linked_at::text, '-')
            FROM announcement_complexes ORDER BY id
            """;

    @Test
    void 이미_있는_연결을_그대로_옮기고_공고_단지를_지우면_연결도_지운다() throws Exception {
        String database = "complex_links_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = connect("postgres"); Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + database);
            try {
                migration(database).target("20261221.03").load().migrate();
                List<String> linksBefore;
                List<String> recordsBefore;
                try (Connection connection = connect(database); Statement seed = connection.createStatement()) {
                    seed(seed);
                    linksBefore = rows(seed, LINKS_BEFORE);
                    recordsBefore = rows(seed, RECORDS);
                }

                Flyway flyway = migration(database).target("20261223.01").load();
                assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);

                try (Connection connection = connect(database); Statement query = connection.createStatement()) {
                    assertThat(linksBefore).containsExactly("1 905", "1 906");
                    assertThat(rows(query, LINKS_AFTER)).isEqualTo(linksBefore);
                    assertThat(rows(query, RECORDS)).isEqualTo(recordsBefore);
                    assertThat(rows(query, "SELECT announcement_complex_id || ' ' || housing_complex_id "
                            + "FROM announcement_complex_links ORDER BY 1"))
                            .containsExactly("101 905", "102 906", "103 905");
                    assertThatThrownBy(() -> query.execute("INSERT INTO announcement_complex_links VALUES (101, 905)"))
                            .isInstanceOf(SQLException.class).hasMessageContaining("pk_announcement_complex_links");
                    query.execute("DELETE FROM announcement_complexes WHERE id = 103");
                    assertThat(rows(query, "SELECT housing_complex_id::text FROM announcement_complex_links "
                            + "WHERE announcement_complex_id = 103")).isEmpty();
                }
            } finally {
                statement.execute("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
            }
        }
    }

    /** 공고 하나에 공급행이 있는 연결 둘(101·102), 공급행이 없는 연결(103), 미연결(104)을 둔다. */
    private static void seed(Statement seed) throws SQLException {
        seed.execute("""
                INSERT INTO housing_complexes (id, name, source_complex_identifier, city_county_district_code, latitude,
                    legal_dong_code, longitude, province_code, road_address, provider, supply_type)
                VALUES (905, '행복단지', 'manual:905', '11140', 37.5, '1114010100', 127, '11', '주소', 'SH',
                        'HAPPY_HOUSING'),
                    (906, '다른단지', 'manual:906', '11140', 37.5, '1114010100', 127, '11', '주소', 'SH',
                        'HAPPY_HOUSING')
                """);
        seed.execute("""
                INSERT INTO announcements (id, name, original_url, posted_date, provider,
                    source_announcement_identifier, followed_source_key, status, view_count, supply_confirmed_at,
                    application_start_date, application_end_date, supply_type, recruitment_type)
                VALUES (1, '확정 공고', 'https://example.com/1', DATE '2026-11-01', 'SH', 'links-1', 'links-1',
                        'ORIGINAL', 0, CURRENT_TIMESTAMP, DATE '2026-11-10', DATE '2026-11-12', 'HAPPY_HOUSING', 'NEW')
                """);
        seed.execute("""
                INSERT INTO announcement_complexes (id, announcement_id, source_complex_name, housing_complex_id,
                    link_method, linked_by, linked_at)
                VALUES (101, 1, '행복단지', 905, 'ADMIN', 'admin', TIMESTAMPTZ '2026-11-02 00:00:00Z'),
                    (102, 1, '다른단지', 906, 'AUTO', 'LH 공고 정제', TIMESTAMPTZ '2026-11-01 00:00:00Z'),
                    (103, 1, '행 없는 단지', 905, 'MIGRATED', 'migration', TIMESTAMPTZ '2026-10-01 00:00:00Z'),
                    (104, 1, '마곡지구', NULL, NULL, NULL, NULL)
                """);
        seed.execute("""
                INSERT INTO supply_rows (id, announcement_id, announcement_complex_id, housing_type_name, display_order,
                    supply_category)
                VALUES (11, 1, 101, '26A', 0, 'NEW_SUPPLY'), (12, 1, 102, '36A', 1, 'NEW_SUPPLY'),
                    (13, 1, 104, '49', 2, 'NEW_SUPPLY')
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

    private static FluentConfiguration migration(String database) {
        return Flyway.configure().dataSource(url(database), "toadzip_test", "toadzip_test")
                .locations("classpath:db/migration");
    }

    private static Connection connect(String database) throws SQLException {
        return DriverManager.getConnection(url(database), "toadzip_test", "toadzip_test");
    }

    private static String url(String database) {
        return PostgresTestDatabases.primaryUrl(database);
    }
}
