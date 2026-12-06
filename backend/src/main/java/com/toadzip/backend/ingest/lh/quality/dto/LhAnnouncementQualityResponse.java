package com.toadzip.backend.ingest.lh.quality.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record LhAnnouncementQualityResponse(
        Instant observedAt,
        Connection connection,
        Coverage amounts,
        Schedule schedules,
        CollectionCoverage supplyCollection,
        CollectionCoverage detailCollection,
        long unlinkedLhLeaseCatalogCount,
        List<UnlinkedLhCandidate> unlinkedLhCandidates,
        long preservedSourceRequestCount,
        Map<String, Long> preservedReasons,
        List<HeldRequest> heldRequests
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

    public record HeldRequest(String requestDescription, String reason, Instant lastOccurredAt,
                              String proposedFingerprint) {
    }

    public record UnlinkedLhCandidate(String panId, String sourceKey, Instant changedAt) {
    }
}
