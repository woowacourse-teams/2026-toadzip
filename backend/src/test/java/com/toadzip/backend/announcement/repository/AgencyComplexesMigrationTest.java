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
 * V20261207_01이 LH·GH 공고 단지 중 준비 줄이 가리키거나 공급행이 가리키지 않는 것을 준비 단지로 복사하고, 준비 줄을 복사본으로
 * 옮기며, 공급행이 가리키지 않는 공고 단지를 지우는지 본다. 공급행이 가리키는 공고 단지는 정본으로 남아야 공급행이 그대로다.
 */
class AgencyComplexesMigrationTest {

    @Test
    void 기관_공고_단지를_준비_단지로_복사하고_준비_줄을_옮기고_공급행이_없는_공고_단지를_지운다() throws Exception {
        String database = "agency_complexes_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = connect("postgres"); Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + database);
            try {
                migration(database).target("20261122.01").load().migrate();
                try (Connection connection = connect(database); Statement seed = connection.createStatement()) {
                    seedOldShape(seed);
                }

                Flyway flyway = migration(database).target("20261207.01").load();
                assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
                flyway.validate();

                try (Connection connection = connect(database); Statement query = connection.createStatement()) {
                    // 공고 1·6: 준비 줄·공급행이 함께 가리킨 단지(복사본이 준비 단지), 3: 준비 줄만, 4: 아무도 안 가리킴.
                    // 공급행만 가리키는 단지(2, ETC 5)는 복사하지 않는다. 모든 열이 그대로다.
                    assertThat(rows(query, """
                            SELECT announcement_id || '|' || source_complex_name || '|' || COALESCE(road_address, '-')
                                || '|' || COALESCE(total_household_count::text, '-') || '|' || present_in_source || '|'
                                || COALESCE(housing_complex_id::text, '-') || '|' || COALESCE(link_method, '-') || '|'
                                || COALESCE(linked_by, '-') || '|' || (created_at = TIMESTAMPTZ '2026-11-01 00:00:00+00')
                            FROM agency_complexes ORDER BY announcement_id
                            """)).containsExactly(
                            "1|행복단지|경기도 화성시 리츠로 1|120|true|1|AUTO|LH 공고 정제|true",
                            "3|준비 전용 단지|-|-|false|-|-|-|true",
                            "4|누구도 안 가리키는 단지|-|-|true|-|-|-|true",
                            "6|다산|경기도 남양주시 다산로 1|-|true|-|ADMIN|operator|true");
                    // 준비 줄은 복사본으로 옮긴다. 공고 단지 열은 없다.
                    assertThat(rows(query, """
                            SELECT line.source_line_key || '|' || copied.announcement_id || '|' || copied.source_complex_name
                            FROM agency_supply_lines line JOIN agency_complexes copied ON copied.id = line.agency_complex_id
                            ORDER BY line.id
                            """)).containsExactly("LH:1|1|행복단지", "LH:3|3|준비 전용 단지", "GH:6|6|다산");
                    assertThat(rows(query, """
                            SELECT column_name FROM information_schema.columns
                            WHERE table_name = 'agency_supply_lines' AND column_name LIKE '%complex_id' ORDER BY 1
                            """)).containsExactly("agency_complex_id");
                    // 공급행이 가리키는 공고 단지는 정본으로 남고, 가리키지 않는 공고 단지(3·4)는 지운다.
                    assertThat(rows(query, "SELECT id || '|' || announcement_id || '|' || source_complex_name"
                            + " FROM announcement_complexes ORDER BY id")).containsExactly("101|1|행복단지",
                            "201|2|공급표 전용 단지", "501|5|등록 단지", "601|6|다산");
                    assertThat(rows(query, "SELECT id || '|' || announcement_complex_id FROM supply_rows ORDER BY id"))
                            .containsExactly("11|101", "21|201", "51|501", "61|601");
                    // 정본 쪽 present_in_source는 없고 연결 열은 그대로다.
                    assertThat(rows(query, """
                            SELECT column_name FROM information_schema.columns
                            WHERE table_name = 'announcement_complexes' AND column_name = 'present_in_source'
                            """)).isEmpty();
                    assertThat(rows(query, "SELECT id || '|' || COALESCE(housing_complex_id::text, '-') || '|'"
                            + " || COALESCE(link_method, '-') FROM announcement_complexes ORDER BY id"))
                            .containsExactly("101|1|AUTO", "201|-|-", "501|-|-", "601|-|ADMIN");
                    // 준비 단지가 지워지면 준비 줄은 남고 단지만 빈다.
                    query.execute("DELETE FROM agency_complexes WHERE announcement_id = 3");
                    assertThat(rows(query, "SELECT COALESCE(agency_complex_id::text, '-') FROM agency_supply_lines"
                            + " WHERE source_line_key = 'LH:3'")).containsExactly("-");
                }
            } finally {
                statement.execute("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
            }
        }
    }

    /** 공고 1: LH 준비 줄·공급행 함께. 2: LH 공급행만. 3: LH 준비 줄만(원천에서 빠짐). 4: LH 아무도 안 가리킴. 5: ETC 공급행만. 6: GH 함께. */
    private static void seedOldShape(Statement seed) throws SQLException {
        seed.execute("""
                INSERT INTO housing_complexes (id, name, source_complex_identifier, city_county_district_code, latitude,
                    legal_dong_code, longitude, province_code, road_address, provider, supply_type)
                VALUES (1, '행복단지', 'manual:1', '11140', 37.5, '1114010100', 127, '11', '주소', 'LH', 'HAPPY_HOUSING')
                """);
        seed.execute("""
                INSERT INTO announcements (id, name, original_url, posted_date, provider, source_announcement_identifier,
                    status, view_count, release_status)
                VALUES (1, '공고 1', 'https://example.com/1', DATE '2026-11-01', 'LH', 'lh-1', 'ORIGINAL', 0, 'UNCONFIRMED'),
                    (2, '공고 2', 'https://example.com/2', DATE '2026-11-01', 'LH', 'lh-2', 'ORIGINAL', 0, 'UNCONFIRMED'),
                    (3, '공고 3', 'https://example.com/3', DATE '2026-11-01', 'LH', 'lh-3', 'ORIGINAL', 0, 'UNCONFIRMED'),
                    (4, '공고 4', 'https://example.com/4', DATE '2026-11-01', 'LH', 'lh-4', 'ORIGINAL', 0, 'UNCONFIRMED'),
                    (5, '공고 5', 'https://example.com/5', DATE '2026-11-01', 'ETC', 'etc-5', 'ORIGINAL', 0, 'UNCONFIRMED'),
                    (6, '공고 6', 'https://example.com/6', DATE '2026-11-01', 'GH', 'GH:6', 'ORIGINAL', 0, 'UNCONFIRMED')
                """);
        seed.execute("""
                INSERT INTO announcement_complexes (id, announcement_id, source_complex_name, road_address,
                    total_household_count, present_in_source, housing_complex_id, link_method, linked_by, linked_at,
                    created_at)
                VALUES (101, 1, '행복단지', '경기도 화성시 리츠로 1', 120, true, 1, 'AUTO', 'LH 공고 정제', CURRENT_TIMESTAMP,
                        TIMESTAMPTZ '2026-11-01 00:00:00+00'),
                    (201, 2, '공급표 전용 단지', NULL, NULL, true, NULL, NULL, NULL, NULL, TIMESTAMPTZ '2026-11-01 00:00:00+00'),
                    (301, 3, '준비 전용 단지', NULL, NULL, false, NULL, NULL, NULL, NULL, TIMESTAMPTZ '2026-11-01 00:00:00+00'),
                    (401, 4, '누구도 안 가리키는 단지', NULL, NULL, true, NULL, NULL, NULL, NULL,
                        TIMESTAMPTZ '2026-11-01 00:00:00+00'),
                    (501, 5, '등록 단지', NULL, NULL, true, NULL, NULL, NULL, NULL, TIMESTAMPTZ '2026-11-01 00:00:00+00'),
                    (601, 6, '다산', '경기도 남양주시 다산로 1', NULL, true, NULL, 'ADMIN', 'operator', CURRENT_TIMESTAMP,
                        TIMESTAMPTZ '2026-11-01 00:00:00+00')
                """);
        seed.execute("""
                INSERT INTO agency_supply_lines (id, announcement_id, announcement_complex_id, agency, source_line_key,
                    display_order, complex_name, housing_type_name, supply_category)
                VALUES (1, 1, 101, 'LH', 'LH:1', 0, '행복단지', '26A', 'NEW_SUPPLY'),
                    (3, 3, 301, 'LH', 'LH:3', 0, '준비 전용 단지', '26A', 'NEW_SUPPLY'),
                    (6, 6, 601, 'GH', 'GH:6', 0, '다산', '46A', 'NEW_SUPPLY')
                """);
        seed.execute("""
                INSERT INTO supply_rows (id, announcement_id, announcement_complex_id, display_order, housing_type_name,
                    supply_category)
                VALUES (11, 1, 101, 0, '26A', 'NEW_SUPPLY'), (21, 2, 201, 0, '26A', 'NEW_SUPPLY'),
                    (51, 5, 501, 0, '26A', 'NEW_SUPPLY'), (61, 6, 601, 0, '46A', 'NEW_SUPPLY')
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
