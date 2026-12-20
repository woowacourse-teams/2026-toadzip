package com.toadzip.backend.housing.repository;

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
 * V20261221_01이 같은 면적에 공고문이 정한 주택형('55B', 면적으로 적은 '39.04', 같은 이름 '31')이 있는 숫자 형명 주택형만 휴지통으로
 * 옮기고 단지 이력을 남기는지 본다. 공급행이 쓰거나 관리자가 고쳤거나 공고 값을 반영한 숫자 형명, 공고문이 정하지 않은 주택형만 있는 면적,
 * 면적이 다른 주택형, 휴지통 단지는 그대로다.
 */
class TrashReplacedNumberOnlyHousingTypesMigrationTest {

    @Test
    void 공고문_주택타입이_대신하는_숫자_형명_주택형만_휴지통으로_옮긴다() throws Exception {
        String database = "number_only_types_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = connect("postgres"); Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + database);
            try {
                migration(database).target("20261220.02").load().migrate();
                try (Connection connection = connect(database); Statement seed = connection.createStatement()) {
                    seed(seed);
                }

                Flyway flyway = migration(database).target("20261221.01").load();
                assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
                flyway.validate();

                try (Connection connection = connect(database); Statement query = connection.createStatement()) {
                    assertThat(rows(query, "SELECT id::text FROM housing_types WHERE admin_deleted ORDER BY id::bigint"))
                            .containsExactly("1", "3", "11", "17", "20");
                    assertThat(rows(query, "SELECT id::text FROM housing_types WHERE admin_deleted AND admin_modified"
                            + " ORDER BY id::bigint")).containsExactly("1", "3", "11", "17", "20");
                    assertThat(rows(query, "SELECT resource_id || '|' || action || '|' || (after_value::jsonb ->> 'id')"
                            + " || '|' || (after_value::jsonb ->> 'reason') FROM admin_data_changes ORDER BY id"))
                            .containsExactly("1|DELETE_HOUSING_TYPE_REPLACED|1|공고문 주택타입 '55B'와(과) 같은 집",
                                    "1|DELETE_HOUSING_TYPE_REPLACED|3|공고문 주택타입 '25A'와(과) 같은 집",
                                    "1|DELETE_HOUSING_TYPE_REPLACED|11|공고문 주택타입 '39.04'와(과) 같은 집",
                                    "1|DELETE_HOUSING_TYPE_REPLACED|17|공고문 주택타입 '61[청년]'와(과) 같은 집",
                                    "1|DELETE_HOUSING_TYPE_REPLACED|20|공고문 주택타입 '31'와(과) 같은 집");
                    assertThat(rows(query, "SELECT id || '|' || version FROM housing_complexes ORDER BY id"))
                            .containsExactly("1|1", "2|0");
                }
            } finally {
                statement.execute("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
            }
        }
    }

    /**
     * 단지 1: 1 '55' ← 2 '55B'(공고 값 반영), 3 '25' ← 4 '25A'(공고 1의 공급행), 5 '59'(공급행이 씀) ← 6 '59A', 7 '84'(관리자 수정) ← 8 '84B',
     * 9 '36' 옆 10 '36A'(공고문이 정하지 않음), 11 '26' ← 12 '39.04'(면적으로 적은 이름), 13 '46' 옆 14 '46A'(면적이 다름),
 * 17 '61' ← 18 '61형'·19 '61[청년]'(둘 다 공고 값을 반영해 옮기지 않음), 20 '31' ← 21 '31'(같은 이름, 공고 1의 공급행).
     * 단지 2(휴지통): 15 '55' ← 16 '55B'.
     */
    private static void seed(Statement seed) throws SQLException {
        seed.execute("""
                INSERT INTO housing_complexes (id, city_county_district_code, latitude, legal_dong_code, longitude,
                    province_code, road_address, name, provider, source_complex_identifier, supply_type, admin_deleted,
                    version)
                VALUES (1, '48330', 35.3, '4833025000', 129.0, '48', '경상남도 양산시 동면 외송로 49', '단지 1', 'LH',
                        'C1:HAPPY_HOUSING', 'HAPPY_HOUSING', false, 0),
                    (2, '48330', 35.3, '4833025000', 129.0, '48', '경상남도 양산시 동면 외송로 50', '단지 2', 'LH',
                        'C2:HAPPY_HOUSING', 'HAPPY_HOUSING', true, 0)
                """);
        seed.execute("""
                INSERT INTO housing_types (id, housing_complex_id, name, exclusive_area, admin_modified,
                    announcement_observed_at)
                VALUES (1, 1, '55', 55.9100, false, NULL), (2, 1, '55B', 55.9100, false, TIMESTAMPTZ '2026-12-14 15:00Z'),
                    (3, 1, '025형', 25.9600, false, NULL), (4, 1, '25A', 25.9600, false, NULL),
                    (5, 1, '59', 59.9000, false, NULL), (6, 1, '59A', 59.9000, false, TIMESTAMPTZ '2026-12-14 15:00Z'),
                    (7, 1, '84', 84.9700, true, NULL), (8, 1, '84B', 84.9700, false, TIMESTAMPTZ '2026-12-14 15:00Z'),
                    (9, 1, '36', 36.9000, false, NULL), (10, 1, '36A', 36.9000, false, NULL),
                    (11, 1, '26', 26.3700, false, NULL), (12, 1, '39.04', 26.3700, false, TIMESTAMPTZ '2026-12-14 15:00Z'),
                    (13, 1, '46', 46.5000, false, NULL), (14, 1, '46A', 46.5100, false, TIMESTAMPTZ '2026-12-14 15:00Z'),
                    (15, 2, '55', 55.9100, false, NULL), (16, 2, '55B', 55.9100, false, TIMESTAMPTZ '2026-12-14 15:00Z'),
                    (17, 1, '61', 61.0000, false, NULL), (18, 1, '61형', 61.0000, false, TIMESTAMPTZ '2026-12-14 15:00Z'),
                    (19, 1, '61[청년]', 61.0000, false, TIMESTAMPTZ '2026-12-14 15:00Z'),
                    (20, 1, '31', 31.3200, false, NULL), (21, 1, '31', 31.3200, false, NULL)
                """);
        seed.execute("""
                INSERT INTO announcements (id, name, original_url, posted_date, provider, source_announcement_identifier,
                    followed_source_key, status, view_count, lifecycle_state)
                VALUES (1, '공고 1', 'https://example.com/1', DATE '2026-12-15', 'LH', 'LH:2026000441', 'LH:2026000441',
                        'ORIGINAL', 0, 'UNCONFIRMED')
                """);
        seed.execute("""
                INSERT INTO announcement_complexes (id, announcement_id, source_complex_name) VALUES (1, 1, '단지 1');
                INSERT INTO supply_rows (id, display_order, supply_category, announcement_id, housing_type_name,
                    announcement_complex_id, housing_type_id)
                VALUES (1, 0, 'NEW_SUPPLY', 1, '25A', 1, 4), (2, 1, 'NEW_SUPPLY', 1, '59', 1, 5),
                    (3, 2, 'NEW_SUPPLY', 1, '31', 1, 21)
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
