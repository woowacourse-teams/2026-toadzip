package com.toadzip.backend.global.config;

import com.toadzip.backend.announcement.repository.AnnouncementSearchRepository;
import com.toadzip.backend.announcement.supply.service.AnnouncementSupplies;
import com.toadzip.backend.housing.map.repository.MapClusteringAggregateQueryRepository;
import com.toadzip.backend.housing.repository.ComplexDetailQueryRepository;
import com.toadzip.backend.housing.repository.ComplexSummaryQueryRepository;
import com.toadzip.backend.housing.repository.HousingComplexFilterPredicateBuilder;
import com.toadzip.backend.ingest.collection.fixture.repository.CollectedSourceRows;
import com.toadzip.backend.ingest.failure.repository.ExternalDataFailureStore;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.repository.LhAnnouncementCatalogSourceReader;
import com.toadzip.backend.ingest.lh.collection.configuration.LhAnnouncementWindowProperties;
import com.toadzip.backend.ingest.lh.collection.detail.repository.LhAnnouncementDetailSourceReader;
import com.toadzip.backend.ingest.lh.collection.repository.LhAnnouncementCollectedAtReader;
import com.toadzip.backend.ingest.lh.collection.repository.LhAnnouncementCollectionProgressStore;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementCollectionCandidateResolver;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementCollectionPolicy;
import com.toadzip.backend.ingest.lh.enrichment.repository.LhHouseholdEnrichmentFailureStore;
import com.toadzip.backend.ingest.lh.quality.repository.LhAnnouncementQualityStore;
import com.toadzip.backend.ingest.lh.quality.service.LhAnnouncementQualityService;
import com.toadzip.backend.ingest.pipeline.service.DataPipelineExecutionStateService;
import com.toadzip.backend.ingest.refinement.repository.AnnouncementRefinementFailureStore;
import com.toadzip.backend.region.repository.CsvRegionCodeResolver;
import com.toadzip.backend.search.repository.InternalSearchRepository;
import com.toadzip.backend.seo.repository.SeoPageQueryRepository;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.ImportSelector;
import org.springframework.core.type.AnnotationMetadata;

/**
 * {@link JpaSliceTest}가 함께 쓰는 빈 구성이다. 테스트마다 구성이 다르면 Spring이 컨텍스트를 새로 띄우므로 슬라이스에 필요한 운영 빈을
 * 여기 한곳에 모은다. 새 슬라이스 테스트가 운영 빈을 더 필요로 하면 테스트 클래스가 아니라 여기에 추가한다.
 */
@TestConfiguration(proxyBeanMethods = false)
@EnableConfigurationProperties(LhAnnouncementWindowProperties.class)
@Import({
        JpaAuditingConfig.class,
        JacksonAutoConfiguration.class,
        AnnouncementSearchRepository.class,
        AnnouncementSupplies.class,
        MapClusteringAggregateQueryRepository.class,
        HousingComplexFilterPredicateBuilder.class,
        CsvRegionCodeResolver.class,
        ComplexDetailQueryRepository.class,
        ComplexSummaryQueryRepository.class,
        InternalSearchRepository.class,
        SeoPageQueryRepository.class,
        DataPipelineExecutionStateService.class,
        ExternalDataFailureStore.class,
        LhHouseholdEnrichmentFailureStore.class,
        AnnouncementRefinementFailureStore.class,
        CollectedSourceRows.class,
        LhAnnouncementDetailSourceReader.class,
        LhAnnouncementCatalogSourceReader.class,
        LhAnnouncementCollectedAtReader.class,
        LhAnnouncementCollectionProgressStore.class,
        LhAnnouncementCollectionCandidateResolver.class,
        LhAnnouncementCollectionPolicy.class,
        LhAnnouncementQualityStore.class,
        LhAnnouncementQualityService.class,
        JpaSliceTestConfiguration.PackagePrivateBeans.class
})
public class JpaSliceTestConfiguration {

    @Bean
    TestClock testClock() {
        return new TestClock();
    }

    /** 패키지 밖에서 클래스로 참조할 수 없는 운영 빈은 이름으로 가져온다. */
    static class PackagePrivateBeans implements ImportSelector {

        @Override
        public String[] selectImports(AnnotationMetadata importingClassMetadata) {
            return new String[] {
                    "com.toadzip.backend.housing.map.repository.MapClusteringAggregateSqlBuilder",
                    "com.toadzip.backend.housing.repository.ComplexSummarySqlBuilder"
            };
        }
    }
}
