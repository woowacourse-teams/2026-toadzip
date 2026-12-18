package com.toadzip.backend.ingest.collection.configuration;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param lookbackDays 게시판에서 거슬러 올라가 조회하는 일수
 * @param requestInterval 요청 사이 간격
 */
@ConfigurationProperties(prefix = "ingest.sh")
public record ShCollectionProperties(
        @DefaultValue("90") int lookbackDays,
        @DefaultValue("1s") Duration requestInterval
) {
}
