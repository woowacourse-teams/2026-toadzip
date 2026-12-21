package com.toadzip.backend.ingest.pipeline.service;

import com.toadzip.backend.ingest.collection.configuration.ExternalDataIngestProperties;
import com.toadzip.backend.writeownership.exception.WriteOwnershipUnavailableException;
import com.toadzip.backend.ingest.exception.IngestServiceKeyMissingException;
import com.toadzip.backend.writeownership.exception.WriteOwnershipLostException;
import com.toadzip.backend.ingest.lh.collection.repository.external.LhAnnouncementUnavailableException;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineCollectionScope;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineExecution;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineFailureCause;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineStep;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineType;
import com.toadzip.backend.ingest.pipeline.dto.DataPipelineExecutionResponse;
import com.toadzip.backend.ingest.pipeline.dto.DataPipelineReadinessResponse;
import com.toadzip.backend.writeownership.repository.WriteOwnershipLock;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledFuture;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * 데이터 파이프라인 실행을 잠금을 잡고 시작해 작업 스레드에서 끝까지 돌리고, 결과를 완료·중단·실패로 남긴다.
 * 이력 조회는 {@link DataPipelineExecutionQueryService}, 끝나지 못한 실행 복구는 {@link DataPipelineExecutionRecovery}가 맡는다.
 */
@Slf4j
@Service
public class DataPipelineExecutionService {

    private static final String ALREADY_RUNNING_MESSAGE =
            "데이터 수집·정제 작업이 이미 실행 중입니다.";

    private final DataPipelineRunner runner;
    private final WriteOwnershipLock executionLock;
    private final DataPipelineExecutionStateService executionStateService;
    private final DataPipelineExecutionRecovery recovery;
    private final DataPipelineHeartbeat heartbeat;
    private final DataPipelineFailureRecorder failures;
    private final Executor executor;
    private final Clock clock;
    private final DataPipelineExecutionMapper executionMapper;
    private final ExternalDataIngestProperties ingestProperties;

    public DataPipelineExecutionService(
            DataPipelineRunner runner,
            WriteOwnershipLock executionLock,
            DataPipelineExecutionStateService executionStateService,
            DataPipelineExecutionRecovery recovery,
            DataPipelineHeartbeat heartbeat,
            DataPipelineFailureRecorder failures,
            @Qualifier("dataPipelineExecutor") Executor executor,
            Clock clock,
            DataPipelineExecutionMapper executionMapper,
            ExternalDataIngestProperties ingestProperties
    ) {
        this.runner = runner;
        this.executionLock = executionLock;
        this.executionStateService = executionStateService;
        this.recovery = recovery;
        this.heartbeat = heartbeat;
        this.failures = failures;
        this.executor = executor;
        this.clock = clock;
        this.executionMapper = executionMapper;
        this.ingestProperties = ingestProperties;
    }

    public DataPipelineReadinessResponse readiness() {
        return new DataPipelineReadinessResponse(ingestProperties.hasServiceKey());
    }

    /** 공공데이터포털을 호출하는 실행은 서버의 수집 키가 없으면 실행 기록을 만들기 전에 거절한다. */
    public DataPipelineExecutionResponse start(DataPipelineType type) {
        return start(type, Launch.MANUAL);
    }

    /**
     * 자동 실행을 시작한다. 다른 실행이 잠금을 잡고 있으면 관리자 실행과 같이 {@link WriteOwnershipUnavailableException}으로 거절한다.
     *
     * @param collectionScope 이번 실행의 수집 범위. 범위를 나눠 받지 않는 유형은 null이다.
     */
    public DataPipelineExecutionResponse startScheduled(
            DataPipelineType type, Instant scheduledAt, DataPipelineCollectionScope collectionScope
    ) {
        return start(type, new Launch(scheduledAt, collectionScope));
    }

    private DataPipelineExecutionResponse start(DataPipelineType type, Launch launch) {
        type.rejectIfRetired();
        if (type.requiresServiceKey() && !ingestProperties.hasServiceKey()) {
            throw new IngestServiceKeyMissingException();
        }
        UUID executionId = UUID.randomUUID();
        WriteOwnershipLock.Lease lease = executionLock.tryAcquire(executionId)
                .orElseThrow(() -> new WriteOwnershipUnavailableException(ALREADY_RUNNING_MESSAGE));
        DataPipelineExecution execution;
        try (var ignored = IngestExecutionScope.open(lease)) {
            Instant startedAt = Instant.now(clock);
            recovery.recoverBeforeStart(lease, startedAt);
            execution = create(executionId, type, startedAt, launch);
        }
        catch (RuntimeException exception) {
            lease.close();
            throw exception;
        }
        DataPipelineExecutionResponse acceptedResponse = executionMapper.response(execution);
        ScheduledFuture<?> heartbeatTask;
        try {
            heartbeatTask = heartbeat.schedule(execution, lease);
        }
        catch (RuntimeException exception) {
            lease.close();
            failures.recordStartFailure(executionId, type, exception);
            throw exception;
        }
        try {
            String traceId = MDC.get("traceId");
            executor.execute(() -> execute(
                    executionId, type, lease, heartbeatTask, traceId, launch.collectionScope()));
        }
        catch (RuntimeException exception) {
            heartbeatTask.cancel(false);
            lease.close();
            failures.recordStartFailure(executionId, type, exception);
            throw exception;
        }
        return acceptedResponse;
    }

    public DataPipelineExecutionResponse requestStop(UUID executionId) {
        return executionMapper.response(executionStateService.requestStop(executionId));
    }

    private void execute(
            UUID executionId,
            DataPipelineType type,
            WriteOwnershipLock.Lease lease,
            ScheduledFuture<?> heartbeatTask,
            String traceId,
            DataPipelineCollectionScope collectionScope
    ) {
        String previousTraceId = MDC.get("traceId");
        String previousExecutionId = MDC.get("executionId");
        setExecutionContext("traceId", traceId);
        MDC.put("executionId", executionId.toString());
        var monitor = new DataPipelineExecutionMonitor(executionId, executionStateService, clock);
        try (lease; var ignored = IngestExecutionScope.open(executionId, lease, monitor, collectionScope)) {
            lease.verifyHeld();
            runAndRecordOutcome(executionId, type);
        }
        catch (WriteOwnershipLostException exception) {
            failures.recordAtCurrentStep(executionId, type, exception.getMessage(), DataPipelineFailureCause.TRANSIENT,
                    null);
            log.warn("데이터 수집·정제 실행 소유권 소실: executionId={}", executionId);
        }
        catch (DataPipelinePartialFailureException exception) {
            failures.record(
                    executionId,
                    type,
                    exception.getStep(),
                    exception.getMessage(),
                    exception.getServerResponse(),
                    exception.cause(),
                    null
            );
        }
        catch (LhAnnouncementUnavailableException exception) {
            DataPipelineStep failedStep = failures.currentStep(executionId);
            failures.record(executionId, type, failedStep, exception.getMessage(), null,
                    DataPipelineFailureCause.TRANSIENT, null);
            log.warn("LH 공고 API 장애로 수집을 중단했습니다: type={}, step={}", type, failedStep);
        }
        catch (RuntimeException exception) {
            DataPipelineStep failedStep = failures.recordUnexpected(executionId, type, exception);
            log.error(
                    "데이터 수집·정제 단계 실행에 실패했습니다: type={}, step={}",
                    type,
                    failedStep,
                    exception
            );
        }
        finally {
            heartbeatTask.cancel(false);
            setExecutionContext("traceId", previousTraceId);
            setExecutionContext("executionId", previousExecutionId);
        }
    }

    private void runAndRecordOutcome(UUID executionId, DataPipelineType type) {
        try {
            runner.run(type, executionId);
        }
        catch (DataPipelineStoppedException exception) {
            executionStateService.stop(executionId, Instant.now(clock));
            return;
        }
        executionStateService.complete(executionId, Instant.now(clock));
    }

    private DataPipelineExecution create(UUID executionId, DataPipelineType type, Instant startedAt, Launch launch) {
        if (launch.scheduledAt() == null) {
            return executionStateService.create(executionId, type, startedAt);
        }
        return executionStateService.createScheduled(
                executionId, type, startedAt, launch.scheduledAt(), launch.collectionScope());
    }

    private void setExecutionContext(String key, String value) {
        if (value == null) {
            MDC.remove(key);
            return;
        }
        MDC.put(key, value);
    }

    /** 실행을 시작한 원인. 관리자 실행은 예정 시각과 수집 범위가 없다. */
    private record Launch(Instant scheduledAt, DataPipelineCollectionScope collectionScope) {

        private static final Launch MANUAL = new Launch(null, null);
    }
}
