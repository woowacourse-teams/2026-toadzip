package com.toadzip.backend.ingest.lh.quality.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record LhAnnouncementQualityResponse(
        Instant observedAt,
        Connection connection,
        Coverage amounts,
        Schedule schedules,
        CollectionCoverage detailCollection,
        long unlinkedLhLeaseCatalogCount,
        List<UnlinkedLhCandidate> unlinkedLhCandidates
) {

    public record Coverage(long total, long fulfilled) {
    }

    public record Connection(long total, long complexLinked, long housingTypeLinked,
                             Map<String, Long> unlinkedReasons) {
    }

    public record Schedule(long total, long reviewed, long withApplicationSchedule) {
    }

    public record CollectionCoverage(long totalRequests, long collectedRequests, Instant latestCollectedAt) {
    }

    public record UnlinkedLhCandidate(String panId, String sourceKey, Instant changedAt) {
    }
}
