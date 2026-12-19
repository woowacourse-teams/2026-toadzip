package com.toadzip.backend.ingest.lh.collection.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.MigrationSqlSection;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ActiveProfiles("test")
class LhAnnouncementLinkFailureMigrationTest {

    private static final String SCHEMA = "lh_link_failure_migration_test";
    private static final List<String> TABLES = List.of(
            "myhome_announcement_mapping_failures", "lh_announcement_enrichment_failures"
    );
    private static final String MIGRATION = "V20260917_01__add_lh_link_failure_reasons.sql";
    // 지원을 종료한 마이홈 공고 정제가 마지막까지 남기던 실패 사유. 그 테이블은 V20261219_04에서 지웠다.
    private static final List<String> MYHOME_ANNOUNCEMENT_REASONS = List.of(
            "LH_COLLECTION_REQUEST_UNSUPPORTED", "LH_COLLECTION_LINK_NOT_FOUND", "LH_COLLECTION_LINK_MISMATCH",
            "LH_SUPPLY_SOURCE_NOT_FOUND", "MISSING_REQUIRED_VALUE", "INVALID_VALUE", "CONFLICTING_SOURCE_VALUE",
            "PREVIOUS_ANNOUNCEMENT_NOT_FOUND", "CYCLIC_ANNOUNCEMENT_REVISION", "COMPLEX_NOT_FOUND",
            "AMBIGUOUS_COMPLEX", "HOUSING_TYPE_NOT_FOUND", "AMBIGUOUS_HOUSING_TYPE", "MANUAL_MATCH_REVIEW_REQUIRED"
    );

    @Autowired
    private DataSource dataSource;

    @Test
    void 기존_실패를_보존하며_새_사유를_허용하고_반복_적용해도_알수없는_사유는_거절한다() throws Exception {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE SCHEMA " + SCHEMA);
            statement.execute("SET search_path TO " + SCHEMA);
            try {
                for (String table : TABLES) {
                    statement.execute("CREATE TABLE " + table
                            + " (reason varchar(50) NOT NULL CHECK (reason IN ('INVALID_VALUE')))");
                    statement.execute("INSERT INTO " + table + " VALUES ('INVALID_VALUE')");
                }
                ScriptUtils.executeSqlScript(connection, MigrationSqlSection.resource(MIGRATION));
                ScriptUtils.executeSqlScript(connection, MigrationSqlSection.resource(MIGRATION));
                var manualMatchReasons = new ClassPathResource(
                        "db/migration/V20261019_03__manual_supply_match_review_reason.sql");
                ScriptUtils.executeSqlScript(connection, manualMatchReasons);
                ScriptUtils.executeSqlScript(connection, manualMatchReasons);
                var supplyLinkReasons = new ClassPathResource(
                        "db/migration/V20261024_04__lh_supply_link_review_reason.sql");
                ScriptUtils.executeSqlScript(connection, supplyLinkReasons);
                ScriptUtils.executeSqlScript(connection, supplyLinkReasons);
                assertLegacyFailure(statement, "myhome_announcement_mapping_failures");
                assertLegacyFailure(statement, "lh_announcement_enrichment_failures");
                for (String reason : MYHOME_ANNOUNCEMENT_REASONS) {
                    insertReason(connection, "myhome_announcement_mapping_failures", reason);
                }
                for (String table : TABLES) {
                    assertThatThrownBy(() -> insertReason(connection, table, "UNKNOWN_REASON"))
                            .isInstanceOf(SQLException.class);
                }
            }
            finally {
                statement.execute("ROLLBACK");
                statement.execute("RESET search_path");
                statement.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
            }
        }
    }

    private void assertLegacyFailure(Statement statement, String table) throws SQLException {
        try (var result = statement.executeQuery("SELECT reason FROM " + table)) {
            assertThat(result.next()).isTrue();
            assertThat(result.getString(1)).isEqualTo("INVALID_VALUE");
            assertThat(result.next()).isFalse();
        }
    }

    private void insertReason(Connection connection, String table, String reason) throws SQLException {
        try (var statement = connection.prepareStatement("INSERT INTO " + table + " VALUES (?)")) {
            statement.setString(1, reason);
            statement.executeUpdate();
        }
    }
}
