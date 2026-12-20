package com.toadzip.backend.ingest.lh.collection;

import com.toadzip.backend.global.config.PostgresTestDatabases;
import com.toadzip.backend.global.config.TestClock;
import com.toadzip.backend.ingest.collection.history.domain.SourceCollectionRecord;
import com.toadzip.backend.ingest.collection.history.repository.SourceCollectionRecordRepository;
import com.toadzip.backend.ingest.collection.history.service.SourceCollectionRecordService;
import com.toadzip.backend.ingest.collection.repository.external.DataGoKrOpenApiClient;
import com.toadzip.backend.ingest.collection.service.CollectionServiceTestFixture;
import com.toadzip.backend.ingest.collection.service.ExternalDataRetryExecutor;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogEntry;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.repository.LhAnnouncementCatalogApiRepository;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.repository.LhAnnouncementCatalogEntryRepository;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.repository.LhAnnouncementCatalogPageParser;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.repository.LhAnnouncementCatalogWriteLock;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.service.LhAnnouncementCatalogCollector;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.service.LhAnnouncementCatalogStorageService;
import com.toadzip.backend.ingest.lh.collection.detail.domain.LhAnnouncementDetailRow;
import com.toadzip.backend.ingest.lh.collection.detail.repository.LhAnnouncementDetailRowRepository;
import com.toadzip.backend.ingest.lh.collection.detail.repository.LhDetailResponseParser;
import com.toadzip.backend.ingest.lh.collection.domain.LhAnnouncementQuerySource;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.domain.LhLeaseCatalogSource;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.repository.LhLeaseCatalogApiRepository;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.repository.LhLeaseCatalogPageParser;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.repository.LhLeaseCatalogSourceRepository;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.service.LhLeaseCatalogCollector;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.service.LhLeaseCatalogStorageService;
import com.toadzip.backend.ingest.lh.collection.repository.LhAnnouncementQueryApiRepository;
import com.toadzip.backend.ingest.lh.collection.repository.LhAnnouncementQuerySourceRepository;
import com.toadzip.backend.ingest.lh.collection.repository.external.LhAnnouncementCircuitBreaker;
import com.toadzip.backend.ingest.lh.collection.repository.external.LhResponseStatusValidator;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementQueryCollector;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementStorageService;
import com.toadzip.backend.writeownership.repository.WriteOwnershipRepository;
import com.toadzip.backend.writeownership.service.WriteOwnershipGuard;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.Map;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.MapPropertySource;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link LhStorageSchemaTest}가 함께 쓰는 빈 구성이다. LH 원천 저장 테스트를 운영 Flyway 스키마 하나에 모아 컨텍스트를 한 번만 띄운다.
 * {@code @Configuration}을 붙이면 {@code @SpringBootTest}의 컴포넌트 스캔에 잡히고, {@code @TestConfiguration}을 붙이면 Spring Boot가
 * 애플리케이션 설정을 더 찾아 슬라이스 범위가 넓어지므로 둘 다 붙이지 않는다.
 */
@EntityScan(basePackageClasses = {LhAnnouncementCatalogEntry.class, LhLeaseCatalogSource.class,
        LhAnnouncementQuerySource.class, LhAnnouncementDetailRow.class, SourceCollectionRecord.class})
@EnableJpaRepositories(basePackageClasses = {LhAnnouncementCatalogEntryRepository.class,
        LhLeaseCatalogSourceRepository.class, LhAnnouncementQuerySourceRepository.class,
        LhAnnouncementDetailRowRepository.class, SourceCollectionRecordRepository.class})
@Import({SourceCollectionRecordService.class, WriteOwnershipGuard.class, WriteOwnershipRepository.class,
        LhAnnouncementCircuitBreaker.class,
        LhAnnouncementCatalogCollector.class, LhAnnouncementCatalogStorageService.class,
        LhAnnouncementCatalogWriteLock.class, LhAnnouncementCatalogApiRepository.class,
        LhAnnouncementCatalogPageParser.class,
        LhLeaseCatalogCollector.class, LhLeaseCatalogStorageService.class, LhLeaseCatalogApiRepository.class,
        LhLeaseCatalogPageParser.class,
        LhAnnouncementQueryCollector.class, LhAnnouncementStorageService.class,
        LhAnnouncementQueryApiRepository.class, LhDetailResponseParser.class})
public class LhStorageSchemaTestConfiguration {

    /** 세 테스트가 한 스키마를 나눠 쓰므로, 다른 테스트가 남긴 원천도 수집 기록 외래키를 막지 않게 함께 지운다. */
    public static void clearSources(JdbcTemplate jdbc) {
        jdbc.update("DELETE FROM lh_announcement_detail_rows");
        jdbc.update("DELETE FROM lh_announcement_query_parameters");
        jdbc.update("DELETE FROM lh_announcement_query_sources");
        jdbc.update("DELETE FROM lh_announcement_catalog_entries");
        jdbc.update("DELETE FROM lh_lease_catalog_source_rows");
        jdbc.update("DELETE FROM lh_lease_catalog_source_bundles");
        jdbc.update("DELETE FROM source_collection_record_parameters");
        jdbc.update("DELETE FROM source_collection_records");
        jdbc.update("UPDATE ingest_execution_ownership SET owner_id = NULL, generation = 0 WHERE id = 1");
    }

    @Bean
    TestClock testClock() {
        return new TestClock();
    }

    @Bean
    MeterRegistry meterRegistry() {
        return new SimpleMeterRegistry();
    }

    @Bean
    ExternalDataRetryExecutor retryExecutor() {
        return CollectionServiceTestFixture.retryWithoutDelay();
    }

    @Bean
    ObjectMapper objectMapper() {
        return JsonMapper.builder().build();
    }

    @Bean
    JdbcClient jdbcClient(JdbcTemplate jdbc) {
        return JdbcClient.create(jdbc);
    }

    @Bean
    RestClient.Builder builder() {
        return RestClient.builder();
    }

    @Bean
    MockRestServiceServer http(RestClient.Builder builder) {
        return MockRestServiceServer.bindTo(builder).build();
    }

    // server를 받아 MockRestServiceServer가 builder에 먼저 연결된 뒤 클라이언트를 만든다.
    @Bean("lhAnnouncementOpenApiClient")
    DataGoKrOpenApiClient announcementClient(RestClient.Builder builder, MockRestServiceServer server,
            ObjectMapper mapper) {
        return client(builder, mapper);
    }

    @Bean("lhOpenApiClient")
    DataGoKrOpenApiClient leaseClient(RestClient.Builder builder, MockRestServiceServer server,
            ObjectMapper mapper) {
        return client(builder, mapper);
    }

    private static DataGoKrOpenApiClient client(RestClient.Builder builder, ObjectMapper mapper) {
        return new DataGoKrOpenApiClient(builder.build(), mapper, "https://example.com", "test-key",
                "LH", new LhResponseStatusValidator());
    }

    /** 엔티티와 운영 마이그레이션이 어긋나면 ddl-auto=validate로 기동이 실패하도록 Flyway를 적용한 새 데이터베이스에 연결한다. */
    static class SchemaInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

        @Override
        public void initialize(ConfigurableApplicationContext context) {
            String url = PostgresTestDatabases.migratedPrimaryUrl("lh_storage_");
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("lhStorageSchema",
                    Map.of("spring.datasource.url", url)));
        }
    }
}
