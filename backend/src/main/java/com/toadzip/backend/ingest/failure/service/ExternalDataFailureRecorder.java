package com.toadzip.backend.ingest.failure.service;

import com.toadzip.backend.ingest.collection.domain.ExternalDataSource;
import com.toadzip.backend.ingest.collection.service.ExternalDataCallFailureException;
import com.toadzip.backend.ingest.failure.domain.ExternalDataCollectionFailure;
import com.toadzip.backend.ingest.failure.repository.ExternalDataFailureStore;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionScope;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.springframework.stereotype.Service;

@Service
public class ExternalDataFailureRecorder {

    private static final int MAX_REASON_LENGTH = 1_000;

    private static final Pattern SERVICE_KEY_PATTERN = Pattern.compile(
            "(?i)(serviceKey\\s*=\\s*)[^\\s&,]+"
    );

    private final Clock clock;

    private final ExternalDataFailureStore store;

    public ExternalDataFailureRecorder(Clock clock, ExternalDataFailureStore store) {
        this.clock = clock;
        this.store = store;
    }

    public void record(
            ExternalDataSource source,
            String requestDescription,
            RuntimeException exception,
            Logger logger,
            String logMessage
    ) {
        FailureDetails details = detailsOf(exception, requestDescription);
        String safeRequestDescription = redactSecrets(details.requestDescription());
        String safeReason = reasonOf(details.exception());
        store.store(ExternalDataCollectionFailure.create(
                source,
                safeRequestDescription,
                clock.instant(),
                details.attemptCount(),
                details.exception().getClass().getSimpleName(),
                safeReason
        ), currentExecutionId());
        logger.warn(
                logMessage + ": request={}, attemptCount={}, reason={}",
                safeRequestDescription,
                details.attemptCount(),
                safeReason,
                sanitizedException(details.exception(), safeReason)
        );
    }

    public Set<String> findPendingRequestDescriptions(
            ExternalDataSource source,
            Collection<String> requestDescriptions
    ) {
        return store.findPendingRequestDescriptions(source, requestDescriptions);
    }

    /** 요청 설명이 접두어로 시작하는 미해결 실패의 요청 설명과 마지막 발생 시각. */
    public Map<String, Instant> findPendingOccurrences(ExternalDataSource source, String requestDescriptionPrefix) {
        return store.findPendingOccurrences(source, requestDescriptionPrefix);
    }

    public void resolve(ExternalDataSource source, String requestDescription) {
        store.resolve(source, requestDescription, clock.instant(), currentExecutionId());
    }

    public void resolveStartingWith(ExternalDataSource source, String requestDescriptionPrefix) {
        store.resolveStartingWith(source, requestDescriptionPrefix, clock.instant(), currentExecutionId());
    }

    public void skip(ExternalDataSource source, String requestDescription, String skipReason) {
        store.skip(source, requestDescription, clock.instant(), skipReason, currentExecutionId());
    }

    public void skipAll(ExternalDataSource source, Collection<String> requestDescriptions, String skipReason) {
        store.skipAll(source, requestDescriptions, clock.instant(), skipReason, currentExecutionId());
    }

    private UUID currentExecutionId() {
        return IngestExecutionScope.currentExecutionId().orElse(null);
    }

    private String reasonOf(RuntimeException exception) {
        String reason = exception.getMessage();
        if (reason == null || reason.isBlank()) {
            return "외부 데이터 수집 중 원인을 확인할 수 없는 오류가 발생했습니다.";
        }
        String singleLine = redactSecrets(reason.replaceAll("[\\r\\n]+", " "));
        if (singleLine.length() <= MAX_REASON_LENGTH) {
            return singleLine;
        }
        return singleLine.substring(0, MAX_REASON_LENGTH);
    }

    private RuntimeException sanitizedException(RuntimeException exception, String safeReason) {
        RuntimeException sanitized = new RuntimeException(
                exception.getClass().getSimpleName() + ": " + safeReason
        );
        sanitized.setStackTrace(exception.getStackTrace());
        return sanitized;
    }

    /** 요청 설명·오류 메시지에 들어간 serviceKey 값을 가린다. */
    public static String redactSecrets(String value) {
        return SERVICE_KEY_PATTERN.matcher(value).replaceAll("$1[REDACTED]");
    }

    private FailureDetails detailsOf(RuntimeException exception, String fallbackRequestDescription) {
        if (exception instanceof ExternalDataCallFailureException callFailure) {
            RuntimeException cause = (RuntimeException) callFailure.getCause();
            return new FailureDetails(
                    callFailure.getRequestDescription(),
                    callFailure.getAttemptCount(),
                    cause
            );
        }
        return new FailureDetails(fallbackRequestDescription, 0, exception);
    }

    private record FailureDetails(String requestDescription, int attemptCount, RuntimeException exception) {
    }
}
