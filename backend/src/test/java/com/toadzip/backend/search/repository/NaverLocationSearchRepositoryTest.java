package com.toadzip.backend.search.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.toadzip.backend.search.exception.LocationSearchUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class NaverLocationSearchRepositoryTest {

    private MockRestServiceServer mapsServer;
    private RestClient mapsClient;
    private NaverLocationSearchRepository repository;

    @BeforeEach
    void setUp() {
        RestClient.Builder mapsBuilder = RestClient.builder().baseUrl("https://maps.apigw.ntruss.com");
        mapsServer = MockRestServiceServer.bindTo(mapsBuilder).build();
        mapsClient = mapsBuilder.build();
        repository = new NaverLocationSearchRepository(mapsClient, "maps-id", "maps-key");
    }

    @Test
    void 읍면동은_Maps_주소_검색을_사용하고_번지나_건물_좌표를_제외한다() {
        mapsServer.expect(request -> {
            assertThat(request.getURI().getHost()).isEqualTo("maps.apigw.ntruss.com");
            assertThat(request.getURI().getPath()).isEqualTo("/map-geocode/v2/geocode");
            assertThat(request.getURI().getRawQuery()).contains("page=1", "count=5");
        }).andExpect(header("x-ncp-apigw-api-key-id", "maps-id"))
                .andExpect(header("x-ncp-apigw-api-key", "maps-key"))
                .andExpect(header("Accept", "application/json"))
                .andRespond(withSuccess(regions("", "1"), MediaType.APPLICATION_JSON));

        LocationSearchPage result = repository.searchRegions("역삼동", 0, 5);

        assertThat(result.items()).hasSize(1);
        assertThat(result.items().getFirst().title()).isEqualTo("서울특별시 강남구 역삼동");
        assertThat(result.items().getFirst().coordinate().longitude()).isEqualByComparingTo("127.03");
        assertThat(result.totalCount()).isNull();
        assertThat(result.hasNext()).isFalse();
        mapsServer.verify();
    }

    @Test
    void 지역_페이지는_일부터_요청하고_후처리_전_전체_건수로_더보기를_계산한다() {
        mapsServer.expect(request -> assertThat(request.getURI().getRawQuery()).contains("page=2", "%2B", "%26"))
                .andRespond(withSuccess(regions("", "1").replace("\"totalCount\":2", "\"totalCount\":12"),
                        MediaType.APPLICATION_JSON));

        assertThat(repository.searchRegions("역삼동 + &", 1, 5).hasNext()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ROAD_NAME", "BUILDING_NUMBER", "BUILDING_NAME", "LAND_NUMBER"})
    void 상세_주소_요소가_있으면_지역_대표_좌표로_사용하지_않는다(String type) {
        mapsServer.expect(request -> { }).andRespond(withSuccess(
                regions("123", "1").replace("LAND_NUMBER", type), MediaType.APPLICATION_JSON));

        assertThat(repository.searchRegions("역삼동", 0, 5).items()).isEmpty();
    }

    @Test
    void 빈_결과는_성공한_빈_마지막_페이지다() {
        mapsServer.expect(request -> { }).andRespond(withSuccess(
                "{\"status\":\"OK\",\"meta\":{\"totalCount\":0},\"addresses\":[]}", MediaType.APPLICATION_JSON));

        LocationSearchPage result = repository.searchRegions("없는지역", 0, 5);

        assertThat(result.items()).isEmpty();
        assertThat(result.hasNext()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"' ', maps-key", "maps-id, ' '"})
    void 인증_정보가_하나라도_없으면_외부_요청_없이_실패한다(String apiKeyId, String apiKey) {
        NaverLocationSearchRepository unconfigured = new NaverLocationSearchRepository(mapsClient, apiKeyId, apiKey);

        assertThatThrownBy(() -> unconfigured.searchRegions("역삼동", 0, 5))
                .isInstanceOf(LocationSearchUnavailableException.class);
        mapsServer.verify();
    }

    @Test
    void 외부_인증_실패는_빈_성공으로_위장하거나_응답_원문을_노출하지_않는다() {
        mapsServer.expect(request -> { }).andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                .body("sensitive upstream body"));

        assertThatThrownBy(() -> repository.searchRegions("역삼동", 0, 5))
                .isInstanceOf(LocationSearchUnavailableException.class).hasMessageNotContaining("sensitive");
    }

    @Test
    void HTTP_성공이어도_Maps_상태가_실패면_외부_오류로_처리한다() {
        mapsServer.expect(request -> { }).andRespond(withSuccess(
                regions("", "1").replace("\"OK\"", "\"SYSTEM_ERROR\""), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> repository.searchRegions("역삼동", 0, 5))
                .isInstanceOf(LocationSearchUnavailableException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"181", "not-a-coordinate"})
    void 잘못된_좌표는_지도에서_사용하지_않고_외부_오류로_처리한다(String longitude) {
        mapsServer.expect(request -> { }).andRespond(withSuccess(
                regions("", "1").replace("127.03", longitude), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> repository.searchRegions("역삼동", 0, 5))
                .isInstanceOf(LocationSearchUnavailableException.class);
    }

    @Test
    void 잘못된_응답_구조를_빈_성공으로_처리하지_않는다() {
        mapsServer.expect(request -> { }).andRespond(withSuccess("{\"status\":\"OK\",\"addresses\":[]}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> repository.searchRegions("역삼동", 0, 5))
                .isInstanceOf(LocationSearchUnavailableException.class);
    }

    private String regions(String firstLandNumber, String secondLandNumber) {
        return """
                {"status":"OK","meta":{"totalCount":2,"page":1,"count":2},"addresses":[%s,%s]}
                """.formatted(region(firstLandNumber), region(secondLandNumber));
    }

    private String region(String landNumber) {
        return """
                {"jibunAddress":"서울특별시 강남구 역삼동","roadAddress":"","addressElements":[
                  {"types":["SIDO"],"longName":"서울특별시"},
                  {"types":["SIGUGUN"],"longName":"강남구"},
                  {"types":["DONGMYUN"],"longName":"역삼동"},
                  {"types":["RI"],"longName":""},
                  {"types":["LAND_NUMBER"],"longName":"%s"}
                ],"x":"127.03","y":"37.5"}
                """.formatted(landNumber);
    }
}
