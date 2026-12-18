package com.toadzip.backend.ingest.lh.collection.configuration;

import jakarta.validation.constraints.NotNull;
import java.time.Period;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * LH 공고 수집 기간.
 *
 * @param lhAnnouncementRecentEndedWindow 전체 수집이 다시 받는 마감 뒤 기간
 * @param lhAnnouncementIncrementalEndedWindow 자동 실행의 증분 수집이 다시 받는 마감 뒤 기간
 * @param lhAnnouncementCatalogWindow 공고 목록 조회 기간
 */
@Validated
@ConfigurationProperties(prefix = "ingest")
public record LhAnnouncementWindowProperties(
        @NotNull Period lhAnnouncementRecentEndedWindow,
        @NotNull Period lhAnnouncementIncrementalEndedWindow,
        @NotNull Period lhAnnouncementCatalogWindow
) {
}
