package com.toadzip.backend.global.config;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;

/**
 * JPA가 만드는 스키마에 없는 JDBC 전용 테이블·함수를 쓰는 통합 테스트가 운영 Flyway 스키마로 띄운 컨텍스트 하나를 나눠 쓰게 한다.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Inherited
@IntegrationTest
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true"
})
@ContextConfiguration(initializers = MigratedDatabaseInitializer.class)
public @interface MigratedSchemaIntegrationTest {
}
