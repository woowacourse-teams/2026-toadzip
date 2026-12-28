package com.toadzip.backend.ingest.lh.floorplan.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class LhAnnouncementPageClientTest {

    private static final String PAGE =
            "https://apply.lh.or.kr/lhapply/apply/wt/wrtanc/selectWrtancInfo.do?panId=1&mi=1026";

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final LhAnnouncementPageClient client = new LhAnnouncementPageClient(builder.build());

    @Test
    void 공고_페이지를_받는다() {
        server.expect(requestTo(PAGE)).andRespond(withSuccess("<html>공고</html>", MediaType.TEXT_HTML));

        assertThat(client.fetch(PAGE)).isEqualTo("<html>공고</html>");
    }

    @ParameterizedTest
    @CsvSource({"429, false, true", "503, true, false", "302, false, false", "404, false, false"})
    void 호출_제한과_서버_장애를_읽지_못한_페이지와_구분한다(int status, boolean retryable, boolean rateLimited) {
        server.expect(requestTo(PAGE)).andRespond(withStatus(HttpStatus.valueOf(status)));

        assertThatThrownBy(() -> client.fetch(PAGE))
                .isInstanceOfSatisfying(ExternalDataRequestException.class, failure -> {
                    assertThat(failure.isRetryable()).isEqualTo(retryable);
                    assertThat(failure.isRateLimited()).isEqualTo(rateLimited);
                });
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
            "https://apply.lh.or.kr.example.com/lhapply/apply/wt/wrtanc/selectWrtancInfo.do?panId=1",
            "http://apply.lh.or.kr/lhapply/apply/wt/wrtanc/selectWrtancInfo.do?panId=1",
            "https://apply.lh.or.kr/lhapply/other.do?panId=1",
            "https://apply.lh.or.kr/lhapply/apply/wt/wrtanc/selectWrtancInfo.do?panId=1 2",
    })
    void LH_공고_페이지가_아닌_주소로는_요청하지_않는다(String url) {
        assertThatThrownBy(() -> client.fetch(url)).isInstanceOf(ExternalDataRequestException.class);

        server.verify();
    }
}
