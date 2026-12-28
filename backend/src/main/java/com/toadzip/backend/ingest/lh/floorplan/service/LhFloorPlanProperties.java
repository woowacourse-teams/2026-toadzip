package com.toadzip.backend.ingest.lh.floorplan.service;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param pagesPerRun 실행 한 번에 받을 공고 페이지 수
 * @param requestInterval 요청 사이 간격
 */
@ConfigurationProperties(prefix = "ingest.lh-floor-plan")
public record LhFloorPlanProperties(
        @DefaultValue("100") int pagesPerRun,
        @DefaultValue("1s") Duration requestInterval
) {
}
