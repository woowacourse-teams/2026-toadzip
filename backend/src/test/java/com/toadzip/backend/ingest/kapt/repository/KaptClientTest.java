package com.toadzip.backend.ingest.kapt.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.toadzip.backend.ingest.collection.configuration.ExternalDataIngestProperties;
import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import com.toadzip.backend.ingest.kapt.domain.KaptBasicInfo;
import com.toadzip.backend.ingest.kapt.domain.KaptFeeItem;
import com.toadzip.backend.ingest.kapt.domain.KaptListing;
import com.toadzip.backend.ingest.kapt.domain.KaptListingPage;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

/** 기본정보와 관리비 응답은 K-apt가 실제로 준 값이다. */
class KaptClientTest {

    private static final YearMonth OCTOBER = YearMonth.of(2026, 10);

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final KaptClient client = new KaptClient(builder.build(), JsonMapper.builder().build(),
            new ExternalDataIngestProperties("test-key", new ExternalDataIngestProperties.BaseUrl("", "", "")),
            new KaptProperties("https://kapt.example", 600, 35, Duration.ZERO, null));

    @Test
    void 기본정보에서_주소와_세대수와_전용면적_합계를_읽는다() {
        server.expect(requestTo(Matchers.startsWith("https://kapt.example/AptBasisInfoServiceV6/getAphusBassInfoV6?")))
                .andExpect(queryParam("kaptCode", "A78090101")).andExpect(queryParam("_type", "json"))
                .andRespond(json("""
                        {"kaptCode":"A78090101","kaptName":"건천휴먼시아","kaptdaCnt":714,
                         "doroJuso":"경상북도 경주시 건천읍 대곡용명길 27","hoCnt":443,"kaptMarea":30381.482,
                         "privArea":"18209.93","bjdCode":"4713025631"}"""));

        assertThat(client.fetchBasicInfo("A78090101")).isEqualTo(new KaptBasicInfo(
                "경상북도 경주시 건천읍 대곡용명길 27", 443, new BigDecimal("18209.93")));
    }

    @Test
    void 주소나_면적이_비어_있어도_읽는다() {
        respond("""
                {"kaptCode":"A1","kaptName":"가","doroJuso":null,"hoCnt":"","privArea":" "}""");

        assertThat(client.fetchBasicInfo("A1")).isEqualTo(new KaptBasicInfo("", 0, BigDecimal.ZERO));
    }

    @Test
    void 숫자와_문자열로_오는_관리비를_같은_금액으로_읽는다() {
        server.expect(requestTo(Matchers.startsWith(
                        "https://kapt.example/AptCmnuseManageCostServiceV3/getHsmpLaborCostInfoV3?")))
                .andExpect(queryParam("searchDate", "202610"))
                .andRespond(json("{\"kaptCode\":\"A1\",\"kaptName\":\"가\",\"pay\":14226460,\"bonus\":0}"));
        server.expect(requestTo(Matchers.startsWith(
                        "https://kapt.example/AptCmnuseManageCostServiceV3/getHsmpCleaningCostInfoV3?")))
                .andRespond(json("""
                        {"kaptCode":"A1","kaptName":"가","cleanC":"467255","etc":"-8337305"}"""));

        assertThat(client.fetchFee("A1", OCTOBER, KaptFeeItem.LABOR))
                .isEqualTo(Map.of("pay", 14_226_460L, "bonus", 0L));
        assertThat(client.fetchFee("A1", OCTOBER, KaptFeeItem.CLEANING))
                .isEqualTo(Map.of("cleanC", 467_255L, "etc", -8_337_305L));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"kaptCode\":\"A1\",\"kaptName\":\"가\"}", "{\"kaptCode\":\"A1\",\"pay\":\"비공개\"}", "null", "\"\"",
            "{\"kaptCode\":\"A1\",\"pay\":1234.5}", "{\"kaptCode\":\"A1\",\"pay\":\"99999999999999999999\"}"
    })
    void 금액을_읽을_수_없는_응답은_0원으로_보지_않는다(String item) {
        respond(item);

        assertThatThrownBy(() -> client.fetchFee("A1", OCTOBER, KaptFeeItem.LABOR))
                .isInstanceOf(ExternalDataRequestException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"[%s]", "{\"item\":[%s]}"})
    void 단지_목록은_배열이_바로_오거나_item_안에_와도_읽는다(String items) {
        server.expect(requestTo(Matchers.startsWith("https://kapt.example/AptListService4/getTotalAptList4?")))
                .andExpect(queryParam("pageNo", "2"))
                .andRespond(withSuccess(body("\"totalCount\":21701,\"items\":" + items.formatted("""
                        {"kaptCode":"A78090101","kaptName":"건천휴먼시아","bjdCode":"4713025631","as1":"경상북도"}""")),
                        MediaType.APPLICATION_JSON));

        assertThat(client.fetchListings(2)).isEqualTo(new KaptListingPage(21_701,
                List.of(new KaptListing("A78090101", "건천휴먼시아", "4713025631"))));
    }

    @ParameterizedTest
    @CsvSource({"22, true", "99, false"})
    void 하루_호출_제한을_다른_오류와_구분한다(String code, boolean rateLimited) {
        server.expect(requestTo(Matchers.any(String.class))).andRespond(withSuccess(
                "{\"response\":{\"header\":{\"resultCode\":\"" + code + "\",\"resultMsg\":\"ERROR\"}}}",
                MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.fetchBasicInfo("A1"))
                .isInstanceOfSatisfying(ExternalDataRequestException.class,
                        failure -> assertThat(failure.isRateLimited()).isEqualTo(rateLimited));
    }

    private void respond(String item) {
        server.expect(requestTo(Matchers.any(String.class))).andRespond(json(item));
    }

    private static ResponseCreator json(String item) {
        return withSuccess(body("\"item\":" + item), MediaType.APPLICATION_JSON);
    }

    private static String body(String content) {
        return "{\"response\":{\"body\":{" + content
                + "},\"header\":{\"resultCode\":\"00\",\"resultMsg\":\"NORMAL SERVICE.\"}}}";
    }
}
