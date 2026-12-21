package com.toadzip.backend.ingest.failure.repository;

import static com.toadzip.backend.ingest.lh.enrichment.domain.LhHouseholdEnrichmentFailureReason.INVALID_SOURCE;
import static com.toadzip.backend.ingest.failure.domain.IngestFailureStatus.PENDING;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.toadzip.backend.ingest.lh.enrichment.domain.LhHouseholdEnrichmentFailure;
import com.toadzip.backend.ingest.lh.enrichment.repository.LhHouseholdEnrichmentFailureRepository;
import com.toadzip.backend.ingest.lh.enrichment.repository.LhHouseholdEnrichmentFailureStore;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class IngestFailureStoreQueryScopeTest {

    private static final Instant OCCURRED_AT = Instant.parse("2026-09-19T00:00:00Z");
    private static final Clock CLOCK = Clock.fixed(OCCURRED_AT, ZoneOffset.UTC);

    @Test
    void LH_세대수_실패_조정은_현재_실패와_이번_실행의_원천만_조회한다() {
        LhHouseholdEnrichmentFailureRepository repository = mock(
                LhHouseholdEnrichmentFailureRepository.class
        );
        when(repository.findAllByStatus(PENDING)).thenReturn(List.of());
        when(repository.findAllBySourceKeyIn(anyCollection())).thenReturn(List.of());
        var store = new LhHouseholdEnrichmentFailureStore(repository, CLOCK);

        store.reconcileAfterRun(List.of(LhHouseholdEnrichmentFailure.create(
                "source-key", "서울", "국민임대", "단지", INVALID_SOURCE, "실패", OCCURRED_AT
        )), null);

        verify(repository).findAllByStatus(PENDING);
        verify(repository).findAllBySourceKeyIn(List.of("source-key"));
        verify(repository, never()).findAll();
    }
}
