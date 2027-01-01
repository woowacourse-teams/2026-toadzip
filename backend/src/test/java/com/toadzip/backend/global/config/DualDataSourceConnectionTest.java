package com.toadzip.backend.global.config;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

@IntegrationTest
class DualDataSourceConnectionTest {

    @Autowired
    private DataSource primaryDataSource;

    @Autowired
    @Qualifier("shared")
    private DataSource sharedDataSource;

    @Test
    void 기본_DB와_공유_DB에_각각_연결한다() throws SQLException {
        try (Connection primaryConnection = primaryDataSource.getConnection();
                Connection sharedConnection = sharedDataSource.getConnection()) {
            assertAll(
                    () -> assertNotSame(primaryDataSource, sharedDataSource),
                    () -> assertEquals(PostgresTestDatabases.primaryUrl("toadzip_test"),
                            primaryConnection.getMetaData().getURL()),
                    () -> assertEquals("PostgreSQL", primaryConnection.getMetaData().getDatabaseProductName()),
                    () -> assertEquals("toadzip_test", primaryConnection.getCatalog()),
                    () -> assertEquals(PostgresTestDatabases.sharedUrl(), sharedConnection.getMetaData().getURL()),
                    () -> assertEquals("PostgreSQL", sharedConnection.getMetaData().getDatabaseProductName()),
                    () -> assertEquals("toadzip_shared_test", sharedConnection.getCatalog())
            );
        }
    }

    /**
     * 앱 서버가 연결을 닫지 못하고 죽으면 DB에는 세션과 락이 남아 그 테이블을 바꾸는 마이그레이션을 막는다. DB가 응답 없는 상대를
     * 확인해 끊고, 트랜잭션을 연 채 멈춘 세션도 정리하도록 풀의 모든 연결에 세션 설정을 건다.
     */
    @Test
    void 두_풀의_연결은_죽은_앱_서버의_세션을_DB가_정리하도록_설정된다() throws SQLException {
        for (DataSource dataSource : List.of(primaryDataSource, sharedDataSource)) {
            try (Connection connection = dataSource.getConnection()) {
                assertAll(
                        () -> assertEquals("5min", setting(connection, "idle_in_transaction_session_timeout")),
                        () -> assertEquals("60", setting(connection, "tcp_keepalives_idle")),
                        () -> assertEquals("10", setting(connection, "tcp_keepalives_interval")),
                        () -> assertEquals("3", setting(connection, "tcp_keepalives_count"))
                );
            }
        }
    }

    private static String setting(Connection connection, String name) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("SHOW " + name)) {
            result.next();
            return result.getString(1);
        }
    }
}
