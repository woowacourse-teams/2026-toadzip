package com.toadzip.backend.ingest.failure.repository;

import static com.toadzip.backend.ingest.failure.domain.IngestFailureStatus.PENDING;
import static com.toadzip.backend.ingest.failure.domain.IngestFailureStatus.RESOLVED;
import static com.toadzip.backend.ingest.myhome.mapping.domain.MyHomeAnnouncementMappingFailureReason.COMPLEX_NOT_FOUND;
import static com.toadzip.backend.ingest.myhome.mapping.domain.MyHomeComplexMappingFailureReason.GEOCODING_ERROR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.toadzip.backend.global.config.ClockConfig;
import com.toadzip.backend.ingest.collection.domain.ExternalDataSource;
import com.toadzip.backend.ingest.lh.enrichment.repository.LhHouseholdEnrichmentFailureRepository;
import com.toadzip.backend.ingest.failure.domain.ExternalDataCollectionFailure;
import com.toadzip.backend.ingest.failure.domain.ExternalDataFailureStatus;
import com.toadzip.backend.ingest.myhome.mapping.domain.MyHomeAnnouncementMappingFailure;
import com.toadzip.backend.ingest.myhome.mapping.domain.MyHomeComplexMappingFailure;
import com.toadzip.backend.ingest.myhome.mapping.repository.MyHomeAnnouncementMappingFailureRepository;
import com.toadzip.backend.ingest.myhome.mapping.repository.MyHomeAnnouncementMappingFailureStore;
import com.toadzip.backend.ingest.myhome.mapping.repository.MyHomeComplexMappingFailureRepository;
import com.toadzip.backend.ingest.myhome.mapping.repository.MyHomeComplexMappingFailureStore;
import com.toadzip.backend.ingest.myhome.mapping.dto.MyHomeComplexMappingFailureResponse;
import com.toadzip.backend.ingest.myhome.mapping.service.MyHomeComplexMappingService;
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
@Import({ExternalDataFailureStore.class, MyHomeAnnouncementMappingFailureStore.class,
        MyHomeComplexMappingFailureStore.class, MyHomeComplexMappingService.class, ClockConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@ActiveProfiles("test")
class IngestFailureLifecycleIntegrationTest {

    @Autowired
    private MyHomeAnnouncementMappingFailureStore announcementStore;

    @Autowired
    private MyHomeAnnouncementMappingFailureRepository announcementRepository;

    @Autowired
    private MyHomeComplexMappingFailureStore complexStore;

    @Autowired
    private MyHomeComplexMappingFailureRepository complexRepository;

    @Autowired
    private MyHomeComplexMappingService complexFailureQuery;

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
        announcementRepository.deleteAllInBatch();
        complexRepository.deleteAllInBatch();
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
    void 같은_공고_정제_실패의_반복_해결_재발과_실행_ID를_보존한다() {
        UUID firstExecutionId = UUID.randomUUID();
        UUID repeatedExecutionId = UUID.randomUUID();
        UUID resolvedExecutionId = UUID.randomUUID();
        UUID recurredExecutionId = UUID.randomUUID();

        announcementStore.reconcileAfterRun(List.of(
                announcementFailure("처음 실패", "2026-09-19T00:00:00Z")
        ), firstExecutionId);
        announcementStore.reconcileAfterRun(List.of(
                announcementFailure("같은 실패 반복", "2026-09-19T01:00:00Z")
        ), repeatedExecutionId);
        announcementStore.reconcileAfterRun(List.of(), resolvedExecutionId);
        announcementStore.reconcileAfterRun(List.of(
                announcementFailure("해결 후 재발", "2026-09-19T03:00:00Z")
        ), recurredExecutionId);

        assertThat(announcementRepository.findAll()).singleElement().satisfies(failure -> {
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
    void 단지_재정제는_사라진_실패만_해결한다() {
        complexStore.reconcileAfterRun(List.of(
                complexFailure("source-a", "complex-a"),
                complexFailure("source-b", "complex-b")
        ), null);

        complexStore.reconcileAfterRun(List.of(complexFailure("source-b", "complex-b")), null);

        assertThat(complexRepository.findAll().stream()
                .filter(failure -> failure.getSourceComplexIdentifier().equals("complex-a")).toList())
                .singleElement()
                .extracting(MyHomeComplexMappingFailure::getStatus)
                .isEqualTo(RESOLVED);
        assertThat(complexRepository.findAll().stream()
                .filter(failure -> failure.getSourceComplexIdentifier().equals("complex-b")).toList())
                .singleElement()
                .extracting(MyHomeComplexMappingFailure::getStatus)
                .isEqualTo(PENDING);
    }

    @Test
    void 지원을_종료한_단지_정제의_남은_실패는_미해결_목록과_이력으로_그대로_조회한다() {
        UUID firstExecution = UUID.randomUUID();
        UUID resolvingExecution = UUID.randomUUID();
        complexStore.reconcileAfterRun(List.of(
                complexFailure("source-a", "complex-a"),
                complexFailure("source-b", "complex-b")
        ), firstExecution);
        complexStore.reconcileAfterRun(List.of(complexFailure("source-b", "complex-b")), resolvingExecution);

        assertThat(complexFailureQuery.findFailures(0, 20))
                .singleElement()
                .satisfies(failure -> {
                    assertThat(failure.sourceKey()).isEqualTo("source-b");
                    assertThat(failure.sourceComplexIdentifier()).isEqualTo("complex-b");
                    assertThat(failure.reason()).isEqualTo(GEOCODING_ERROR);
                    assertThat(failure.detail()).isEqualTo("좌표 실패");
                    assertThat(failure.status()).isEqualTo(PENDING);
                    assertThat(failure.occurrenceCount()).isEqualTo(2);
                    assertThat(failure.firstExecutionId()).isEqualTo(firstExecution);
                    assertThat(failure.lastExecutionId()).isEqualTo(resolvingExecution);
                });
        assertThat(complexFailureQuery.findFailureHistory(0, 20))
                .extracting(MyHomeComplexMappingFailureResponse::sourceComplexIdentifier,
                        MyHomeComplexMappingFailureResponse::status,
                        MyHomeComplexMappingFailureResponse::lastResolvedExecutionId)
                .containsExactlyInAnyOrder(
                        tuple("complex-a", RESOLVED, resolvingExecution),
                        tuple("complex-b", PENDING, null));
    }

    private MyHomeAnnouncementMappingFailure announcementFailure(
            String detail,
            String occurredAt
    ) {
        return MyHomeAnnouncementMappingFailure.create(
                "source-key",
                "announcement-id",
                1,
                COMPLEX_NOT_FOUND,
                detail,
                Instant.parse(occurredAt)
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

    private MyHomeComplexMappingFailure complexFailure(
            String sourceKey,
            String sourceComplexIdentifier
    ) {
        return MyHomeComplexMappingFailure.create(
                sourceKey,
                sourceComplexIdentifier,
                GEOCODING_ERROR,
                "좌표 실패",
                Instant.parse("2026-09-19T00:00:00Z")
        );
    }

}
