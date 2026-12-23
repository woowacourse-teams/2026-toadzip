package com.toadzip.backend.location.repository.external;

import com.toadzip.backend.location.domain.GeocodedAddress;
import com.toadzip.backend.location.domain.Wgs84Coordinate;
import com.toadzip.backend.location.exception.AddressLookupException;
import com.toadzip.backend.search.configuration.NaverSearchProperties;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.StreamSupport;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

/**
 * 네이버 클라우드 Maps Geocoding으로 주소의 좌표를 찾는다. 도로명주소 API가 돌려주지 않는, 건물이 아직 없는 지번과 출입구 좌표가
 * 없는 건물의 좌표를 보완하는 데 쓴다. 키는 지역 검색과 같은 키다.
 */
@Slf4j
@Component
public class NaverGeocodingClient {

    private final RestClient client;
    private final String apiKeyId;
    private final String apiKey;

    @Autowired
    public NaverGeocodingClient(RestClient.Builder clientBuilder, NaverSearchProperties properties) {
        this(createClient(clientBuilder), properties.naverMapsApiKeyId(), properties.naverMapsApiKey());
    }

    NaverGeocodingClient(RestClient client, String apiKeyId, String apiKey) {
        this.client = client;
        this.apiKeyId = apiKeyId.strip();
        this.apiKey = apiKey.strip();
    }

    /** 비슷한 다른 주소도 돌려줄 수 있어 같은 곳인지는 부른 쪽이 확인한다. 찾은 주소가 없으면 비어 있고, 검색을 쓸 수 없으면 예외다. */
    public List<GeocodedAddress> geocode(String address) {
        long startedAt = System.nanoTime();
        if (apiKeyId.isBlank() || apiKey.isBlank()) {
            throw unavailable("configuration", startedAt);
        }
        try {
            JsonNode root = client.get()
                    .uri(builder -> builder.path("/map-geocode/v2/geocode").queryParam("query", "{query}")
                            .build(address))
                    .header("x-ncp-apigw-api-key-id", apiKeyId).header("x-ncp-apigw-api-key", apiKey)
                    .accept(MediaType.APPLICATION_JSON).retrieve().body(JsonNode.class);
            return addresses(root);
        } catch (RestClientResponseException exception) {
            throw unavailable("upstream_http:" + exception.getStatusCode().value(), startedAt);
        } catch (RuntimeException exception) {
            // 시간 초과·연결 실패와 읽을 수 없는 응답. 어느 쪽이든 '찾은 주소 없음'으로 답하면 안 된다.
            throw unavailable(exception.getClass().getSimpleName(), startedAt);
        }
    }

    private static List<GeocodedAddress> addresses(JsonNode root) {
        if (root == null || !"OK".equals(root.path("status").asString("")) || !root.path("addresses").isArray()) {
            throw new IllegalArgumentException("좌표 검색 응답을 읽을 수 없습니다.");
        }
        return StreamSupport.stream(root.path("addresses").spliterator(), false)
                .map(node -> new GeocodedAddress(node.path("roadAddress").asString(""),
                        node.path("jibunAddress").asString(""),
                        new Wgs84Coordinate(number(node, "y"), number(node, "x"))))
                .toList();
    }

    private static BigDecimal number(JsonNode node, String field) {
        return new BigDecimal(node.required(field).asString());
    }

    private static AddressLookupException unavailable(String failure, long startedAt) {
        // 주소와 키, 응답 본문은 개인정보·비밀값일 수 있어 남기지 않는다.
        log.warn("event=external_api.request.failed provider=naver operation=geocode failure={} durationMs={}",
                failure, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt));
        return new AddressLookupException("좌표 검색을 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.", true);
    }

    private static RestClient createClient(RestClient.Builder clientBuilder) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(3));
        return clientBuilder.clone().baseUrl("https://maps.apigw.ntruss.com").requestFactory(factory).build();
    }
}
