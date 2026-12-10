package com.toadzip.backend.ingest.lh.collection.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ActiveProfiles("test")
class LhAnnouncementSupplyCollectionDropMigrationTest {

    private static final String SCHEMA = "lh_supply_collection_drop_migration_test";
    private static final String MIGRATION = "db/migration/V20261210_02__drop_lh_announcement_supply_collection.sql";

    @Autowired
    private DataSource dataSource;

    @Test
    void 공급_수집_데이터만_지우고_상세_수집_데이터는_남긴다() throws Exception {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
            statement.execute("CREATE SCHEMA " + SCHEMA);
            statement.execute("SET search_path TO " + SCHEMA);
            try {
                statement.execute("CREATE TABLE lh_announcement_query_sources "
                        + "(id bigint PRIMARY KEY, source varchar(50) NOT NULL)");
                statement.execute("CREATE TABLE lh_announcement_query_parameters "
                        + "(source_id bigint NOT NULL REFERENCES lh_announcement_query_sources(id))");
                statement.execute("CREATE TABLE lh_announcement_supply_rows "
                        + "(source_id bigint NOT NULL REFERENCES lh_announcement_query_sources(id))");
                statement.execute("CREATE TABLE pending_collection_targets (source varchar(50) NOT NULL)");
                statement.execute("CREATE TABLE lh_announcement_collection_links (source varchar(50) NOT NULL)");
                statement.execute("CREATE TABLE admin_comparison_sources (category varchar(50) NOT NULL)");
                statement.execute("CREATE TABLE verified_lh_supply_replacements (id bigint)");
                statement.execute("CREATE TABLE lh_announcement_supply_source (id bigint)");
                statement.execute("INSERT INTO lh_announcement_query_sources VALUES "
                        + "(1, 'LH_ANNOUNCEMENT_SUPPLY'), (2, 'LH_ANNOUNCEMENT_DETAIL')");
                statement.execute("INSERT INTO lh_announcement_query_parameters VALUES (1), (2)");
                statement.execute("INSERT INTO lh_announcement_supply_rows VALUES (1)");
                statement.execute("INSERT INTO admin_comparison_sources VALUES "
                        + "('LH_ANNOUNCEMENT_SUPPLY'), ('LH_ANNOUNCEMENT_DETAIL')");
                for (String table : List.of("pending_collection_targets", "lh_announcement_collection_links")) {
                    statement.execute("INSERT INTO " + table
                            + " VALUES ('LH_ANNOUNCEMENT_SUPPLY'), ('LH_ANNOUNCEMENT_DETAIL')");
                }

                ScriptUtils.executeSqlScript(connection, new ClassPathResource(MIGRATION));

                assertThat(values(statement, "SELECT source FROM lh_announcement_query_sources"))
                        .containsExactly("LH_ANNOUNCEMENT_DETAIL");
                assertThat(values(statement, "SELECT source_id::text FROM lh_announcement_query_parameters"))
                        .containsExactly("2");
                assertThat(values(statement, "SELECT source FROM pending_collection_targets"))
                        .containsExactly("LH_ANNOUNCEMENT_DETAIL");
                assertThat(values(statement, "SELECT source FROM lh_announcement_collection_links"))
                        .containsExactly("LH_ANNOUNCEMENT_DETAIL");
                assertThat(values(statement, "SELECT category FROM admin_comparison_sources"))
                        .containsExactly("LH_ANNOUNCEMENT_DETAIL");
                assertThat(values(statement, "SELECT tablename::text FROM pg_tables WHERE schemaname = '" + SCHEMA
                        + "' AND tablename IN ('lh_announcement_supply_rows', 'verified_lh_supply_replacements', "
                        + "'lh_announcement_supply_source')")).isEmpty();
            }
            finally {
                statement.execute("RESET search_path");
                statement.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
            }
        }
    }

    private List<String> values(Statement statement, String sql) throws SQLException {
        List<String> values = new ArrayList<>();
        try (var result = statement.executeQuery(sql)) {
            while (result.next()) {
                values.add(result.getString(1));
            }
        }
        return values;
    }
}
