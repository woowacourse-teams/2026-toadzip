package com.toadzip.backend.ingest.collection.configuration;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * 공고 수집 자동 실행 간격.
 *
 * @param interval 유형별 증분 수집 간격
 * @param fullCollectionInterval 전체 수집 간격
 */
@Validated
@ConfigurationProperties(prefix = "ingest.auto-collection")
public record IngestAutoCollectionProperties(@NotNull Duration interval, @NotNull Duration fullCollectionInterval) {
}
