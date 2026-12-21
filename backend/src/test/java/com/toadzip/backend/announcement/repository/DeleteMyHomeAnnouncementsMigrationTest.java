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
                    // 삭제를 막는 외래 키와 외래 키 없는 참조: 지운 공고 1의 행만 지우고 공고 3의 행은 남긴다.
                    for (String table : List.of("supply_rows", "announcement_complexes", "favorite_announcements",
                            "user_notifications", "notification_outbox_events", "admin_announcement_imports",
                            "admin_supply_corrections", "admin_supply_reviews", "announcement_application_schedules",
                            "announcement_schedules")) {
                        assertThat(rows(query, "SELECT announcement_id::text FROM " + table))
                                .as(table).containsExactly("3");
                    }
                    assertThat(rows(query, "SELECT user_id || '|' || resolved_announcement_id"
                            + " FROM comparison_latest_results")).containsExactly("2|3");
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
     * 5: GH, 6: 관리자 등록. 1·3에 마이그레이션이 먼저 지우는 하위 행(공급 행과 그 공고 단지, 첨부, 일정, 즐겨찾기, 관리자 보정 기록,
     * 알림과 발송 대기, 공고 알림 구독)과 관심 이벤트를 하나씩 단다. 공고 3의 자격 판정 결과는 회원 1은 공고 1을, 회원 2는 공고 3을 최신
     * 공고로 가리킨다. 단지 구독은 공고와 무관하다.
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
                VALUES (1, 'myhome-migration', now(), 'fixture@example.invalid'),
                    (2, 'myhome-migration-2', now(), 'fixture2@example.invalid')
                """);
        for (int id : new int[] {1, 3}) {
            seedChildren(seed, id);
        }
        seed.execute("INSERT INTO comparison_notice_rechecks (announcement_id) VALUES (3) ON CONFLICT DO NOTHING");
        seed.execute("""
                INSERT INTO comparison_latest_results (user_id, announcement_id, resolved_announcement_id,
                    profile_version, notice_generation, availability, application_status, evaluator_version, status,
                    evaluated_at)
                VALUES (1, 3, 1, 0, 1, 'AVAILABLE', 'CLOSED', 'eligibility-2', 'NOT_EVALUATED', now()),
                    (2, 3, 3, 0, 1, 'AVAILABLE', 'CLOSED', 'eligibility-2', 'NOT_EVALUATED', now())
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

    /** 마이그레이션이 공고보다 먼저 지우는 하위 행을 공고마다 하나씩 단다. 행 번호는 공고 번호로 맞춘다. */
    private static void seedChildren(Statement seed, int id) throws SQLException {
        seed.execute(("""
                INSERT INTO announcement_complexes (id, announcement_id, source_complex_name) VALUES (%1$d, %1$d, '단지');
                INSERT INTO supply_rows (id, display_order, supply_category, announcement_id, housing_type_name,
                    announcement_complex_id) VALUES (%1$d, 0, 'NEW_SUPPLY', %1$d, '26A', %1$d);
                INSERT INTO favorite_announcements (id, created_at, announcement_id, user_id) VALUES (%1$d, now(), %1$d, 1);
                INSERT INTO notification_outbox_events (id, event_key, announcement_id, source_identifier, occurred_at,
                    status, next_attempt_at) VALUES (%1$d, 'ANNOUNCEMENT_CREATED:%1$d', %1$d, 'source', now(), 'COMPLETED',
                    now());
                INSERT INTO user_notifications (id, user_id, event_id, announcement_id, title, created_at, expires_at)
                VALUES (%1$d, 1, %1$d, %1$d, '새 공고', now(), now() + interval '30 days');
                INSERT INTO admin_announcement_imports (id, schema_version, original_url, json_hash, original_json,
                    registered_by, registered_at, announcement_id)
                VALUES (%1$d, '1', 'https://example.com/import/%1$d', 'hash%1$d', '{}', 'admin', now(), %1$d);
                INSERT INTO admin_data_changes (id, resource_type, resource_id, action, actor, occurred_at, before_value,
                    after_value) VALUES (%1$d, 'ANNOUNCEMENT', %1$d, 'UPDATE', 'admin', now(), '{}', '{}');
                INSERT INTO admin_supply_corrections (id, operation_id, announcement_id, request_hash, change_id,
                    applied_version) VALUES (%1$d, gen_random_uuid(), %1$d, 'hash', %1$d, 1);
                INSERT INTO admin_supply_reviews (id, announcement_id, target, outcome, checked_values, evidence, note,
                    source_url, actor) VALUES (%1$d, %1$d, 'SUPPLY', 'VERIFIED', '{}', '{}', '확인', 'https://example.com',
                    'admin');
                INSERT INTO announcement_application_schedules (id, announcement_id, state, start_date, end_date,
                    source_url) VALUES (%1$d, %1$d, 'CONFIRMED', DATE '2026-12-01', DATE '2026-12-05',
                    'https://example.com');
                INSERT INTO announcement_schedules (id, display_order, end_at, name, schedule_type, start_at,
                    announcement_id) VALUES (%1$d, 0, TIMESTAMP '2026-12-05 18:00', '접수', 'APPLICATION',
                    TIMESTAMP '2026-12-01 09:00', %1$d);
                """).formatted(id));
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
