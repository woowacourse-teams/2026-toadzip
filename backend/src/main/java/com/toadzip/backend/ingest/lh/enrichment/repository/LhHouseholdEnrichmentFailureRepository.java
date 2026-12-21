package com.toadzip.backend.ingest.lh.enrichment.repository;

import com.toadzip.backend.ingest.lh.enrichment.domain.LhHouseholdEnrichmentFailure;
import com.toadzip.backend.ingest.failure.repository.IngestFailureRepository;

public interface LhHouseholdEnrichmentFailureRepository
        extends IngestFailureRepository<LhHouseholdEnrichmentFailure> {
}
