package com.toadzip.backend.housing.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
 * V20261221_02이 주소·공급유형·단지명이 같은 휴지통 밖 단지를 가장 작은 단지 ID로 합치고(세대수 합, 주택형 합집합, 기록 이전, 별칭),
 * 이름이 달라도 목록에 적힌 SH 조각은 목록의 앞 단지로 합치고,
 * 관리자가 고친 단지가 섞였거나 단지 공통 값이 다르거나 LH 세대수 결정이 둘인 묶음에서는 멈추며, 합친 뒤에는 같은 주소·공급유형·단지명의 단지를 더 만들 수 없는지 본다.
 */
class SplitComplexMergeMigrationTest {

    @Test
    void 주소와_공급유형과_단지명이_같은_단지를_합치고_같은_단지를_다시_만들_수_없게_한다() throws Exception {
        String database = "split_complexes_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = connect("postgres"); Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + database);
            try {
                migration(database).target("20261221.01").load().migrate();
                // 운영 DB처럼 개인정보 전용 마이그레이션이 만든 고지 기록 테이블이 이미 있는 상태에서 합친다.
                migration(database).table("privacy_flyway_schema_history").locations("classpath:db/privacy")
                        .baselineOnMigrate(true).baselineVersion("0").load().migrate();
                try (Connection connection = connect(database); Statement seed = connection.createStatement()) {
                    seed(seed);
                    // 관리자가 고친 조각이 있으면 어느 값을 남길지 정할 수 없어 멈추고 아무것도 바꾸지 않는다.
                    seed.execute("UPDATE housing_complexes SET admin_modified = TRUE WHERE id = 11");
                    assertThatThrownBy(() -> migration(database).target("20261221.02").load().migrate())
                            .hasStackTraceContaining("자동으로 합칠 수 없습니다. 대표 단지 ID: 10");
                    assertThat(rows(seed, "SELECT count(*) FROM housing_complexes")).containsExactly("10");
                    seed.execute("UPDATE housing_complexes SET admin_modified = FALSE WHERE id = 11");
                    // 조각끼리 단지 공통 값(주차대수)이 다르면 같은 단지인지 알 수 없어 멈춘다.
                    seed.execute("UPDATE housing_complexes SET parking_space_count = 5 WHERE id = 11");
                    assertThatThrownBy(() -> migration(database).target("20261221.02").load().migrate())
                            .hasStackTraceContaining("자동으로 합칠 수 없습니다. 대표 단지 ID: 10");
                    assertThat(rows(seed, "SELECT count(*) FROM housing_complexes")).containsExactly("10");
                    seed.execute("UPDATE housing_complexes SET parking_space_count = NULL WHERE id = 11");
                    // 조각마다 LH 세대수 결정이 있으면 어느 결정을 남길지 정할 수 없어 멈춘다.
                    seed.execute("""
                            INSERT INTO lh_household_target_decisions (id, housing_complex_id, decision, sources_fingerprint,
                                target_fingerprint, reason, actor, updated_at)
                            VALUES (2, 10, 'SKIP', 'sources', 'target', '세대수 미확인', 'operator', CURRENT_TIMESTAMP)
                            """);
                    assertThatThrownBy(() -> migration(database).target("20261221.02").load().migrate())
                            .hasStackTraceContaining("자동으로 합칠 수 없습니다. 대표 단지 ID: 10");
                    assertThat(rows(seed, "SELECT count(*) FROM housing_complexes")).containsExactly("10");
                    seed.execute("DELETE FROM lh_household_target_decisions WHERE id = 2");
                    // 목록의 대표(41)가 이름이 같은 다른 단지와도 묶이면 어디로 합칠지 알 수 없어 멈춘다.
                    seed.execute(complex(42, "리마크빌 구의", "PUBLIC_RENTAL", "서울특별시 광진구 자양로18길 22", 3));
                    assertThatThrownBy(() -> migration(database).target("20261221.02").load().migrate())
                            .hasStackTraceContaining("한 단지가 합칠 묶음 둘에 들어 있습니다. 단지 ID: 41");
                    assertThat(rows(seed, "SELECT count(*) FROM housing_complexes")).containsExactly("11");
                    seed.execute("DELETE FROM housing_complexes WHERE id = 42");
                }

                Flyway flyway = migration(database).target("20261221.02").load();
                assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
                flyway.validate();

                try (Connection connection = connect(database); Statement query = connection.createStatement()) {
                    // 조각 10·11은 10 하나가 되고 세대수는 합이다. 이름이 다른 단지(20), 공급유형이 다른 단지(21), 휴지통 단지(22),
                    // 주소가 다른 단지(23)는 그대로다. 이름이 다른 40·41은 목록에 있어 41 하나가 되고, 목록에 있어도 주소가 다른
                    // 50·51은 그대로다.
                    assertThat(rows(query, """
                            SELECT id || '|' || name || '|' || supply_type || '|' || total_household_count || '|'
                                || deposit_min || '~' || deposit_max || '|' || version
                            FROM housing_complexes ORDER BY id
                            """)).containsExactly(
                            "10|양산사송 A-8블록|HAPPY_HOUSING|150|20000000~44000000|1",
                            "20|양산사송 A-8블록 주거복지동|HAPPY_HOUSING|30|1~1|0",
                            "21|양산사송 A-8블록|NATIONAL_RENTAL|403|1~1|0",
                            "22|양산사송 A-8블록|HAPPY_HOUSING|7|1~1|0",
                            "23|양산사송 A-8블록|HAPPY_HOUSING|9|1~1|0",
                            "41|리마크빌 구의|PUBLIC_RENTAL|85|33300000~103250000|1",
                            "50|스타팰리스 이수(동작구 사당동 1008-1)|PUBLIC_RENTAL|41|1~1|0",
                            "51|스타팰리스 이수|PUBLIC_RENTAL|23|1~1|0");
                    // 목록으로 합친 단지는 목록의 앞 단지(41)가 대표이고 주차대수가 달라도 대표의 값을 남긴다.
                    assertThat(rows(query, """
                            SELECT 'parking ' || parking_space_count FROM housing_complexes WHERE id = 41
                            UNION ALL SELECT 'type ' || id || '>' || housing_complex_id FROM housing_types
                                WHERE id IN (401, 411)
                            """)).containsExactlyInAnyOrder("parking 100", "type 401>41", "type 411>41");
                    // 주택형은 이름·전용면적·공급면적 합집합이다. 겹친 26형은 세대수가 큰 조각(11)의 행(112)을 남기고,
                    // 겹친 36형은 공급행이 가리키는 작은 조각의 행(103)을 남긴다. 휴지통 주택형(105)은 지우지 않는다.
                    assertThat(rows(query, """
                            SELECT id || '|' || name || '|' || basic_deposit || '|' || admin_deleted
                            FROM housing_types WHERE housing_complex_id = 10 ORDER BY id
                            """)).containsExactly("101|44|44000000|false", "103|36|36000000|false", "105|26|1|true",
                            "111|21|20000000|false", "112|26|26500000|false");
                    assertThat(rows(query, "SELECT housing_type_id::text FROM supply_rows")).containsExactly("103");
                    // 단지를 가리키던 기록은 대표로 옮기고, 같은 사용자의 관심 단지·알림 구독은 하나만 남는다.
                    assertThat(rows(query, """
                            SELECT 'link ' || source_complex_identifier || '>' || housing_complex_id FROM myhome_complex_links
                            UNION ALL SELECT 'announcement ' || id || '>' || housing_complex_id FROM announcement_complexes
                            UNION ALL SELECT 'favorite ' || user_id || '>' || housing_complex_id FROM favorite_housing_complexes
                            UNION ALL SELECT 'subscription ' || user_id || '>' || target_id || ' ' || active
                                FROM notification_subscriptions
                            UNION ALL SELECT 'alias ' || id || '>' || housing_complex_id FROM housing_complex_aliases
                            """)).containsExactlyInAnyOrder("alias 5>10", "alias 11>10", "alias 40>41", "announcement 301>10", "favorite 1>10",
                            "favorite 2>10", "link 100:HAPPY_HOUSING>10", "link 200:HAPPY_HOUSING>10", "subscription 1>10 true",
                            "subscription 2>10 true", "subscription 2>20 true");
                    // 사용자 1은 남긴 구독(조각 11)의 고지를 남기고, 사용자 2의 고지도 대표로 옮겨 구독과 계속 이어진다.
                    assertThat(rows(query, """
                            SELECT subscription.user_id || '>' || subscription.target_id || ' ' || notice.notice_version
                            FROM notification_subscriptions subscription
                            JOIN privacy_notification_notices notice USING (user_id, target_type, target_id)
                            """)).containsExactlyInAnyOrder("1>10 notice-11", "2>10 notice-11");
                    assertThat(rows(query, "SELECT count(*) FROM privacy_notification_notices")).containsExactly("2");
                    // 단지를 지울 때 함께 지워지거나 비워지는 기록(검증 기록, 비교 연결, LH 세대수 결정·연결)과 외래 키 없는 등록 대상도
                    // 대표로 옮긴다. 대표와 조각에 같은 비교 연결이 있으면 대표의 연결(401)을 남긴다.
                    assertThat(rows(query, """
                            SELECT 'review ' || id || '>' || housing_complex_id FROM housing_complex_reviews
                            UNION ALL SELECT 'comparison ' || id || '>' || housing_complex_id FROM complex_comparison_links
                            UNION ALL SELECT 'decision ' || id || '>' || housing_complex_id FROM lh_household_target_decisions
                            UNION ALL SELECT 'household ' || id || '>' || housing_complex_id FROM lh_household_complex_links
                            UNION ALL SELECT 'registration ' || source_complex_identifier || '>' || housing_complex_id
                                FROM initial_registration_targets
                            """)).containsExactlyInAnyOrder("review 1>10", "comparison 401>10", "comparison 403>10", "decision 1>10",
                            "household 1>10", "registration 200>10");
                    // 합치기 전 상태는 변경 이력에 남는다.
                    assertThat(rows(query, """
                            SELECT resource_id || '|' || actor || '|' || jsonb_array_length(before_value::jsonb -> 'complexes')
                                || '|' || (before_value::jsonb -> 'complexes' -> 1 ->> 'total_household_count')
                                || '|' || jsonb_array_length(before_value::jsonb -> 'complexes' -> 1 -> 'housingTypes')
                                || '|' || (after_value::jsonb ->> 'total_household_count')
                            FROM admin_data_changes WHERE action = 'MERGE_SPLIT_COMPLEXES' ORDER BY resource_id
                            """)).containsExactly("10|migration:V20261221_02|2|92|3|150", "41|migration:V20261221_02|2|7|1|85");
                    // 휴지통 밖에 띄어쓰기만 다른 같은 단지는 만들 수 없고, 휴지통 단지를 같은 값으로 복구할 수도 없다.
                    assertThatThrownBy(() -> query.execute(complex(30, "양산사송  A-8블록", "HAPPY_HOUSING",
                            "경상남도 양산시 동면 사송로183", 1)))
                            .hasMessageContaining("uk_housing_complexes_place_supply_name");
                    assertThatThrownBy(() -> query.execute("UPDATE housing_complexes SET admin_deleted = FALSE WHERE id = 22"))
                            .hasMessageContaining("uk_housing_complexes_place_supply_name");
                    query.execute(complex(31, "양산사송 A-8블록 증축", "HAPPY_HOUSING", "경상남도 양산시 동면 사송로 183", 1));
                }
            } finally {
                statement.execute("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
            }
        }
    }

    /**
     * 10(58세대)·11(92세대): 같은 단지의 조각(주소 띄어쓰기만 다름). 20: 이름이 다름. 21: 공급유형이 다름. 22: 휴지통. 23: 주소가 다름.
     * 사용자 1은 두 조각을 모두 관심 단지·알림 구독(10은 꺼짐, 11은 켜짐)으로, 사용자 2는 11만 가진다. 고지 기록은 구독마다 있고
     * 사용자 1의 조각 10 고지가 더 늦다. 그 밖의 단지 기록은 모두 조각 11을 가리킨다. 40·41·50·51은 이름이 다른 SH 단지다.
     */
    private static void seed(Statement seed) throws SQLException {
        seed.execute(complex(10, "양산사송 A-8블록", "HAPPY_HOUSING", "경상남도 양산시 동면 사송로 183", 58));
        seed.execute(complex(11, "양산사송 A-8블록", "HAPPY_HOUSING", "경상남도 양산시 동면  사송로 183", 92));
        seed.execute(complex(20, "양산사송 A-8블록 주거복지동", "HAPPY_HOUSING", "경상남도 양산시 동면 사송로 183", 30));
        seed.execute(complex(21, "양산사송 A-8블록", "NATIONAL_RENTAL", "경상남도 양산시 동면 사송로 183", 403));
        seed.execute(complex(22, "양산사송 A-8블록", "HAPPY_HOUSING", "경상남도 양산시 동면 사송로 183", 7));
        seed.execute("UPDATE housing_complexes SET admin_deleted = TRUE WHERE id = 22");
        seed.execute(complex(23, "양산사송 A-8블록", "HAPPY_HOUSING", "경상남도 양산시 동면 사송로 185", 9));
        // 마이홈 단지번호가 목록에 있는 SH 조각. 40·41은 같은 주소이고 지번이 붙지 않은 41이 목록의 앞 단지다. 50·51은 주소가 다르다.
        seed.execute(complex(40, "리마크빌 구의(광진구 구의동 683)", "PUBLIC_RENTAL", "서울특별시 광진구 자양로18길 22", 78));
        seed.execute(complex(41, "리마크빌 구의", "PUBLIC_RENTAL", "서울특별시 광진구 자양로18길 22", 7));
        seed.execute(complex(50, "스타팰리스 이수(동작구 사당동 1008-1)", "PUBLIC_RENTAL", "서울특별시 동작구 동작대로 1", 41));
        seed.execute(complex(51, "스타팰리스 이수", "PUBLIC_RENTAL", "서울특별시 동작구 동작대로 3", 23));
        seed.execute("""
                UPDATE housing_complexes complex
                SET source_complex_identifier = source.identifier, parking_space_count = source.parking
                FROM (VALUES (40, '31833107:PUBLIC_RENTAL_5Y', 78), (41, '31833106:PUBLIC_RENTAL_5Y', 100),
                    (50, '31846361:PUBLIC_RENTAL_5Y', 100), (51, '31846360:PUBLIC_RENTAL_5Y', 100)) source (id, identifier, parking)
                WHERE complex.id = source.id
                """);
        seed.execute("""
                INSERT INTO housing_types (id, housing_complex_id, name, exclusive_area, supply_area, basic_deposit,
                    basic_monthly_rent, admin_deleted, rental_condition_collected_at, rental_condition_source)
                VALUES (401, 40, '39', 39.48, 55.1, 103250000, 456000, FALSE, CURRENT_TIMESTAMP, 'MYHOME'),
                    (411, 41, '19', 19.66, 30.04, 33300000, 147000, FALSE, CURRENT_TIMESTAMP, 'MYHOME')
                """);
        seed.execute("""
                INSERT INTO housing_types (id, housing_complex_id, name, exclusive_area, supply_area, basic_deposit,
                    basic_monthly_rent, admin_deleted, rental_condition_collected_at, rental_condition_source)
                SELECT type.*, CURRENT_TIMESTAMP, 'MYHOME' FROM (
                    VALUES (101, 10, '44', 44.45, 60.1, 44000000, 200000, FALSE),
                    (102, 10, '26', 26.52, 41.2, 26000000, 100000, FALSE),
                    (103, 10, '36', 36.74, 57.4, 36000000, 150000, FALSE),
                    (105, 10, '26', 26.52, 41.2, 1, 1, TRUE),
                    (111, 11, '21', 21.82, 30.5, 20000000, 90000, FALSE),
                    (112, 11, '26', 26.52, 41.2, 26500000, 110000, FALSE),
                    (113, 11, '36', 36.74, 57.4, 36500000, 160000, FALSE)
                ) type
                """);
        seed.execute("""
                INSERT INTO myhome_complex_links (source_complex_identifier, housing_complex_id)
                VALUES ('100:HAPPY_HOUSING', 10), ('200:HAPPY_HOUSING', 11)
                """);
        seed.execute("""
                INSERT INTO users (id, created_at, login_identifier)
                VALUES (1, CURRENT_TIMESTAMP, 'user-1'), (2, CURRENT_TIMESTAMP, 'user-2')
                """);
        seed.execute("""
                INSERT INTO favorite_housing_complexes (user_id, housing_complex_id, created_at)
                VALUES (1, 10, CURRENT_TIMESTAMP), (1, 11, CURRENT_TIMESTAMP), (2, 11, CURRENT_TIMESTAMP)
                """);
        seed.execute("""
                INSERT INTO notification_subscriptions (user_id, target_type, target_id, active, updated_at, expires_at)
                VALUES (1, 'COMPLEX', '10', FALSE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP + INTERVAL '1 day'),
                    (1, 'COMPLEX', '11', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP + INTERVAL '1 day'),
                    (2, 'COMPLEX', '11', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP + INTERVAL '1 day'),
                    (2, 'COMPLEX', '20', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP + INTERVAL '1 day')
                """);
        seed.execute("""
                INSERT INTO privacy_notification_notices (user_id, target_type, target_id, notice_version, requested_at,
                    expires_at, purge_after)
                SELECT notice.user_id, 'COMPLEX', notice.target_id, 'notice-' || notice.target_id,
                    CURRENT_TIMESTAMP + notice.requested_after, CURRENT_TIMESTAMP + INTERVAL '1 year',
                    CURRENT_TIMESTAMP + INTERVAL '2 years'
                FROM (VALUES (1, '10', INTERVAL '1 hour'), (1, '11', INTERVAL '0'), (2, '11', INTERVAL '0'))
                    notice (user_id, target_id, requested_after)
                """);
        seed.execute("INSERT INTO housing_complex_aliases (id, housing_complex_id) VALUES (5, 11)");
        seed.execute("""
                INSERT INTO housing_complex_reviews (id, housing_complex_id, outcome, checked_values, evidence_note, actor,
                    reviewed_at)
                VALUES (1, 11, 'VERIFIED', '{"name": "양산사송 A-8블록"}', '현장 확인', 'operator', CURRENT_TIMESTAMP)
                """);
        seed.execute("""
                INSERT INTO complex_comparison_links (id, housing_complex_id, category, source_key, evidence_note, actor,
                    linked_at)
                VALUES (401, 10, 'LH_LEASE_CATALOG', 'same', '같은 원천', 'operator', CURRENT_TIMESTAMP),
                    (402, 11, 'LH_LEASE_CATALOG', 'same', '같은 원천', 'operator', CURRENT_TIMESTAMP),
                    (403, 11, 'MYHOME_COMPLEX', 'other', '조각의 원천', 'operator', CURRENT_TIMESTAMP)
                """);
        seed.execute("""
                INSERT INTO lh_household_target_decisions (id, housing_complex_id, decision, sources_fingerprint,
                    target_fingerprint, reason, actor, updated_at)
                VALUES (1, 11, 'SKIP', 'sources', 'target', '세대수 미확인', 'operator', CURRENT_TIMESTAMP)
                """);
        seed.execute("""
                INSERT INTO lh_household_complex_links (id, source_key, housing_complex_id, source_fingerprint,
                    target_fingerprint, reason, actor, updated_at)
                VALUES (1, 'lh:1', 11, 'source', 'target', '같은 단지', 'operator', CURRENT_TIMESTAMP)
                """);
        seed.execute("""
                INSERT INTO initial_registration_targets (source_complex_identifier, status, detail, housing_complex_id,
                    checked_at)
                VALUES ('200', 'EXISTING', '이미 있는 단지', 11, CURRENT_TIMESTAMP)
                """);
        seed.execute("""
                INSERT INTO announcements (id, name, original_url, posted_date, provider, source_announcement_identifier,
                    followed_source_key, status, view_count, lifecycle_state)
                VALUES (1, '공고 1', 'https://example.com/1', DATE '2026-12-01', 'LH', 'LH:1', 'LH:1', 'ORIGINAL', 0,
                    'UNCONFIRMED')
                """);
        seed.execute("""
                INSERT INTO announcement_complexes (id, announcement_id, source_complex_name, housing_complex_id,
                    link_method, linked_by, linked_at)
                VALUES (301, 1, '양산사송 A-8블록', 11, 'ADMIN', 'operator', CURRENT_TIMESTAMP)
                """);
        seed.execute("""
                INSERT INTO supply_rows (id, announcement_id, announcement_complex_id, display_order, housing_type_name,
                    supply_category, housing_type_id)
                VALUES (1, 1, 301, 0, '36', 'NEW_SUPPLY', 103)
                """);
    }

    private static String complex(long id, String name, String supplyType, String roadAddress, int householdCount) {
        return """
                INSERT INTO housing_complexes (id, name, source_complex_identifier, city_county_district_code, latitude,
                    legal_dong_code, longitude, province_code, road_address, provider, supply_type, total_household_count,
                    deposit_min, deposit_max)
                VALUES (%d, '%s', 'source:%d', '48330', 35.3, '4833031024', 129, '48', '%s', 'LH', '%s', %d, 1, 1)
                """.formatted(id, name, id, roadAddress, supplyType, householdCount);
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
