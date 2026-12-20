package com.toadzip.backend.global.config;

import java.util.Map;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

/** {@link MigratedSchemaIntegrationTest}의 컨텍스트가 운영 마이그레이션을 끝까지 적용한 새 데이터베이스에 연결하게 한다. */
public class MigratedDatabaseInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("migratedTestDatabase",
                Map.of("spring.datasource.url", PostgresTestDatabases.migratedPrimaryUrl("migrated_"))));
    }
}
