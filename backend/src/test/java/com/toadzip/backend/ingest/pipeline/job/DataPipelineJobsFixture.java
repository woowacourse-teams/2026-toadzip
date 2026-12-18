package com.toadzip.backend.ingest.pipeline.job;

import com.toadzip.backend.ingest.gh.collection.service.GhAnnouncementCollectionService;
import com.toadzip.backend.ingest.gh.refinement.service.GhAnnouncementRefiner;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.service.LhAnnouncementCatalogCollectionService;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.service.LhLeaseCatalogCollectionService;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementExternalCollectionService;
import com.toadzip.backend.ingest.lh.enrichment.service.LhHousingTypeHouseholdEnrichmentService;
import com.toadzip.backend.ingest.lh.refinement.service.LhAnnouncementRefinementService;
import com.toadzip.backend.ingest.pipeline.repository.DataPipelineExecutionRepository;
import com.toadzip.backend.ingest.refinement.service.BoardAnnouncementRefinementService;
import com.toadzip.backend.ingest.sh.collection.service.ShAnnouncementCollectionService;
import com.toadzip.backend.ingest.sh.refinement.service.ShAnnouncementRefiner;
import java.util.List;

/** 스프링 없이 운영과 같은 job 목록을 서비스(대개 목)로 조립한다. */
public final class DataPipelineJobsFixture {

    private DataPipelineJobsFixture() {
    }

    public static List<DataPipelineJob> jobs(
            LhLeaseCatalogCollectionService leaseCatalog, LhAnnouncementCatalogCollectionService announcementCatalog,
            LhAnnouncementExternalCollectionService lhCollection, LhHousingTypeHouseholdEnrichmentService enrichment,
            LhAnnouncementRefinementService lhRefinement, ShAnnouncementCollectionService shCollection,
            GhAnnouncementCollectionService ghCollection, ShAnnouncementRefiner shRefiner,
            GhAnnouncementRefiner ghRefiner, BoardAnnouncementRefinementService boardRefinement,
            DataPipelineExecutionRepository executions
    ) {
        var configuration = new DataPipelineJobConfiguration();
        return List.of(
                configuration.lhLeaseCatalogJob(leaseCatalog),
                configuration.lhAnnouncementCatalogJob(announcementCatalog),
                configuration.lhAnnouncementDetailJob(lhCollection),
                configuration.lhHousingTypeHouseholdJob(enrichment),
                configuration.lhAnnouncementRefinementJob(lhRefinement),
                configuration.shAnnouncementJob(shCollection, shRefiner, boardRefinement),
                configuration.ghAnnouncementJob(ghCollection, ghRefiner, boardRefinement),
                new LhAnnouncementCollectionRefinementJob(lhCollection, lhRefinement, executions)
        );
    }
}
