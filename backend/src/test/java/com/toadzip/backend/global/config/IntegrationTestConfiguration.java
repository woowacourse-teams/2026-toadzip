package com.toadzip.backend.global.config;

import com.toadzip.backend.correction.publication.service.PdfPublicationFixture;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

/**
 * {@link IntegrationTest}가 함께 쓰는 빈 구성이다. 테스트마다 Clock 빈이나 가져오는 빈이 다르면 컨텍스트를 새로 띄우므로, 시각은
 * {@link TestClock}으로 정하고 테스트가 쓰는 fixture 빈은 여기서 가져온다.
 */
@TestConfiguration(proxyBeanMethods = false)
@Import(PdfPublicationFixture.class)
public class IntegrationTestConfiguration {

    @Bean
    @Primary
    TestClock testClock() {
        return new TestClock();
    }
}
