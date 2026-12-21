package com.toadzip.backend.global.config;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.test.context.TestPropertySource;

/**
 * 새 공고 알림 생성·자동 실행·자동 공개를 켠 서버로 검증하는 통합 테스트가 컨텍스트 하나를 나눠 쓰게 한다. 이 기능들은 기동할 때 설정을 읽고,
 * 꺼진 기본값을 검증하는 테스트가 따로 있어 {@link IntegrationTest}의 기본값으로 올리지 않는다.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Inherited
@IntegrationTest
@TestPropertySource(properties = {
        "app.notification.publisher-enabled=true",
        "app.notification.activation-at=2026-01-01T00:00:00Z",
        "announcement.auto-run.enabled=true",
        "announcement.pdf-publication.mode=APPLY",
        "ingest.auto-collection.interval=PT1H"
})
public @interface AutomationEnabledIntegrationTest {
}
