package com.toadzip.backend.ingest.pipeline.job;

import com.toadzip.backend.ingest.collection.board.service.BoardAnnouncementCollection;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.service.LhAnnouncementCatalogCollectionService;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.service.LhLeaseCatalogCollectionService;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementExternalCollectionService;
import com.toadzip.backend.ingest.lh.enrichment.service.LhHousingTypeHouseholdEnrichmentService;
import com.toadzip.backend.ingest.lh.refinement.service.LhAnnouncementRefinementService;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineStep;
import com.toadzip.backend.ingest.pipeline.repository.DataPipelineExecutionRepository;
import com.toadzip.backend.ingest.refinement.service.BoardAnnouncementRefinementService;
import com.toadzip.backend.ingest.refinement.service.BoardRefinementSource;
import com.toadzip.backend.ingest.sh.collection.domain.ShAnnouncementSource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** 스프링 없이 운영과 같은 job을 서비스(대개 목)로 만든다. 테스트가 넣지 않은 실행 단계는 부르면 실패하는 자리표시 job으로 채운다. */
public final class DataPipelineTestJobs {

    private static final DataPipelineJobConfiguration CONFIGURATION = new DataPipelineJobConfiguration();

    private DataPipelineTestJobs() {
    }

    public static List<DataPipelineJob> withPlaceholders(DataPipelineJob... given) {
        List<DataPipelineJob> jobs = new ArrayList<>(List.of(given));
        Set<DataPipelineStep> covered = jobs.stream().map(DataPipelineJob::step).collect(Collectors.toSet());
        Arrays.stream(DataPipelineStep.values())
                .filter(step -> !step.isRetired() && !covered.contains(step))
                .map(step -> DataPipelineJob.of(step, () -> {
                    throw new IllegalStateException("이 테스트에서 준비하지 않은 단계입니다: " + step);
                }))
                .forEach(jobs::add);
        return jobs;
    }

    public static DataPipelineJob lhLeaseCatalog(LhLeaseCatalogCollectionService service) {
        return CONFIGURATION.lhLeaseCatalogJob(service);
    }

    public static DataPipelineJob lhAnnouncementCatalog(LhAnnouncementCatalogCollectionService service) {
        return CONFIGURATION.lhAnnouncementCatalogJob(service);
    }

    public static DataPipelineJob lhAnnouncementDetail(LhAnnouncementExternalCollectionService service) {
        return CONFIGURATION.lhAnnouncementDetailJob(service);
    }

    public static DataPipelineJob lhHousingTypeHousehold(LhHousingTypeHouseholdEnrichmentService service) {
        return CONFIGURATION.lhHousingTypeHouseholdJob(service);
    }

    public static DataPipelineJob lhAnnouncementRefinement(LhAnnouncementRefinementService service) {
        return CONFIGURATION.lhAnnouncementRefinementJob(service);
    }

    public static DataPipelineJob lhAnnouncementCollectionRefinement(LhAnnouncementExternalCollectionService collection,
            LhAnnouncementRefinementService refinement, DataPipelineExecutionRepository executions) {
        return new LhAnnouncementCollectionRefinementJob(collection, refinement, executions);
    }

    public static DataPipelineJob shAnnouncement(BoardAnnouncementCollection collection,
            BoardRefinementSource<ShAnnouncementSource> source, BoardAnnouncementRefinementService refinement) {
        return new BoardAnnouncementJob<>(DataPipelineStep.COLLECT_REFINE_SH_ANNOUNCEMENTS, collection::collect, source,
                refinement);
    }
}
