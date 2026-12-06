package com.toadzip.backend.ingest.lh.enrichment.repository;

import com.toadzip.backend.ingest.lh.enrichment.domain.LhAnnouncementEnrichmentFailure;
import com.toadzip.backend.ingest.failure.repository.IngestFailureRepository;
import java.util.List;

public interface LhAnnouncementEnrichmentFailureRepository
        extends IngestFailureRepository<LhAnnouncementEnrichmentFailure> {

    List<LhAnnouncementEnrichmentFailure> findAllBySourceAnnouncementIdentifier(String sourceAnnouncementIdentifier);
}
