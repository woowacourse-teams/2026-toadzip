package com.toadzip.backend.ingest.pipeline.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.toadzip.backend.ingest.collection.domain.ExternalDataSource;
import com.toadzip.backend.ingest.collection.dto.ExternalDataCollectionReport;
import com.toadzip.backend.ingest.domain.IngestStepReport;
import com.toadzip.backend.ingest.lh.enrichment.dto.LhHousingTypeHouseholdEnrichmentReport;
import com.toadzip.backend.ingest.lh.enrichment.service.LhHousingTypeHouseholdEnrichmentService;
import com.toadzip.backend.ingest.gh.collection.service.GhAnnouncementCollectionService;
import com.toadzip.backend.ingest.gh.refinement.service.GhAnnouncementRefiner;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.service.LhAnnouncementCatalogCollectionService;
import com.toadzip.backend.ingest.lh.collection.leasecatalog.service.LhLeaseCatalogCollectionService;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementExternalCollectionService;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementSharedRequestCollector;
import com.toadzip.backend.ingest.lh.refinement.dto.LhAnnouncementRefinementReport;
import com.toadzip.backend.ingest.lh.refinement.service.LhAnnouncementRefinementService;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineFailureCause;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineStep;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineType;
import com.toadzip.backend.writeownership.repository.WriteOwnershipLock.Lease;
import com.toadzip.backend.ingest.pipeline.repository.DataPipelineExecutionRepository;
import com.toadzip.backend.writeownership.exception.WriteOwnershipLostException;
import com.toadzip.backend.ingest.sh.collection.service.ShAnnouncementCollectionService;
import com.toadzip.backend.ingest.sh.refinement.service.ShAnnouncementRefiner;
import com.toadzip.backend.ingest.refinement.service.BoardAnnouncementRefinementService;
import com.toadzip.backend.ingest.refinement.dto.BoardRefinementReport;
import com.toadzip.backend.ingest.pipeline.job.DataPipelineJobsFixture;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class DataPipelineRunnerTest {

    @Mock
    private LhLeaseCatalogCollectionService lhLeaseCatalogCollectionService;

    @Mock
    private LhAnnouncementCatalogCollectionService lhAnnouncementCatalogCollectionService;

    @Mock
    private LhAnnouncementExternalCollectionService collectionService;

    @Mock
    private LhHousingTypeHouseholdEnrichmentService householdEnrichmentService;

    @Mock
    private LhAnnouncementRefinementService lhAnnouncementRefinementService;

    @Mock
    private DataPipelineExecutionStateService executionStateService;

    private final UUID executionId = UUID.randomUUID();

    private DataPipelineRunner runner;

    private final ShAnnouncementCollectionService shAnnouncementCollectionService =
            mock(ShAnnouncementCollectionService.class);
    private final GhAnnouncementCollectionService ghAnnouncementCollectionService =
            mock(GhAnnouncementCollectionService.class);
    private final BoardAnnouncementRefinementService boardRefinementService =
            mock(BoardAnnouncementRefinementService.class);

    private DataPipelineStepResultAdapter resultAdapter;
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();

    @BeforeEach
    void setUp() {
        lenient().when(lhAnnouncementCatalogCollectionService.collect())
                .thenReturn(collectionReport("lh-announcement-catalog"));
        resultAdapter = new DataPipelineStepResultAdapter(JsonMapper.builder().build());
        runner = new DataPipelineRunner(
                new DataPipelineStepExecutor(DataPipelineJobsFixture.jobs(
                        lhLeaseCatalogCollectionService,
                        lhAnnouncementCatalogCollectionService,
                        collectionService,
                        householdEnrichmentService,
                        lhAnnouncementRefinementService,
                        shAnnouncementCollectionService,
                        ghAnnouncementCollectionService,
                        mock(ShAnnouncementRefiner.class),
                        mock(GhAnnouncementRefiner.class),
                        boardRefinementService,
                        mock(DataPipelineExecutionRepository.class)
                ), resultAdapter),
                executionStateService,
                meterRegistry
        );
    }

    @Test
    void 완료된_공고_수집_단계별_시간을_기록한다() {
        givenSuccessfulAnnouncementCollectionReports();

        runner.run(DataPipelineType.ANNOUNCEMENT_COLLECTION, executionId);

        for (DataPipelineStep step : DataPipelineType.ANNOUNCEMENT_COLLECTION.steps()) {
            assertThat(meterRegistry.find("ingest.pipeline.step")
                    .tags("step", step.name(), "result", "completed").timer()).isNotNull();
        }
    }

    @Test
    void 성공한_단계의_실행_보고서를_완료_이력으로_전달한다() {
        ExternalDataCollectionReport report = collectionReport("lh-announcement-catalog-result");
        when(lhAnnouncementCatalogCollectionService.collect()).thenReturn(report);
        when(collectionService.collect(ExternalDataSource.LH_ANNOUNCEMENT_DETAIL))
                .thenReturn(collectionReport("lh-announcement-detail"));

        runner.run(DataPipelineType.ANNOUNCEMENT_COLLECTION, executionId);

        verify(executionStateService).completeStep(
                executionId,
                DataPipelineStep.COLLECT_LH_ANNOUNCEMENT_CATALOG,
                resultAdapter.adapt(report).serverResponse()
        );
    }

    @Test
    void 공고_수집_단계를_의존_순서대로_실행한다() {
        List<IngestStepReport> reports = givenSuccessfulAnnouncementCollectionReports();

        runner.run(DataPipelineType.ANNOUNCEMENT_COLLECTION, executionId);

        assertThat(completedSteps()).containsExactly(
                completed(DataPipelineStep.COLLECT_LH_ANNOUNCEMENT_CATALOG, reports.get(0)),
                completed(DataPipelineStep.COLLECT_LH_ANNOUNCEMENT_DETAILS, reports.get(1))
        );
        verify(collectionService, never()).collect(ExternalDataSource.LH_ANNOUNCEMENT_SUPPLY);
    }

    @Test
    void 공고_정제_단계를_의존_순서대로_실행한다() {
        List<IngestStepReport> reports = givenSuccessfulAnnouncementRefinementReports();

        runner.run(DataPipelineType.ANNOUNCEMENT_REFINEMENT, executionId);

        assertThat(completedSteps()).containsExactly(
                completed(DataPipelineStep.MAP_LH_ANNOUNCEMENTS, reports.get(0))
        );
    }

    @Test
    void LH_공고_정제에_실패한_공고가_있으면_부분_실패로_기록한다() {
        LhAnnouncementRefinementReport partialFailure = lhRefinementReport(Map.of(), 2);
        when(lhAnnouncementRefinementService.refineAll()).thenReturn(partialFailure);

        assertThatThrownBy(() -> runner.run(DataPipelineType.ANNOUNCEMENT_REFINEMENT, executionId))
                .isInstanceOf(DataPipelinePartialFailureException.class)
                .extracting("step")
                .isEqualTo(DataPipelineStep.MAP_LH_ANNOUNCEMENTS);

        verify(executionStateService).recordPartialFailure(
                executionId,
                DataPipelineStep.MAP_LH_ANNOUNCEMENTS,
                resultAdapter.adapt(partialFailure).serverResponse()
        );
        verify(executionStateService, never()).completeStep(eq(executionId),
                eq(DataPipelineStep.MAP_LH_ANNOUNCEMENTS), any());
    }

    @Test
    void LH_공고_정제의_보류는_실패가_아니어서_정제_단계를_완료로_기록한다() {
        LhAnnouncementRefinementReport held = lhRefinementReport(Map.of("공급 원천 없음", 3), 0);
        when(lhAnnouncementRefinementService.refineAll()).thenReturn(held);

        runner.run(DataPipelineType.ANNOUNCEMENT_REFINEMENT, executionId);

        assertThat(completedSteps()).containsExactly(completed(DataPipelineStep.MAP_LH_ANNOUNCEMENTS, held));
        verify(executionStateService, never()).recordPartialFailure(eq(executionId),
                eq(DataPipelineStep.MAP_LH_ANNOUNCEMENTS), any());
    }

    @Test
    void LH_공고목록이_호출_제한이면_목록을_건너뛰고_상세도_외부_호출_없이_건너뛴다() {
        ExternalDataCollectionReport rateLimited = new ExternalDataCollectionReport(
                "lh-announcement-catalog",
                0,
                1,
                3,
                0,
                1
        );
        when(lhAnnouncementCatalogCollectionService.collect()).thenReturn(rateLimited);

        runner.run(DataPipelineType.ANNOUNCEMENT_COLLECTION, executionId);

        verify(executionStateService).skipStep(
                executionId,
                DataPipelineStep.COLLECT_LH_ANNOUNCEMENT_CATALOG,
                "외부 API 호출 제한에 도달해 이 단계를 건너뛰었습니다.",
                resultAdapter.adapt(rateLimited).serverResponse()
        );
        assertThat(meterRegistry.get("ingest.pipeline.step")
                .tag("result", "rate_limited").timer().count()).isOne();
        verifyNoInteractions(collectionService);
    }

    @Test
    void 정제_대상이_일부만_실패하면_일부_실패로_알린다() {
        when(lhAnnouncementRefinementService.refineAll()).thenReturn(lhRefinementReport(3, 1));

        assertThatThrownBy(() -> runner.run(DataPipelineType.ANNOUNCEMENT_REFINEMENT, executionId))
                .isInstanceOfSatisfying(DataPipelinePartialFailureException.class, exception ->
                        assertThat(exception.cause()).isEqualTo(DataPipelineFailureCause.PARTIAL));
    }

    @Test
    void 정제_대상이_모두_실패하면_대상_전부_실패로_알린다() {
        when(lhAnnouncementRefinementService.refineAll()).thenReturn(lhRefinementReport(2, 2));

        assertThatThrownBy(() -> runner.run(DataPipelineType.ANNOUNCEMENT_REFINEMENT, executionId))
                .isInstanceOfSatisfying(DataPipelinePartialFailureException.class, exception ->
                        assertThat(exception.cause()).isEqualTo(DataPipelineFailureCause.ALL_TARGETS_FAILED));
    }

    @ParameterizedTest
    @CsvSource({
            "39, 1, PARTIAL",
            "0, 1, ALL_TARGETS_FAILED",
            "39, 2, ALL_TARGETS_FAILED"
    })
    void 게시판_수집이_저장한_글이_없으면_성공한_요청이_있고_실패가_한_건뿐일_때만_일부_실패로_알린다(
            int successfulRequestCount, int failedRequestCount, DataPipelineFailureCause cause
    ) {
        BoardAnnouncementRefinementService.Run<Object> refinement = mock(BoardAnnouncementRefinementService.Run.class);
        when(boardRefinementService.begin(any())).thenReturn(refinement);
        when(refinement.report()).thenReturn(new BoardRefinementReport(12, 0, 0, 12, 0, 0, 0, 0, 0, List.of()));
        when(shAnnouncementCollectionService.collect(any())).thenReturn(new ExternalDataCollectionReport(
                "sh-announcement", 0, failedRequestCount, successfulRequestCount + failedRequestCount, 12, 0,
                successfulRequestCount));

        assertThatThrownBy(() -> runner.run(DataPipelineType.SH_ANNOUNCEMENT_COLLECTION, executionId))
                .isInstanceOfSatisfying(DataPipelinePartialFailureException.class, exception ->
                        assertThat(exception.cause()).isEqualTo(cause));
    }

    @Test
    void 앞_단계가_일부_실패하고_뒤_단계의_요청이_모두_실패하면_첫_실패_단계로_대상_전부_실패를_알린다() {
        when(lhAnnouncementCatalogCollectionService.collect())
                .thenReturn(new ExternalDataCollectionReport("lh-announcement-catalog", 5, 1, 4));
        when(collectionService.collect(ExternalDataSource.LH_ANNOUNCEMENT_DETAIL))
                .thenReturn(new ExternalDataCollectionReport("lh-announcement-detail", 0, 3, 3));

        assertThatThrownBy(() -> runner.run(DataPipelineType.ANNOUNCEMENT_COLLECTION, executionId))
                .isInstanceOfSatisfying(DataPipelinePartialFailureException.class, exception -> {
                    assertThat(exception.getStep()).isEqualTo(DataPipelineStep.COLLECT_LH_ANNOUNCEMENT_CATALOG);
                    assertThat(exception.cause()).isEqualTo(DataPipelineFailureCause.ALL_TARGETS_FAILED);
                });
    }

    @Test
    void LH_공고목록이_일부_실패해도_LH_상세_수집을_실행한다() {
        ExternalDataCollectionReport partialFailure = new ExternalDataCollectionReport(
                "lh-announcement-catalog", 0, 2, 4);
        when(lhAnnouncementCatalogCollectionService.collect()).thenReturn(partialFailure);
        when(collectionService.collect(ExternalDataSource.LH_ANNOUNCEMENT_DETAIL))
                .thenReturn(collectionReport("lh-announcement-detail"));

        assertThatThrownBy(() -> runner.run(DataPipelineType.ANNOUNCEMENT_COLLECTION, executionId))
                .isInstanceOf(DataPipelinePartialFailureException.class);

        verify(executionStateService).recordPartialFailure(
                executionId,
                DataPipelineStep.COLLECT_LH_ANNOUNCEMENT_CATALOG,
                resultAdapter.adapt(partialFailure).serverResponse()
        );
        verify(collectionService).collect(ExternalDataSource.LH_ANNOUNCEMENT_DETAIL);
    }

    @Test
    void 여러_단계가_부분_실패해도_모두_실행하고_최초_실패를_대표로_반환한다() {
        when(lhAnnouncementCatalogCollectionService.collect())
                .thenReturn(new ExternalDataCollectionReport("lh-announcement-catalog", 0, 1, 1));
        when(collectionService.collect(ExternalDataSource.LH_ANNOUNCEMENT_DETAIL))
                .thenReturn(new ExternalDataCollectionReport("lh-announcement-detail", 0, 1, 1));

        assertThatThrownBy(() -> runner.run(DataPipelineType.ANNOUNCEMENT_COLLECTION, executionId))
                .isInstanceOf(DataPipelinePartialFailureException.class)
                .extracting("step")
                .isEqualTo(DataPipelineStep.COLLECT_LH_ANNOUNCEMENT_CATALOG);

        InOrder order = inOrder(
                lhAnnouncementCatalogCollectionService,
                collectionService
        );
        order.verify(lhAnnouncementCatalogCollectionService).collect();
        order.verify(collectionService).collect(ExternalDataSource.LH_ANNOUNCEMENT_DETAIL);
    }

    @Test
    void 예상하지_못한_예외가_발생하면_이후_단계를_실행하지_않는다() {
        when(lhAnnouncementCatalogCollectionService.collect())
                .thenThrow(new IllegalStateException("DB 저장 실패"));

        assertThatThrownBy(() -> runner.run(DataPipelineType.ANNOUNCEMENT_COLLECTION, executionId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("DB 저장 실패");

        verify(collectionService, never()).collect(any());
        assertThat(meterRegistry.get("ingest.pipeline.step")
                .tags("step", "COLLECT_LH_ANNOUNCEMENT_CATALOG", "result", "failed").timer().count()).isOne();
    }

    @Test
    void 소유권을_잃으면_중지_조회와_단계_시작_전에_실행을_거절한다() {
        Lease lease = mock(Lease.class);
        DataPipelineExecutionMonitor monitor = mock(DataPipelineExecutionMonitor.class);
        doThrow(new WriteOwnershipLostException()).when(lease).verifyHeld();

        try (var ignored = IngestExecutionScope.open(lease, monitor)) {
            assertThatThrownBy(() -> runner.run(DataPipelineType.ANNOUNCEMENT_COLLECTION, executionId))
                    .isInstanceOf(WriteOwnershipLostException.class);
        }

        verifyNoInteractions(
                monitor, executionStateService, lhAnnouncementCatalogCollectionService, collectionService
        );
    }

    @Test
    void 다음_단계_시작_전에_소유권을_확인하고_중지_요청을_반영한다() {
        Lease lease = mock(Lease.class);
        DataPipelineExecutionMonitor monitor = mock(DataPipelineExecutionMonitor.class);
        doNothing().doThrow(new DataPipelineStoppedException()).when(monitor).checkStopRequested();
        ExternalDataCollectionReport report = collectionReport("lh-announcement-catalog");
        when(lhAnnouncementCatalogCollectionService.collect()).thenReturn(report);

        try (var ignored = IngestExecutionScope.open(lease, monitor)) {
            assertThatThrownBy(() -> runner.run(DataPipelineType.ANNOUNCEMENT_COLLECTION, executionId))
                    .isInstanceOf(DataPipelineStoppedException.class);
        }

        InOrder order = inOrder(lease, monitor, executionStateService, lhAnnouncementCatalogCollectionService);
        order.verify(lease).verifyHeld();
        order.verify(monitor).checkStopRequested();
        order.verify(executionStateService).startStep(executionId, DataPipelineStep.COLLECT_LH_ANNOUNCEMENT_CATALOG);
        order.verify(lhAnnouncementCatalogCollectionService).collect();
        order.verify(executionStateService).completeStep(
                executionId, DataPipelineStep.COLLECT_LH_ANNOUNCEMENT_CATALOG,
                resultAdapter.adapt(report).serverResponse()
        );
        order.verify(lease).verifyHeld();
        order.verify(monitor).checkStopRequested();
        verify(executionStateService, never()).startStep(executionId, DataPipelineStep.COLLECT_LH_ANNOUNCEMENT_DETAILS);
        verifyNoInteractions(collectionService);
    }

    @Test
    void 공고_통합_실행은_TTL_생략만_있으면_수집_묶음을_정제한다() {
        DataPipelineType type = DataPipelineType.fromPathValue("announcement-sync");
        when(lhAnnouncementCatalogCollectionService.collect()).thenReturn(collectionReport("lh-announcement-catalog"));
        var run = givenBundleCollection(new ExternalDataCollectionReport("lh-announcement-detail", 0, 0, 0, 3, 0));

        runner.run(type, executionId);

        InOrder order = inOrder(lhAnnouncementCatalogCollectionService, collectionService, run);
        order.verify(lhAnnouncementCatalogCollectionService).collect();
        order.verify(collectionService).collectBundles(any());
        order.verify(run).finish(any(), any(), eq(true));
        verify(lhAnnouncementRefinementService, never()).refineAll();
        verify(executionStateService).completeStep(eq(executionId),
                eq(DataPipelineStep.COLLECT_REFINE_LH_ANNOUNCEMENTS), any());
    }

    @Test
    void 공고목록_부분_실패여도_수집_정제_단계는_이어_실행하고_실행은_부분_실패로_끝낸다() {
        DataPipelineType type = DataPipelineType.fromPathValue("announcement-sync");
        when(lhAnnouncementCatalogCollectionService.collect())
                .thenReturn(new ExternalDataCollectionReport("lh-announcement-catalog", 1, 1, 1));
        givenBundleCollection(collectionReport("lh-announcement-detail"));

        assertThatThrownBy(() -> runner.run(type, executionId))
                .isInstanceOf(DataPipelinePartialFailureException.class)
                .extracting("step").isEqualTo(DataPipelineStep.COLLECT_LH_ANNOUNCEMENT_CATALOG);

        verify(collectionService).collectBundles(any());
    }

    @Test
    void 공고목록_수집이_호출_제한이면_수집_정제_단계를_건너뛴다() {
        DataPipelineType type = DataPipelineType.fromPathValue("announcement-sync");
        when(lhAnnouncementCatalogCollectionService.collect())
                .thenReturn(new ExternalDataCollectionReport("lh-announcement-catalog", 0, 1, 0, 0, 1));

        runner.run(type, executionId);

        verify(collectionService, never()).collectBundles(any());
        verifyNoInteractions(lhAnnouncementRefinementService);
        verify(executionStateService).skipStep(eq(executionId),
                eq(DataPipelineStep.COLLECT_REFINE_LH_ANNOUNCEMENTS), any(), eq("{}"));
    }

    @Test
    void 수집_직후_중지_요청은_통합_실행의_정제_시작_전에_반영된다() {
        DataPipelineType type = DataPipelineType.fromPathValue("announcement-sync");
        Lease lease = mock(Lease.class);
        DataPipelineExecutionMonitor monitor = mock(DataPipelineExecutionMonitor.class);
        doNothing().doThrow(new DataPipelineStoppedException()).when(monitor).checkStopRequested();

        try (var ignored = IngestExecutionScope.open(lease, monitor)) {
            assertThatThrownBy(() -> runner.run(type, executionId))
                    .isInstanceOf(DataPipelineStoppedException.class);
        }

        verifyNoInteractions(lhAnnouncementRefinementService, collectionService);
        verify(executionStateService, never()).startStep(executionId, DataPipelineStep.COLLECT_REFINE_LH_ANNOUNCEMENTS);
    }

    /** 단계 순서대로 각 단계 서비스가 돌려줄 보고서를 정하고 그 보고서를 같은 순서로 돌려준다. */
    private LhAnnouncementRefinementService.Run givenBundleCollection(ExternalDataCollectionReport detail) {
        var run = mock(LhAnnouncementRefinementService.Run.class);
        when(run.report()).thenReturn(lhRefinementReport(Map.of(), 0));
        when(lhAnnouncementRefinementService.begin()).thenReturn(run);
        when(collectionService.collectBundles(any()))
                .thenReturn(new LhAnnouncementSharedRequestCollector.BundleReport(detail));
        return run;
    }

    private List<IngestStepReport> givenSuccessfulAnnouncementCollectionReports() {
        var lhDetails = collectionReport("lh-announcement-detail");
        when(collectionService.collect(ExternalDataSource.LH_ANNOUNCEMENT_DETAIL)).thenReturn(lhDetails);
        // LH 공고목록 보고서는 setUp에서 정한다.
        return List.of(collectionReport("lh-announcement-catalog"), lhDetails);
    }

    private List<IngestStepReport> givenSuccessfulAnnouncementRefinementReports() {
        var lhAnnouncements = lhRefinementReport(Map.of(), 0);
        when(lhAnnouncementRefinementService.refineAll()).thenReturn(lhAnnouncements);
        return List.of(lhAnnouncements);
    }

    private LhAnnouncementRefinementReport lhRefinementReport(Map<String, Integer> heldCounts, int failedCount) {
        return new LhAnnouncementRefinementReport(
                1, 1, 0, 0, heldCounts, failedCount, 1, 0,
                new LhAnnouncementRefinementReport.ComplexCounts(1, 0, 0, 0, 1, 0)
        );
    }

    /** 실행 이력에 완료로 기록된 단계와 그 응답을 기록된 순서대로 돌려준다. */
    private List<CompletedStep> completedSteps() {
        ArgumentCaptor<DataPipelineStep> steps = ArgumentCaptor.forClass(DataPipelineStep.class);
        ArgumentCaptor<String> responses = ArgumentCaptor.forClass(String.class);
        verify(executionStateService, atLeastOnce()).completeStep(eq(executionId), steps.capture(), responses.capture());
        return IntStream.range(0, steps.getAllValues().size())
                .mapToObj(index -> new CompletedStep(steps.getAllValues().get(index), responses.getAllValues().get(index)))
                .toList();
    }

    private CompletedStep completed(DataPipelineStep step, IngestStepReport report) {
        return new CompletedStep(step, resultAdapter.adapt(report).serverResponse());
    }

    private record CompletedStep(DataPipelineStep step, String serverResponse) {
    }

    private LhAnnouncementRefinementReport lhRefinementReport(int targetCount, int failedCount) {
        return new LhAnnouncementRefinementReport(
                targetCount, targetCount - failedCount, 0, 0, Map.of(), failedCount, 0, 0,
                new LhAnnouncementRefinementReport.ComplexCounts(0, 0, 0, 0, 0, 0)
        );
    }

    private ExternalDataCollectionReport collectionReport(String operation) {
        return new ExternalDataCollectionReport(operation, 1, 0, 1);
    }

}
