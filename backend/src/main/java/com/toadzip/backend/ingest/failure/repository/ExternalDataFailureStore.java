package com.toadzip.backend.ingest.failure.repository;

import com.toadzip.backend.ingest.collection.domain.ExternalDataSource;
import com.toadzip.backend.ingest.failure.domain.ExternalDataCollectionFailure;
import com.toadzip.backend.ingest.failure.domain.ExternalDataFailureStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BinaryOperator;
import java.util.stream.Collectors;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class ExternalDataFailureStore {

    private final ExternalDataCollectionFailureRepository failureRepository;

    public ExternalDataFailureStore(ExternalDataCollectionFailureRepository failureRepository) {
        this.failureRepository = failureRepository;
    }

    @Transactional
    public void store(ExternalDataCollectionFailure failure, UUID executionId) {
        failureRepository.findFirstBySourceAndRequestDescriptionOrderByIdDesc(
                failure.getSource(),
                failure.getRequestDescription()
        ).ifPresentOrElse(
                stored -> stored.observe(failure, executionId),
                () -> {
                    failure.attachFirstExecution(executionId);
                    failureRepository.save(failure);
                }
        );
    }

    @Transactional(readOnly = true)
    public Set<String> findPendingRequestDescriptions(
            ExternalDataSource source,
            Collection<String> requestDescriptions
    ) {
        if (requestDescriptions.isEmpty()) {
            return Set.of();
        }
        return failureRepository.findAllBySourceAndRequestDescriptionInAndStatus(
                source, requestDescriptions, ExternalDataFailureStatus.PENDING
        ).stream().map(ExternalDataCollectionFailure::getRequestDescription).collect(Collectors.toUnmodifiableSet());
    }

    @Transactional(readOnly = true)
    public Map<String, Instant> findPendingOccurrences(ExternalDataSource source, String requestDescriptionPrefix) {
        return failureRepository.findAllBySourceAndStatusAndRequestDescriptionStartingWith(
                source, ExternalDataFailureStatus.PENDING, requestDescriptionPrefix
        ).stream().collect(Collectors.toUnmodifiableMap(ExternalDataCollectionFailure::getRequestDescription,
                ExternalDataCollectionFailure::getLastOccurredAt, BinaryOperator.maxBy(Comparator.naturalOrder())));
    }

    @Transactional
    public void resolve(
            ExternalDataSource source,
            String requestDescription,
            Instant resolvedAt,
            UUID executionId
    ) {
        failureRepository.findAllBySourceAndRequestDescriptionAndStatus(
                source,
                requestDescription,
                ExternalDataFailureStatus.PENDING
        ).forEach(failure -> failure.resolve(resolvedAt, executionId));
    }

    @Transactional
    public void resolveStartingWith(
            ExternalDataSource source,
            String requestDescriptionPrefix,
            Instant resolvedAt,
            UUID executionId
    ) {
        failureRepository.findAllBySourceAndStatusAndRequestDescriptionStartingWith(
                source,
                ExternalDataFailureStatus.PENDING,
                requestDescriptionPrefix
        ).forEach(failure -> failure.resolve(resolvedAt, executionId));
    }

    @Transactional
    public void skipAll(
            ExternalDataSource source,
            Collection<String> requestDescriptions,
            Instant skippedAt,
            String skipReason,
            UUID executionId
    ) {
        if (requestDescriptions.isEmpty()) {
            return;
        }
        failureRepository.findAllBySourceAndRequestDescriptionInAndStatus(
                source, requestDescriptions, ExternalDataFailureStatus.PENDING
        ).forEach(failure -> failure.skip(skippedAt, skipReason, executionId));
    }

    @Transactional
    public void skip(
            ExternalDataSource source,
            String requestDescription,
            Instant skippedAt,
            String skipReason,
            UUID executionId
    ) {
        failureRepository.findAllBySourceAndRequestDescriptionAndStatus(
                source,
                requestDescription,
                ExternalDataFailureStatus.PENDING
        ).forEach(failure -> failure.skip(skippedAt, skipReason, executionId));
    }
}
