package com.toadzip.backend.ingest.lh.enrichment.domain;

public enum LhHouseholdEnrichmentFailureReason {
    INVALID_SOURCE,
    COMPLEX_NOT_FOUND,
    AMBIGUOUS_COMPLEX,
    DUPLICATE_TARGET_COMPLEX,
    MANUAL_LINK_REVIEW_REQUIRED,
    TARGET_DECISION_REVIEW_REQUIRED
}
