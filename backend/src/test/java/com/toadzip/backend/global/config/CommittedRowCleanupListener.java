package com.toadzip.backend.global.config;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.TestExecutionListener;

/**
 * 공용 테스트 데이터베이스는 컨텍스트가 바뀌어도 그대로라, 한 테스트 클래스가 커밋한 행이 다음 클래스의 조회 결과에 섞인다. 클래스가 끝날 때
 * 행이 남은 테이블을 비워, 실행 순서가 달라져도 모든 클래스가 빈 데이터베이스에서 시작하게 한다. 자동 롤백 테스트는 남긴 행이 없어 확인만 하고
 * 지나간다.
 */
public class CommittedRowCleanupListener implements TestExecutionListener {

    private static final String TRUNCATE_TABLES_WITH_ROWS = """
            DO $$
            DECLARE
                item record;
                has_rows boolean;
                targets text := '';
            BEGIN
                -- 쓰기 잠금 행은 테스트 데이터가 아니라 CollectedSourceRows가 컨텍스트 기동 때 한 번 넣는 기준 행이라 남긴다.
                FOR item IN SELECT tablename FROM pg_tables WHERE schemaname = current_schema()
                        AND tablename <> 'lh_announcement_catalog_write_lock' LOOP
                    EXECUTE format('SELECT EXISTS (SELECT 1 FROM %I)', item.tablename) INTO has_rows;
                    IF has_rows THEN
                        targets := targets || format('%I, ', item.tablename);
                    END IF;
                END LOOP;
                IF targets <> '' THEN
                    EXECUTE 'TRUNCATE ' || rtrim(targets, ', ') || ' CASCADE';
                END IF;
            END $$;
            """;

    @Override
    public void afterTestClass(TestContext testContext) throws SQLException {
        // 컨텍스트가 없는 테스트에서 getApplicationContext()를 부르면 컨텍스트를 새로 띄운다.
        if (!testContext.hasApplicationContext()) {
            return;
        }
        DataSource dataSource = testContext.getApplicationContext().getBeanProvider(DataSource.class).getIfUnique();
        if (dataSource == null) {
            return;
        }
        try (Connection connection = dataSource.getConnection()) {
            // 마이그레이션을 적용한 전용 데이터베이스나 전용 스키마는 그 테스트끼리만 쓰고 기준 데이터가 들어 있어 비우지 않는다.
            if (!PostgresTestDatabases.isSharedPrimary(connection.getMetaData().getURL())) {
                return;
            }
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                // 끝나지 않은 트랜잭션이 테이블을 잡고 있으면 전체 실행이 멈추는 대신 이 클래스의 실패로 드러나게 한다.
                statement.execute("SET LOCAL lock_timeout = '10s'");
                statement.execute(TRUNCATE_TABLES_WITH_ROWS);
            }
            connection.commit();
        }
    }
}
