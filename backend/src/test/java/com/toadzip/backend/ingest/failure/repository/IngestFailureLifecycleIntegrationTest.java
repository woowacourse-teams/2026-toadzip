package com.toadzip.backend.ingest.failure.repository;

import static com.toadzip.backend.ingest.failure.domain.IngestFailureStatus.PENDING;
import static com.toadzip.backend.ingest.failure.domain.IngestFailureStatus.RESOLVED;
import static com.toadzip.backend.ingest.lh.enrichment.domain.LhHouseholdEnrichmentFailureReason.COMPLEX_NOT_FOUND;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.toadzip.backend.global.config.ClockConfig;
import com.toadzip.backend.ingest.collection.domain.ExternalDataSource;
import com.toadzip.backend.ingest.lh.enrichment.domain.LhHouseholdEnrichmentFailure;
import com.toadzip.backend.ingest.lh.enrichment.repository.LhHouseholdEnrichmentFailureRepository;
import com.toadzip.backend.ingest.lh.enrichment.repository.LhHouseholdEnrichmentFailureStore;
import com.toadzip.backend.ingest.failure.domain.ExternalDataCollectionFailure;
import com.toadzip.backend.ingest.failure.domain.ExternalDataFailureStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@DataJpaTest(showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({ExternalDataFailureStore.class, LhHouseholdEnrichmentFailureStore.class, ClockConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ActiveProfiles("test")
class IngestFailureLifecycleIntegrationTest {

    @Autowired
    private LhHouseholdEnrichmentFailureStore householdFailureStore;

    @Autowired
    private ExternalDataFailureStore externalFailureStore;

    @Autowired
    private ExternalDataCollectionFailureRepository externalFailureRepository;

    @Autowired
    private LhHouseholdEnrichmentFailureRepository householdFailureRepository;

    @BeforeEach
    void setUp() {
        externalFailureRepository.deleteAllInBatch();
        householdFailureRepository.deleteAllInBatch();
    }

    @Test
    void 외부_수집_실패도_반복과_재발을_한_이력으로_연결한다() {
        UUID firstExecutionId = UUID.randomUUID();
        UUID resolvedExecutionId = UUID.randomUUID();
        UUID recurredExecutionId = UUID.randomUUID();
        Instant firstOccurredAt = Instant.parse("2026-09-19T00:00:00Z");
        Instant secondOccurredAt = Instant.parse("2026-09-19T01:00:00Z");

        externalFailureStore.store(externalFailure(
                firstOccurredAt,
                "첫 실패"
        ), firstExecutionId);
        externalFailureStore.resolve(
                ExternalDataSource.MYHOME_COMPLEX,
                "page=1",
                Instant.parse("2026-09-19T00:30:00Z"),
                resolvedExecutionId
        );
        externalFailureStore.store(externalFailure(
                secondOccurredAt,
                "재발"
        ), recurredExecutionId);

        assertThat(externalFailureRepository.findAll()).singleElement().satisfies(failure -> {
            assertThat(failure.getStatus()).isEqualTo(ExternalDataFailureStatus.PENDING);
            assertThat(failure.getOccurredAt()).isEqualTo(firstOccurredAt);
            assertThat(failure.getLastOccurredAt()).isEqualTo(secondOccurredAt);
            assertThat(failure.getOccurrenceCount()).isEqualTo(2);
            assertThat(failure.getRecurrenceCount()).isOne();
            assertThat(failure.getFirstExecutionId()).isEqualTo(firstExecutionId);
            assertThat(failure.getLastExecutionId()).isEqualTo(recurredExecutionId);
            assertThat(failure.getResolvedExecutionId()).isEqualTo(resolvedExecutionId);
        });
    }

    @Test
    void 외부_수집의_현재_실패는_요청별_최신_상태로_판단한다() {
        ExternalDataCollectionFailure oldPending = externalFailure(
                Instant.parse("2026-09-19T00:00:00Z"),
                "과거 실패"
        );
        ExternalDataCollectionFailure latestResolved = externalFailure(
                Instant.parse("2026-09-19T01:00:00Z"),
                "최근 해결된 실패"
        );
        latestResolved.resolve(Instant.parse("2026-09-19T02:00:00Z"), null);
        externalFailureRepository.saveAllAndFlush(List.of(oldPending, latestResolved));

        assertThat(externalFailureRepository.findLatestPendingByRequest(PageRequest.of(0, 100)))
                .isEmpty();
    }

    @Test
    void 같은_실패의_반복_해결_재발과_실행_ID를_보존한다() {
        UUID firstExecutionId = UUID.randomUUID();
        UUID repeatedExecutionId = UUID.randomUUID();
        UUID resolvedExecutionId = UUID.randomUUID();
        UUID recurredExecutionId = UUID.randomUUID();

        householdFailureStore.reconcileAfterRun(List.of(
                householdFailure("source-key", "처음 실패", "2026-09-19T00:00:00Z")
        ), firstExecutionId);
        householdFailureStore.reconcileAfterRun(List.of(
                householdFailure("source-key", "같은 실패 반복", "2026-09-19T01:00:00Z")
        ), repeatedExecutionId);
        householdFailureStore.reconcileAfterRun(List.of(), resolvedExecutionId);
        householdFailureStore.reconcileAfterRun(List.of(
                householdFailure("source-key", "해결 후 재발", "2026-09-19T03:00:00Z")
        ), recurredExecutionId);

        assertThat(householdFailureRepository.findAll()).singleElement().satisfies(failure -> {
            assertThat(failure.getStatus()).isEqualTo(PENDING);
            assertThat(failure.getOccurredAt()).isEqualTo(Instant.parse("2026-09-19T00:00:00Z"));
            assertThat(failure.getLastOccurredAt()).isEqualTo(Instant.parse("2026-09-19T03:00:00Z"));
            assertThat(failure.getOccurrenceCount()).isEqualTo(3);
            assertThat(failure.getRecurrenceCount()).isOne();
            assertThat(failure.getLastResolvedAt()).isNotNull();
            assertThat(failure.getFirstExecutionId()).isEqualTo(firstExecutionId);
            assertThat(failure.getLastExecutionId()).isEqualTo(recurredExecutionId);
            assertThat(failure.getLastResolvedExecutionId()).isEqualTo(resolvedExecutionId);
            assertThat(failure.getDetail()).isEqualTo("해결 후 재발");
        });
    }

    @Test
    void 다시_실행하면_사라진_실패만_해결한다() {
        householdFailureStore.reconcileAfterRun(List.of(
                householdFailure("source-a", "실패", "2026-09-19T00:00:00Z"),
                householdFailure("source-b", "실패", "2026-09-19T00:00:00Z")
        ), null);

        householdFailureStore.reconcileAfterRun(List.of(householdFailure("source-b", "실패", "2026-09-19T00:00:00Z")),
                null);

        assertThat(householdFailureRepository.findAll())
                .extracting(LhHouseholdEnrichmentFailure::getSourceKey, LhHouseholdEnrichmentFailure::getStatus)
                .containsExactlyInAnyOrder(tuple("source-a", RESOLVED), tuple("source-b", PENDING));
    }

    @Test
    void 남은_실패는_미해결_목록으로_해결한_실패까지는_이력으로_조회한다() {
        UUID firstExecution = UUID.randomUUID();
        UUID resolvingExecution = UUID.randomUUID();
        householdFailureStore.reconcileAfterRun(List.of(
                householdFailure("source-a", "실패", "2026-09-19T00:00:00Z"),
                householdFailure("source-b", "실패", "2026-09-19T00:00:00Z")
        ), firstExecution);
        householdFailureStore.reconcileAfterRun(List.of(householdFailure("source-b", "다시 실패",
                "2026-09-19T01:00:00Z")), resolvingExecution);

        assertThat(householdFailureStore.pending(0, 20))
                .singleElement()
                .satisfies(failure -> {
                    assertThat(failure.getSourceKey()).isEqualTo("source-b");
                    assertThat(failure.getReason()).isEqualTo(COMPLEX_NOT_FOUND);
                    assertThat(failure.getDetail()).isEqualTo("다시 실패");
                    assertThat(failure.getOccurrenceCount()).isEqualTo(2);
                    assertThat(failure.getFirstExecutionId()).isEqualTo(firstExecution);
                    assertThat(failure.getLastExecutionId()).isEqualTo(resolvingExecution);
                });
        assertThat(householdFailureStore.history(0, 20))
                .extracting(LhHouseholdEnrichmentFailure::getSourceKey, LhHouseholdEnrichmentFailure::getStatus,
                        LhHouseholdEnrichmentFailure::getLastResolvedExecutionId)
                .containsExactly(
                        tuple("source-a", RESOLVED, resolvingExecution),
                        tuple("source-b", PENDING, null));
    }

    private LhHouseholdEnrichmentFailure householdFailure(String sourceKey, String detail, String occurredAt) {
        return LhHouseholdEnrichmentFailure.create(
                sourceKey, "서울", "국민임대", "단지", COMPLEX_NOT_FOUND, detail, Instant.parse(occurredAt)
        );
    }

    private ExternalDataCollectionFailure externalFailure(Instant occurredAt, String reason) {
        return ExternalDataCollectionFailure.create(
                ExternalDataSource.MYHOME_COMPLEX,
                "page=1",
                occurredAt,
                1,
                "IOException",
                reason
        );
    }
}
