package com.toadzip.backend.ingest.pipeline.service;

import com.toadzip.backend.ingest.pipeline.domain.DataPipelineCollectionScope;
import com.toadzip.backend.writeownership.repository.WriteOwnershipLock.Lease;
import com.toadzip.backend.writeownership.service.WriteOwnershipScope;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.slf4j.MDC;

/** 수집·정제 실행의 ID, 진행 모니터와 수집 범위를 스레드 범위로 보관한다. 쓰기 소유권은 WriteOwnershipScope에 함께 연다. MDC는 로그 출력에만 쓴다. */
public final class IngestExecutionScope implements AutoCloseable {

    private static final ThreadLocal<State> CURRENT = new ThreadLocal<>();

    private final State previous;
    private final WriteOwnershipScope ownership;

    private IngestExecutionScope(State state, Lease lease) {
        previous = CURRENT.get();
        set(state);
        ownership = WriteOwnershipScope.open(lease);
    }

    public static IngestExecutionScope open(Lease lease) {
        State current = currentState();
        return new IngestExecutionScope(
                new State(current.executionId(), current.monitor(), current.collectionScope()), lease);
    }

    public static IngestExecutionScope open(Lease lease, DataPipelineExecutionMonitor monitor) {
        State current = currentState();
        return new IngestExecutionScope(new State(current.executionId(), monitor, current.collectionScope()), lease);
    }

    public static IngestExecutionScope open(UUID executionId, Lease lease, DataPipelineExecutionMonitor monitor) {
        return open(executionId, lease, monitor, null);
    }

    /** @param collectionScope 자동 실행이 고른 수집 범위. 없으면 전체 수집이다. */
    public static IngestExecutionScope open(
            UUID executionId, Lease lease, DataPipelineExecutionMonitor monitor,
            DataPipelineCollectionScope collectionScope
    ) {
        return new IngestExecutionScope(new State(executionId, monitor, collectionScope), lease);
    }

    public static Optional<UUID> currentExecutionId() {
        return Optional.ofNullable(currentState().executionId());
    }

    /** 자동 실행이 증분 수집을 골랐는지. 관리자 실행과 실행 밖 호출은 전체 수집이다. */
    public static boolean isIncrementalCollection() {
        return currentState().collectionScope() == DataPipelineCollectionScope.INCREMENTAL;
    }

    public static void checkStopRequested() {
        monitor().ifPresent(DataPipelineExecutionMonitor::checkStopRequested);
    }

    public static void beginWork(String label, String unit, long total) {
        monitor().ifPresent(monitor -> monitor.beginWork(label, unit, total));
    }

    public static void workCompleted() {
        monitor().ifPresent(DataPipelineExecutionMonitor::workCompleted);
    }

    public static void pageCompleted(int page, int totalRows, int pageSize) {
        monitor().ifPresent(monitor -> monitor.pageCompleted(page, totalRows, pageSize));
    }

    public static void requestStarted(String description) {
        monitor().ifPresent(monitor -> monitor.requestStarted(description));
    }

    public static void requestFinished() {
        monitor().ifPresent(DataPipelineExecutionMonitor::requestFinished);
    }

    public static Optional<Lease> current() {
        return WriteOwnershipScope.current();
    }

    /** 실행 소유권을 잡았으면 아직 잡고 있는지 확인한다. 소유권 밖의 호출은 확인하지 않는다. */
    public static void verifyHeld() {
        WriteOwnershipScope.verifyHeld();
    }

    /**
     * 수집·정제 진입점은 실행 소유권 안에서만 돈다. 관리자 요청은 웹 인터셉터가, 파이프라인은 실행 서비스가 소유권을 잡는다.
     * 소유권 없이 부르면 다른 실행과 겹쳐 쓸 수 있으므로 거절한다.
     */
    public static void requireHeld() {
        current().orElseThrow(() -> new IllegalStateException("수집·정제는 실행 소유권 안에서만 실행할 수 있습니다."))
                .verifyHeld();
    }

    /** 다음 외부 요청이나 쓰기 전에 실행 소유권과 중지 요청을 확인한다. */
    public static void verifyCanContinue() {
        verifyHeld();
        checkStopRequested();
    }

    /** 실행 맥락과 로그 MDC를 작업 스레드에 전달하고 작업 뒤 이전 상태로 복원한다. */
    public static <T> Callable<T> propagate(Callable<T> task) {
        State captured = CURRENT.get();
        Lease capturedLease = WriteOwnershipScope.current().orElse(null);
        Map<String, String> capturedLog = MDC.getCopyOfContextMap();
        return () -> {
            Map<String, String> previousLog = MDC.getCopyOfContextMap();
            replaceLog(capturedLog);
            try (var ignored = new IngestExecutionScope(captured, capturedLease)) {
                verifyCanContinue();
                return task.call();
            }
            finally {
                replaceLog(previousLog);
            }
        };
    }

    private static State currentState() {
        State current = CURRENT.get();
        if (current == null) {
            return State.EMPTY;
        }
        return current;
    }

    private static Optional<DataPipelineExecutionMonitor> monitor() {
        return Optional.ofNullable(currentState().monitor());
    }

    private static void set(State state) {
        if (state == null || state.equals(State.EMPTY)) {
            CURRENT.remove();
            return;
        }
        CURRENT.set(state);
    }

    private static void replaceLog(Map<String, String> log) {
        if (log == null) {
            MDC.clear();
            return;
        }
        MDC.setContextMap(log);
    }

    @Override
    public void close() {
        ownership.close();
        set(previous);
    }

    private record State(
            UUID executionId, DataPipelineExecutionMonitor monitor, DataPipelineCollectionScope collectionScope
    ) {

        private static final State EMPTY = new State(null, null, null);
    }
}
