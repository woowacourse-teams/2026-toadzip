package com.toadzip.backend.global.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.SQLException;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestContext;

/** 고정된 실행 순서에서는 리스너가 비우지 않아도 다른 테스트가 통과하므로, 비우는 조건을 여기서 직접 확인한다. */
@IntegrationTest
class CommittedRowCleanupListenerTest {

    private static final String PROBE_TABLE = "committed_row_cleanup_probe";

    private final CommittedRowCleanupListener listener = new CommittedRowCleanupListener();

    @Autowired
    private ApplicationContext context;

    @Autowired
    private DataSource primaryDataSource;

    @Autowired
    @Qualifier("shared")
    private DataSource sharedDataSource;

    @AfterEach
    void dropProbeTables() {
        new JdbcTemplate(primaryDataSource).execute("DROP TABLE IF EXISTS " + PROBE_TABLE);
        new JdbcTemplate(sharedDataSource).execute("DROP TABLE IF EXISTS " + PROBE_TABLE);
    }

    @Test
    void 공용_기본_DB에서는_커밋된_행을_비우고_쓰기_잠금_기준_행은_남긴다() throws SQLException {
        JdbcTemplate primary = commitProbeRow(primaryDataSource);

        listener.afterTestClass(testContextOf(context));

        assertThat(rowCount(primary, PROBE_TABLE)).isZero();
        assertThat(rowCount(primary, "lh_announcement_catalog_write_lock")).isOne();
    }

    @Test
    void 공용_기본_DB가_아닌_데이터베이스의_행은_비우지_않는다() throws SQLException {
        JdbcTemplate shared = commitProbeRow(sharedDataSource);

        try (StaticApplicationContext otherDatabaseContext = new StaticApplicationContext()) {
            otherDatabaseContext.getBeanFactory().registerSingleton("dataSource", sharedDataSource);
            otherDatabaseContext.refresh();

            listener.afterTestClass(testContextOf(otherDatabaseContext));
        }

        assertThat(rowCount(shared, PROBE_TABLE)).isOne();
    }

    private static JdbcTemplate commitProbeRow(DataSource dataSource) {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE TABLE " + PROBE_TABLE + " (id BIGINT PRIMARY KEY)");
        jdbc.update("INSERT INTO " + PROBE_TABLE + " VALUES (1)");
        return jdbc;
    }

    private static int rowCount(JdbcTemplate jdbc, String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private static TestContext testContextOf(ApplicationContext applicationContext) {
        TestContext testContext = mock(TestContext.class);
        when(testContext.hasApplicationContext()).thenReturn(true);
        when(testContext.getApplicationContext()).thenReturn(applicationContext);
        return testContext;
    }
}
