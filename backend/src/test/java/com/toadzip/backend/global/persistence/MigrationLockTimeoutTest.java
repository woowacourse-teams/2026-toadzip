package com.toadzip.backend.global.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.global.config.PostgresTestDatabases;
import com.toadzip.backend.privacy.configuration.PrivacyMigrationConfiguration;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * 다른 세션이 테이블을 쥐고 있을 때 마이그레이션이 락을 계속 기다리지 않고 락 대기 제한으로 실패하는지 본다. 기다리는 DDL 뒤로는
 * 그 테이블의 조회까지 줄을 서므로, 오래 기다리면 서비스 조회가 함께 멈춘다. V20261208_01은 announcements를 가리키는 테이블을
 * 지우므로 announcements를 읽은 채 열려 있는 트랜잭션과 부딪친다. 개인정보 마이그레이션은 위치가 달라 따로 본다.
 */
class MigrationLockTimeoutTest {

    private static final String LOCK_NOT_AVAILABLE = "55P03";

    @Test
    void 다른_세션이_쥔_테이블을_바꾸는_마이그레이션은_락_대기_제한으로_실패하고_풀린_뒤에는_적용된다() throws Exception {
        String database = "migration_lock_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = connect("postgres"); Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + database);
            try {
                migration(database).target("20261207.01").load().migrate();

                try (Connection holder = connect(database); Statement held = holder.createStatement()) {
                    holder.setAutoCommit(false);
                    // 락 대기 제한이 없으면 마이그레이션이 끝없이 기다리므로, 쥔 쪽이 20초 뒤 스스로 끊겨 테스트가 멈추지 않게 한다.
                    held.execute("SET idle_in_transaction_session_timeout = '20s'");
                    held.executeQuery("SELECT count(*) FROM announcements").close();

                    Flyway blocked = migration(database).target("20261208.01").load();
                    assertThatThrownBy(blocked::migrate).isInstanceOf(FlywayException.class).rootCause()
                            .isInstanceOfSatisfying(PSQLException.class,
                                    cause -> assertThat(cause.getSQLState()).isEqualTo(LOCK_NOT_AVAILABLE));
                }

                assertThat(migration(database).target("20261208.01").load().migrate().migrationsExecuted)
                        .isEqualTo(1);
            } finally {
                statement.execute("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
            }
        }
    }

    @Test
    void 개인정보_마이그레이션도_다른_세션과_부딪치면_락_대기_제한으로_실패하고_풀린_뒤에는_적용된다() throws Exception {
        String database = "privacy_lock_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = connect("postgres"); Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + database);
            try {
                migration(database).load().migrate();

                try (Connection holder = connect(database); Statement held = holder.createStatement()) {
                    holder.setAutoCommit(false);
                    held.execute("SET idle_in_transaction_session_timeout = '20s'");
                    // 같은 이름의 테이블을 만들다 만 트랜잭션이 끝나기를 기다리는 것도 락 대기다.
                    held.execute("CREATE TABLE privacy_analytics_consents (id bigint)");

                    Flyway blocked = privacyMigration(database);
                    assertThatThrownBy(blocked::migrate).isInstanceOf(FlywayException.class).rootCause()
                            .isInstanceOfSatisfying(PSQLException.class,
                                    cause -> assertThat(cause.getSQLState()).isEqualTo(LOCK_NOT_AVAILABLE));
                    holder.rollback();
                }

                assertThat(privacyMigration(database).migrate().migrationsExecuted).isEqualTo(1);
            } finally {
                statement.execute("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
            }
        }
    }

    private Flyway privacyMigration(String database) {
        return new PrivacyMigrationConfiguration().privacyFlyway(
                new DriverManagerDataSource(url(database), "toadzip_test", "toadzip_test"));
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
