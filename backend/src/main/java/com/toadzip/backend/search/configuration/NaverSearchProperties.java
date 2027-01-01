package com.toadzip.backend.search.configuration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** 네이버 지도(Geocoding) API 인증값. 비어 있으면 해당 검색을 쓸 수 없는 상태로 본다. */
@ConfigurationProperties(prefix = "app.search")
public record NaverSearchProperties(
        @DefaultValue("") String naverMapsApiKeyId,
        @DefaultValue("") String naverMapsApiKey
) {
}
