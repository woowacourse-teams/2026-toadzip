package com.toadzip.backend.location.configuration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** 도로명주소 검색·좌표 API 승인키. 비어 있으면 주소 찾기를 쓸 수 없는 상태로 본다. */
@ConfigurationProperties(prefix = "app.location")
public record JusoProperties(
        @DefaultValue("") String jusoSearchApiKey,
        @DefaultValue("") String jusoCoordinateApiKey
) {
}
