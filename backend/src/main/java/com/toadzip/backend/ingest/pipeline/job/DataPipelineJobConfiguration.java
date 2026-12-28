package com.toadzip.backend.ingest.pipeline.job;

import com.toadzip.backend.ingest.collection.domain.ExternalDataSource;
import com.toadzip.backend.ingest.floorplan.dto.FloorPlanCollectionReport;
import com.toadzip.backend.ingest.floorplan.service.FloorPlanRefinementService;
import com.toadzip.backend.ingest.kapt.dto.MaintenanceFeeCollectionReport;
import com.toadzip.backend.ingest.kapt.service.KaptComplexCollectionService;
import com.toadzip.backend.ingest.kapt.service.KaptMaintenanceFeeCollectionService;
import com.toadzip.backend.ingest.kapt.service.MaintenanceFeeRefinementService;
import com.toadzip.backend.ingest.lh.floorplan.service.LhAnnouncementPageCollectionService;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.service.LhAnnouncementCatalogCollectionService;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.dto.api.LhLeaseCatalogCollectionCommand;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.service.LhLeaseCatalogCollectionService;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementExternalCollectionService;
import com.toadzip.backend.ingest.lh.enrichment.service.LhHousingTypeHouseholdEnrichmentService;
import com.toadzip.backend.ingest.lh.refinement.service.LhAnnouncementRefinementService;
import com.toadzip.backend.ingest.lh.result.service.LhRecruitmentResultCollectionService;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineStep;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 서비스 호출 하나로 끝나는 단계의 job. 지원을 종료한 단계({@link DataPipelineStep#isRetired()})에는 job을 두지 않는다.
 * LH 공고 수집·정제는 {@link LhAnnouncementCollectionRefinementJob}이고, 게시판 기관 단계의 job은 기관 패키지의 조립 설정이 둔다.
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

    /** 이번에 새 페이지를 받지 못해도 저장된 원천으로 단지 평면도를 다시 만든다. 그 사이 바뀐 단지 연결이 반영된다. */
    @Bean
    DataPipelineJob floorPlanJob(
            LhAnnouncementPageCollectionService collection, FloorPlanRefinementService refinement
    ) {
        return DataPipelineJob.of(DataPipelineStep.COLLECT_REFINE_FLOOR_PLANS,
                () -> new FloorPlanCollectionReport(collection.collect(), refinement.refineAll()));
    }

    @Bean
    DataPipelineJob recruitmentResultJob(LhRecruitmentResultCollectionService collection) {
        return DataPipelineJob.of(DataPipelineStep.COLLECT_RECRUITMENT_RESULTS, collection::collect);
    }

    /** 이번에 새 관리비를 받지 못해도 저장된 원천으로 단지 관리비를 다시 만든다. 그 사이 등록·병합된 단지가 반영된다. */
    @Bean
    DataPipelineJob maintenanceFeeJob(KaptComplexCollectionService complexes,
            KaptMaintenanceFeeCollectionService fees, MaintenanceFeeRefinementService refinement) {
        return DataPipelineJob.of(DataPipelineStep.COLLECT_REFINE_MAINTENANCE_FEES,
                () -> new MaintenanceFeeCollectionReport(complexes.collect(), fees.collect(), refinement.refineAll()));
    }
}
