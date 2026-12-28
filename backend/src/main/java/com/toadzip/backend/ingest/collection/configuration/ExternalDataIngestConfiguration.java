package com.toadzip.backend.ingest.collection.configuration;

import com.toadzip.backend.ingest.lh.collection.configuration.LhAnnouncementClientProperties;
import com.toadzip.backend.ingest.lh.collection.repository.external.LhResponseStatusValidator;
import com.toadzip.backend.ingest.collection.repository.external.DataGoKrOpenApiClient;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

@Configuration
@EnableConfigurationProperties({ExternalDataIngestProperties.class, LhAnnouncementClientProperties.class})
public class ExternalDataIngestConfiguration {

    @Bean
    RestClient shAnnouncementRestClient(RestClient.Builder clientBuilder) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofSeconds(30));
        return clientBuilder.clone().requestFactory(factory).build();
    }

    @Bean
    RestClient ghAnnouncementRestClient(RestClient.Builder clientBuilder) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofSeconds(30));
        return clientBuilder.clone().requestFactory(factory).build();
    }

    @Bean
    RestClient lhAnnouncementPageRestClient(RestClient.Builder clientBuilder) {
        return withoutRedirects(clientBuilder);
    }

    private static RestClient withoutRedirects(RestClient.Builder clientBuilder) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofSeconds(30));
        return clientBuilder.clone().requestFactory(factory).build();
    }

    @Bean
    RestClient lhRecruitmentResultRestClient(RestClient.Builder clientBuilder) {
        return withoutRedirects(clientBuilder);
    }

    @Bean
    RestClient externalDataRestClient(RestClient.Builder clientBuilder) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(10));
        requestFactory.setReadTimeout(Duration.ofSeconds(30));
        return clientBuilder.clone().requestFactory(requestFactory).build();
    }

    @Bean("lhAnnouncementOpenApiClient")
    DataGoKrOpenApiClient lhAnnouncementOpenApiClient(
            RestClient.Builder clientBuilder,
            ObjectMapper objectMapper,
            ExternalDataIngestProperties properties,
            LhAnnouncementClientProperties clientProperties,
            LhResponseStatusValidator responseStatusValidator
    ) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(clientProperties.connectTimeout());
        requestFactory.setReadTimeout(clientProperties.readTimeout());
        RestClient client = clientBuilder.clone().requestFactory(requestFactory).build();
        return new DataGoKrOpenApiClient(client, objectMapper, properties.baseUrl().lh(),
                properties.serviceKey(), "LH 공고", responseStatusValidator);
    }

    @Bean("lhOpenApiClient")
    DataGoKrOpenApiClient lhOpenApiClient(
            RestClient externalDataRestClient,
            ObjectMapper objectMapper,
            ExternalDataIngestProperties properties,
            LhResponseStatusValidator responseStatusValidator
    ) {
        return new DataGoKrOpenApiClient(
                externalDataRestClient,
                objectMapper,
                properties.baseUrl().lh(),
                properties.serviceKey(),
                "LH",
                responseStatusValidator
        );
    }
}
