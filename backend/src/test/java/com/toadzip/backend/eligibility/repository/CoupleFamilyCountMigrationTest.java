package com.toadzip.backend.eligibility.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.global.config.PostgresTestDatabases;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** V20261227_01이 배우자를 빼고 1명으로 답한 부부의 가족 수만 비우고 그 회원만 다시 판정하는지 본다. */
class CoupleFamilyCountMigrationTest {
    private static final long COUPLE_COUNTED_ALONE = 1;
    private static final String UNKNOWN = "{\"state\": \"UNKNOWN\", \"value\": null}";

    @Test
    void 가족_수를_1명으로_답한_부부만_비우고_다시_판정한다() throws Exception {
        String database = "couple_family_count_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = connect("postgres"); Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + database);
            try {
                migration(database).target("20261222.01").load().migrate();
                JdbcClient jdbc = JdbcClient.create(
                        new DriverManagerDataSource(url(database), "toadzip_test", "toadzip_test"));
                member(jdbc, COUPLE_COUNTED_ALONE, "\"COUPLE_OR_ENGAGED\"", "PROVIDED", "1");
                member(jdbc, 2, "\"COUPLE_OR_ENGAGED\"", "PROVIDED", "2");
                member(jdbc, 3, "\"UNMARRIED\"", "PROVIDED", "1");
                member(jdbc, 4, "\"COUPLE_OR_ENGAGED\"", "UNKNOWN", "null");
                jdbc.sql("UPDATE comparison_profile_rechecks SET state = 'DONE', cursor_announcement_id = 9").update();
                List<String> others = profiles(jdbc, "user_id <> 1");

                Flyway flyway = migration(database).target("20261227.01").load();
                assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
                flyway.validate();

                assertThat(profiles(jdbc, "user_id = 1")).containsExactly(
                        "1|2|2026-12-20 00:00:00|{\"facts\": {\"BIRTH_DATE\": {\"state\": \"PROVIDED\", \"value\": \"1992-03-02\"},"
                                + " \"FAMILY_TYPE\": {\"state\": \"PROVIDED\", \"value\": \"COUPLE_OR_ENGAGED\"},"
                                + " \"REGISTERED_FAMILY_COUNT\": " + UNKNOWN + "}, \"familyDetailsState\": \"PROVIDED\"}");
                assertThat(profiles(jdbc, "user_id <> 1")).isEqualTo(others);
                assertThat(jdbc.sql("SELECT user_id || '|' || state || '|' || requested_version || '|' || cursor_announcement_id"
                        + " FROM comparison_profile_rechecks ORDER BY user_id").query(String.class).list())
                        .containsExactly("1|PENDING|2|0", "2|DONE|1|9", "3|DONE|1|9", "4|DONE|1|9");
            } finally {
                statement.execute("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
            }
        }
    }

    private static void member(JdbcClient jdbc, long id, String familyType, String countState, String count) {
        jdbc.sql("INSERT INTO users (id, login_identifier, created_at) VALUES (?, ?, now())")
                .params(id, "member-" + id).update();
        jdbc.sql("INSERT INTO basic_comparison_profiles (user_id, version, profile, updated_at)"
                        + " VALUES (?, 1, ?::jsonb, '2026-12-20 00:00:00+00')")
                .params(id, """
                        {"familyDetailsState": "PROVIDED", "facts": {
                            "BIRTH_DATE": {"state": "PROVIDED", "value": "1992-03-02"},
                            "FAMILY_TYPE": {"state": "PROVIDED", "value": %s},
                            "REGISTERED_FAMILY_COUNT": {"state": "%s", "value": %s}}}
                        """.formatted(familyType, countState, count)).update();
    }

    private static List<String> profiles(JdbcClient jdbc, String condition) {
        return jdbc.sql("SELECT user_id || '|' || version || '|' || (updated_at AT TIME ZONE 'UTC') || '|' || profile"
                + " FROM basic_comparison_profiles WHERE " + condition + " ORDER BY user_id").query(String.class).list();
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
