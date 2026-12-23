package com.toadzip.backend.location.repository.external;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.toadzip.backend.location.domain.GeocodedAddress;
import com.toadzip.backend.location.domain.Wgs84Coordinate;
import com.toadzip.backend.location.exception.AddressLookupException;
import java.math.BigDecimal;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class NaverGeocodingClientTest {
    private static final String ENDPOINT = "https://maps.apigw.ntruss.com/map-geocode/v2/geocode";

    private MockRestServiceServer server;
    private RestClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://maps.apigw.ntruss.com");
        server = MockRestServiceServer.bindTo(builder).build();
        client = builder.build();
    }

    @Test
    void 주소를_검색어로_보내고_찾은_주소와_좌표를_읽는다() {
        server.expect(requestTo(ENDPOINT + "?query=%EC%97%AD%EB%8F%99%2028-3"))
                .andExpect(header("x-ncp-apigw-api-key-id", "id")).andExpect(header("x-ncp-apigw-api-key", "key"))
                .andRespond(withSuccess("""
                        {"status":"OK","addresses":[{"roadAddress":"","jibunAddress":"경기도 광주시 역동 28-3",
                          "x":"127.2550000","y":"37.4100000"}]}
                        """, MediaType.APPLICATION_JSON));

        var found = new NaverGeocodingClient(client, "id", "key").geocode("역동 28-3");

        assertThat(found).containsExactly(new GeocodedAddress("", "경기도 광주시 역동 28-3",
                new Wgs84Coordinate(new BigDecimal("37.4100000"), new BigDecimal("127.2550000"))));
        server.verify();
    }

    @Test
    void 찾은_주소가_없다는_답은_빈_목록이다() {
        server.expect(requestTo(startsWith(ENDPOINT)))
                .andRespond(withSuccess("{\"status\":\"OK\",\"addresses\":[]}", MediaType.APPLICATION_JSON));

        assertThat(new NaverGeocodingClient(client, "id", "key").geocode("없는 주소")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"status\":\"SYSTEM_ERROR\",\"addresses\":[]}", "{\"status\":\"OK\"}",
            "{\"status\":\"OK\",\"addresses\":[{\"jibunAddress\":\"역동 28-3\"}]}", "<html/>"})
    void 읽을_수_없는_응답을_찾은_주소_없음으로_답하지_않는다(String body) {
        server.expect(requestTo(startsWith(ENDPOINT))).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

        assertUnavailable(() -> new NaverGeocodingClient(client, "id", "key").geocode("역동 28-3"));
    }

    @Test
    void 거절된_요청은_사용할_수_없음으로_알린다() {
        server.expect(requestTo(startsWith(ENDPOINT))).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertUnavailable(() -> new NaverGeocodingClient(client, "id", "key").geocode("역동 28-3"));
    }

    @Test
    void 키가_없으면_요청하지_않고_사용할_수_없음으로_알린다() {
        assertUnavailable(() -> new NaverGeocodingClient(client, "id", " ").geocode("역동 28-3"));
        server.verify();
    }

    private static void assertUnavailable(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(AddressLookupException.class,
                exception -> assertThat(exception.isUnavailable()).isTrue());
    }
}
