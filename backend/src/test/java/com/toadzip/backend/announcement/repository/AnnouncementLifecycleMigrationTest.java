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
 * V20261219_01이 공개 상태와 관리자 수정·공급표 확정 조합을 수명주기 상태로 빠짐없이 옮기고 공개 상태를 계산 칸으로 남기는지, V20261219_02가
 * LH 공고 ID 칸을 따르는 원천 키로 바꾸는지 본다.
 */
class AnnouncementLifecycleMigrationTest {

    @Test
    void 기존_공개_상태와_보정_조합을_수명주기로_옮기고_LH_공고_ID를_따르는_원천_키로_바꾼다() throws Exception {
        String database = "lifecycle_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = connect("postgres"); Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + database);
            try {
                migration(database).target("20261218.01").load().migrate();
                try (Connection connection = connect(database); Statement seed = connection.createStatement()) {
                    seed(seed);
                }

                Flyway flyway = migration(database).target("20261219.02").load();
                assertThat(flyway.migrate().migrationsExecuted).isEqualTo(2);
                flyway.validate();

                try (Connection connection = connect(database); Statement query = connection.createStatement()) {
                    // 공개는 손대지 않은 LH 공고도 확정, 미확정 가운데 관리자가 고쳤거나 공급표를 확정한 공고는 확정 대기다.
                    assertThat(rows(query, """
                            SELECT id || '|' || lifecycle_state || '|' || release_status || '|' || followed_source_key
                                || '|' || coalesce(previous_followed_source_key, '-') || '|' || followed_source_confirmed
                            FROM announcements ORDER BY id
                            """)).containsExactly(
                            "1|CONFIRMED|PUBLISHED|LH:2026000100|-|false",
                            "2|UNCONFIRMED|UNCONFIRMED|GH:801|-|false",
                            "3|CONFIRMED_PENDING|UNCONFIRMED|SH:9|-|false",
                            "4|CONFIRMED_PENDING|UNCONFIRMED|GH:802|-|false",
                            "5|CONFIRMED|PUBLISHED|LH:2026000500|LH:2026000100|true",
                            "6|CONFIRMED|PUBLISHED|GH:803|-|false",
                            "7|CONFIRMED|PUBLISHED|SH:10|-|false",
                            "8|CONFIRMED_PENDING|UNCONFIRMED|SH:11|-|false");

                    // 공개 상태는 수명주기에서 계산되고, 비교 공고 재확인은 공개 여부가 바뀐 전이에서만 쌓인다.
                    String generations = "SELECT announcement_id || ':' || generation FROM comparison_notice_rechecks"
                            + " WHERE announcement_id IN (2, 6) ORDER BY announcement_id";
                    List<String> before = rows(query, generations);
                    assertThat(before).containsExactly("2:1", "6:1");
                    query.execute("UPDATE announcements SET lifecycle_state = 'CONFIRMED_PENDING' WHERE id IN (2, 6)");
                    assertThat(rows(query, "SELECT id || ':' || release_status FROM announcements WHERE id IN (2, 6)"
                            + " ORDER BY id")).containsExactly("2:UNCONFIRMED", "6:UNCONFIRMED");
                    assertThat(rows(query, generations)).containsExactly("2:1", "6:2");
                }
            } finally {
                statement.execute("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
            }
        }
    }

    /**
     * 공고 1: 공개된 손대지 않은 LH. 2: 미확정 GH. 3: 관리자가 고친 미확정 SH. 4: 공급표를 확정한 미확정 GH. 5: 1을 이전 공고로 공식
     * 확인한 공개 LH 정정공고. 6: 관리자가 고친 공개 GH. 7: 공급표를 확정한 공개 SH. 8: 관리자가 고치고 공급표도 확정한 미확정 SH. 넣을 때
     * 비교 공고 재확인 트리거가 각 원공고의 재확인 행을 1세대로 만든다.
     */
    private static void seed(Statement seed) throws SQLException {
        seed.execute("""
                INSERT INTO announcements (id, name, original_url, posted_date, provider,
                    source_announcement_identifier, status, view_count, release_status, admin_modified, lh_pan_id,
                    previous_lh_pan_id, lh_pan_id_reviewed, previous_announcement_id, supply_confirmed_at,
                    application_start_date, application_end_date, winner_announcement_date, supply_type,
                    recruitment_type)
                VALUES (1, '공고 1', 'https://example.com/1', DATE '2026-09-01', 'LH', 'LH:2026000100', 'ORIGINAL', 0,
                        'PUBLISHED', false, '2026000100', NULL, false, NULL, NULL,
                        DATE '2026-09-10', DATE '2026-09-12', DATE '2026-10-01', 'HAPPY_HOUSING', 'NEW'),
                    (2, '공고 2', 'https://example.com/2', DATE '2026-09-01', 'GH', 'GH:801', 'ORIGINAL', 0,
                        'UNCONFIRMED', false, NULL, NULL, false, NULL, NULL, NULL, NULL, NULL, NULL, NULL),
                    (3, '공고 3', 'https://example.com/3', DATE '2026-09-01', 'SH', 'SH:9', 'ORIGINAL', 0,
                        'UNCONFIRMED', true, NULL, NULL, false, NULL, NULL, NULL, NULL, NULL, NULL, NULL),
                    (4, '공고 4', 'https://example.com/4', DATE '2026-09-01', 'GH', 'GH:802', 'ORIGINAL', 0,
                        'UNCONFIRMED', false, NULL, NULL, false, NULL, now(), NULL, NULL, NULL, NULL, NULL),
                    (5, '공고 5', 'https://example.com/5', DATE '2026-09-05', 'LH', 'LH:2026000500', 'CORRECTION', 0,
                        'PUBLISHED', false, '2026000500', '2026000100', true, 1, NULL,
                        DATE '2026-09-10', DATE '2026-09-12', DATE '2026-10-01', 'HAPPY_HOUSING', 'NEW'),
                    (6, '공고 6', 'https://example.com/6', DATE '2026-09-01', 'GH', 'GH:803', 'ORIGINAL', 0,
                        'PUBLISHED', true, NULL, NULL, false, NULL, NULL,
                        DATE '2026-09-10', DATE '2026-09-12', DATE '2026-10-01', 'HAPPY_HOUSING', 'NEW'),
                    (7, '공고 7', 'https://example.com/7', DATE '2026-09-01', 'SH', 'SH:10', 'ORIGINAL', 0,
                        'PUBLISHED', false, NULL, NULL, false, NULL, now(),
                        DATE '2026-09-10', DATE '2026-09-12', DATE '2026-10-01', 'HAPPY_HOUSING', 'NEW'),
                    (8, '공고 8', 'https://example.com/8', DATE '2026-09-01', 'SH', 'SH:11', 'ORIGINAL', 0,
                        'UNCONFIRMED', true, NULL, NULL, false, NULL, now(), NULL, NULL, NULL, NULL, NULL);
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
