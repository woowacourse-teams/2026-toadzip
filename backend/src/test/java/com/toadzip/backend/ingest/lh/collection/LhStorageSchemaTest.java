package com.toadzip.backend.ingest.lh.collection;

import com.toadzip.backend.ingest.lh.collection.LhStorageSchemaTestConfiguration.SchemaInitializer;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

/**
 * LH 원천 저장 테스트가 운영 Flyway 스키마에서 엔티티를 검증(ddl-auto=validate)하는 컨텍스트 하나를 나눠 쓰게 한다. 엔티티로 만든 공용 스키마를
 * 쓰는 {@code JpaSliceTest}와 검증 대상이 달라 따로 둔다.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Inherited
@DataJpaTest(showSql = false, properties = "spring.jpa.hibernate.ddl-auto=validate")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
@ContextConfiguration(classes = LhStorageSchemaTestConfiguration.class, initializers = SchemaInitializer.class)
public @interface LhStorageSchemaTest {
}
