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
 * V20261218_01이 원천 키(LH:·GH:·SH:·ADMIN_ENTRY-)가 아닌 마이홈 공고와 그 정정공고를 지우고, 삭제를 막거나 외래 키 없이 공고를 가리키는
 * 행을 함께 정리하는지 본다. 원천 키 공고와 그 하위 행, 지난 이력은 남아야 한다.
 */
class DeleteMyHomeAnnouncementsMigrationTest {

    @Test
    void 원천_키가_아닌_공고와_그_정정공고만_지우고_참조를_정리한다() throws Exception {
        String database = "delete_myhome_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = connect("postgres"); Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + database);
            try {
                migration(database).target("20261210.02").load().migrate();
                try (Connection connection = connect(database); Statement seed = connection.createStatement()) {
                    seed(seed);
                }

                Flyway flyway = migration(database).target("20261218.01").load();
                assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
                flyway.validate();

                try (Connection connection = connect(database); Statement query = connection.createStatement()) {
                    // 1(마이홈)·2(1의 정정)·4(접두사 뒤가 공백뿐)는 지우고, 3(LH)·5(GH)·6(관리자)은 남긴다.
                    assertThat(rows(query, "SELECT id || '|' || source_announcement_identifier FROM announcements"
                            + " ORDER BY id")).containsExactly("3|LH:2026000123", "5|GH:801",
                            "6|ADMIN_ENTRY-ANNOUNCEMENT-a");
                    assertThat(rows(query, "SELECT announcement_id::text FROM announcement_attachments"))
                            .containsExactly("3");
                    assertThat(rows(query, "SELECT target_id FROM notification_subscriptions ORDER BY target_id"))
                            .containsExactly("3", "COMPLEX-1");
                    // 알림 관심 이벤트는 지난 기록이라 지운 공고의 것도 남는다.
                    assertThat(rows(query, "SELECT target_id FROM notification_interest_events ORDER BY target_id"))
                            .containsExactly("1", "3");
                }
            } finally {
                statement.execute("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
            }
        }
    }

    /**
     * 공고 1: 마이홈(숫자 식별자, LH 공고 ID 있음). 2: 1을 이전 공고로 가리키는 LH 정정공고. 3: LH, 4: 접두사 뒤가 공백뿐인 식별자,
     * 5: GH, 6: 관리자 등록. 1·3에 첨부와 공고 알림 구독, 관심 이벤트를 단다. 단지 구독은 공고와 무관하다.
     */
    private static void seed(Statement seed) throws SQLException {
        seed.execute("""
                INSERT INTO announcements (id, name, original_url, posted_date, provider,
                    source_announcement_identifier, status, view_count, release_status, admin_modified, lh_pan_id,
                    previous_announcement_id)
                VALUES (1, '공고 1', 'https://example.com/1', DATE '2026-09-01', 'LH', '21026', 'ORIGINAL', 0,
                        'UNCONFIRMED', false, '2026000100', NULL),
                    (2, '공고 2', 'https://example.com/2', DATE '2026-09-10', 'LH', 'LH:2026000200', 'CORRECTION', 0,
                        'UNCONFIRMED', false, '2026000200', 1),
                    (3, '공고 3', 'https://example.com/3', DATE '2026-11-01', 'LH', 'LH:2026000123', 'ORIGINAL', 0,
                        'UNCONFIRMED', false, '2026000123', NULL),
                    (4, '공고 4', 'https://example.com/4', DATE '2026-11-01', 'LH', 'LH: ', 'ORIGINAL', 0,
                        'UNCONFIRMED', false, NULL, NULL),
                    (5, '공고 5', 'https://example.com/5', DATE '2026-11-01', 'GH', 'GH:801', 'ORIGINAL', 0,
                        'UNCONFIRMED', false, NULL, NULL),
                    (6, '공고 6', 'https://example.com/6', DATE '2026-11-01', 'LH', 'ADMIN_ENTRY-ANNOUNCEMENT-a',
                        'ORIGINAL', 0, 'UNCONFIRMED', false, NULL, NULL)
                """);
        seed.execute("""
                INSERT INTO announcement_attachments (announcement_id, display_order, file_name, file_url, file_type)
                VALUES (1, 0, '공고문.pdf', 'https://example.com/1.pdf', 'ANNOUNCEMENT'),
                    (3, 0, '공고문.pdf', 'https://example.com/3.pdf', 'ANNOUNCEMENT')
                """);
        seed.execute("""
                INSERT INTO users (id, login_identifier, created_at, email)
                VALUES (1, 'myhome-migration', now(), 'fixture@example.invalid')
                """);
        seed.execute("""
                INSERT INTO notification_subscriptions (user_id, target_type, target_id, active, updated_at,
                    expires_at)
                VALUES (1, 'ANNOUNCEMENT', '1', true, now(), now() + interval '30 days'),
                    (1, 'ANNOUNCEMENT', '3', true, now(), now() + interval '30 days'),
                    (1, 'COMPLEX', 'COMPLEX-1', true, now(), now() + interval '30 days')
                """);
        seed.execute("""
                INSERT INTO notification_interest_events (event_id, session_id, event_type, source, target_type,
                    target_id, created_at, outcome)
                VALUES ('00000000-0000-4000-8000-000000000001', '00000000-0000-4000-8000-000000000002',
                        'CONFIRMED', 'ANNOUNCEMENT_DETAIL', 'ANNOUNCEMENT', '1', now(), 'UNKNOWN'),
                    ('00000000-0000-4000-8000-000000000003', '00000000-0000-4000-8000-000000000002',
                        'CONFIRMED', 'ANNOUNCEMENT_DETAIL', 'ANNOUNCEMENT', '3', now(), 'UNKNOWN')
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
