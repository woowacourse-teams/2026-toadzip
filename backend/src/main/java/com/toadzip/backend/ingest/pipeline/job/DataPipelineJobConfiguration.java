package com.toadzip.backend.ingest.pipeline.job;

import com.toadzip.backend.ingest.collection.domain.ExternalDataSource;
import com.toadzip.backend.ingest.gh.collection.service.GhAnnouncementCollectionService;
import com.toadzip.backend.ingest.gh.refinement.service.GhAnnouncementRefiner;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.service.LhAnnouncementCatalogCollectionService;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.dto.api.LhLeaseCatalogCollectionCommand;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.service.LhLeaseCatalogCollectionService;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementExternalCollectionService;
import com.toadzip.backend.ingest.lh.enrichment.service.LhHousingTypeHouseholdEnrichmentService;
import com.toadzip.backend.ingest.lh.refinement.service.LhAnnouncementRefinementService;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineStep;
import com.toadzip.backend.ingest.refinement.service.BoardAnnouncementRefinementService;
import com.toadzip.backend.ingest.sh.collection.service.ShAnnouncementCollectionService;
import com.toadzip.backend.ingest.sh.refinement.service.ShAnnouncementRefiner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 서비스 호출 하나로 끝나는 단계와 게시판 기관 단계의 job. 지원을 종료한 단계({@link DataPipelineStep#isRetired()})에는 job을 두지 않는다.
 * LH 공고 수집·정제는 {@link LhAnnouncementCollectionRefinementJob}이다.
 */
@Configuration(proxyBeanMethods = false)
class DataPipelineJobConfiguration {

    @Bean
    DataPipelineJob lhLeaseCatalogJob(LhLeaseCatalogCollectionService service) {
        return DataPipelineJob.of(DataPipelineStep.COLLECT_LH_LEASE_CATALOG,
                () -> service.collect(new LhLeaseCatalogCollectionCommand(9_999, 1)));
    }

    @Bean
    DataPipelineJob lhAnnouncementCatalogJob(LhAnnouncementCatalogCollectionService service) {
        return DataPipelineJob.of(DataPipelineStep.COLLECT_LH_ANNOUNCEMENT_CATALOG, service::collect);
    }

    @Bean
    DataPipelineJob lhAnnouncementDetailJob(LhAnnouncementExternalCollectionService service) {
        return DataPipelineJob.of(DataPipelineStep.COLLECT_LH_ANNOUNCEMENT_DETAILS,
                () -> service.collect(ExternalDataSource.LH_ANNOUNCEMENT_DETAIL));
    }

    @Bean
    DataPipelineJob lhHousingTypeHouseholdJob(LhHousingTypeHouseholdEnrichmentService service) {
        return DataPipelineJob.of(DataPipelineStep.ENRICH_LH_HOUSING_TYPE_HOUSEHOLDS, service::enrichAll);
    }

    @Bean
    DataPipelineJob lhAnnouncementRefinementJob(LhAnnouncementRefinementService service) {
        return DataPipelineJob.of(DataPipelineStep.MAP_LH_ANNOUNCEMENTS, service::refineAll);
    }

    @Bean
    DataPipelineJob shAnnouncementJob(ShAnnouncementCollectionService collection, ShAnnouncementRefiner refiner,
            BoardAnnouncementRefinementService refinement) {
        return new BoardAnnouncementJob<>(DataPipelineStep.COLLECT_REFINE_SH_ANNOUNCEMENTS, collection::collect,
                refiner::source, refinement);
    }

    @Bean
    DataPipelineJob ghAnnouncementJob(GhAnnouncementCollectionService collection, GhAnnouncementRefiner refiner,
            BoardAnnouncementRefinementService refinement) {
        return new BoardAnnouncementJob<>(DataPipelineStep.COLLECT_REFINE_GH_ANNOUNCEMENTS, collection::collect,
                refiner::source, refinement);
    }
}
