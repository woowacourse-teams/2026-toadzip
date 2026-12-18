package com.toadzip.backend.ingest.collection.configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.toadzip.backend.global.config.RestClientConfiguration;
import com.toadzip.backend.ingest.collection.repository.external.DataGoKrOpenApiClient;
import com.toadzip.backend.ingest.lh.collection.configuration.LhAnnouncementClientProperties;
import com.toadzip.backend.ingest.lh.collection.repository.external.LhResponseStatusValidator;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.observation.DefaultMeterObservationHandler;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

class IngestRestClientObservabilityTest {

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final ExternalDataIngestConfiguration configuration = new ExternalDataIngestConfiguration();

    @AfterEach
    void closeMeters() {
        meters.close();
    }

    static Stream<Function<IngestRestClientObservabilityTest, RestClient>> clients() {
        return Stream.of(
                test -> test.configuration.shAnnouncementRestClient(test.observedBuilder()),
                test -> test.configuration.ghAnnouncementRestClient(test.observedBuilder()),
                test -> test.configuration.externalDataRestClient(test.observedBuilder()));
    }

    @ParameterizedTest
    @MethodSource("clients")
    void 수집_클라이언트는_주입한_Builder의_관측_설정을_유지하며_요청_주소를_메트릭_라벨에_넣지_않는다(
            Function<IngestRestClientObservabilityTest, RestClient> client) {
        client.apply(this).get().uri(URI.create("https://agency.example/board?serviceKey=private-key&q=private-term"))
                .retrieve().body(String.class);

        Timer timer = meters.get("http.client.requests").tag("client.name", "agency.example")
                .tag("status", "200").timer();
        assertThat(timer.count()).isEqualTo(1);
        assertThat(timer.getId().getTags().toString()).doesNotContain("private-key", "private-term");
    }

    @Test
    void LH_공고_클라이언트도_관측_설정을_유지하며_서비스_키를_메트릭_라벨에_넣지_않는다() {
        var properties = new ExternalDataIngestProperties("private-key",
                new ExternalDataIngestProperties.BaseUrl("", "", "https://lh.example"));
        DataGoKrOpenApiClient client = configuration.lhAnnouncementOpenApiClient(observedBuilder(),
                JsonMapper.builder().build(), properties,
                new LhAnnouncementClientProperties(8, Duration.ofSeconds(1), Duration.ofSeconds(1)),
                new LhResponseStatusValidator());

        catchThrowable(() -> client.get("notices", new LinkedMultiValueMap<>()));

        Timer timer = meters.get("http.client.requests").tag("client.name", "lh.example").timer();
        assertThat(timer.count()).isEqualTo(1);
        assertThat(timer.getId().getTags().toString()).doesNotContain("private-key");
    }

    private RestClient.Builder observedBuilder() {
        ObservationRegistry observations = ObservationRegistry.create();
        observations.observationConfig().observationHandler(new DefaultMeterObservationHandler(meters));
        return new RestClientConfiguration().restClientBuilder(observations)
                .requestInterceptor((request, body, execution) ->
                        new MockClientHttpResponse("{}".getBytes(StandardCharsets.UTF_8), HttpStatus.OK));
    }
}
