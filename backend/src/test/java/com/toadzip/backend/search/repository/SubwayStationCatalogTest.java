package com.toadzip.backend.search.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.search.domain.SearchMatch;
import com.toadzip.backend.search.domain.SubwayStation;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;

/** 배포되는 역 목록으로 확인한다. 목록을 갱신해 이 역들이 달라지면 여기서 드러난다. */
class SubwayStationCatalogTest {

    private static final String HEADER = "stationId,name,alternativeName,lines,regionName,latitude,longitude\n";
    private final SubwayStationCatalog catalog = new SubwayStationCatalog(new ClassPathResource("station/stations.csv"));

    @ParameterizedTest
    @ValueSource(strings = {"강남", "강남역", "강남 역"})
    void 역을_붙이거나_빼도_이름이_같은_역이_맨_앞이고_이름이_이어지는_역이_뒤따른다(String query) {
        assertThat(titles(query)).startsWith("강남역").contains("강남구청역", "강남대역");
        assertThat(search(query).getFirst().description()).isEqualTo("서울특별시 강남구 · 2호선, 신분당선");
    }

    @Test
    void 환승역은_한_번만_나오고_노선을_모두_보인다() {
        assertThat(search("서면")).singleElement().satisfies(station -> {
            assertThat(station.description()).isEqualTo("부산광역시 부산진구 · 부산 1호선, 부산 2호선");
            assertThat(station.coordinate().latitude()).isBetween(new BigDecimal("35.15"), new BigDecimal("35.17"));
            assertThat(station.coordinate().longitude()).isBetween(new BigDecimal("129.05"), new BigDecimal("129.07"));
        });
    }

    @Test
    void 이름이_같은_다른_도시의_역은_따로_나오고_환승역이_앞선다() {
        assertThat(descriptions("시청")).startsWith("서울특별시 중구 · 1호선, 2호선", "부산광역시 연제구 · 부산 1호선",
                "대전광역시 서구 · 대전 1호선");
    }

    @Test
    void 이름이_같아도_갈아탈_수_없는_역은_따로_나온다() {
        assertThat(descriptions("신촌")).contains("서울특별시 서대문구 · 2호선", "서울특별시 서대문구 · 경의중앙선");
        assertThat(descriptions("양평")).contains("서울특별시 영등포구 · 5호선", "경기도 양평군 · 경의중앙선");
    }

    @ParameterizedTest
    @CsvSource({"서울시청, 시청, 서울특별시 중구", "부산시청역, 시청, 부산광역시 연제구", "대전시 시청, 시청, 대전광역시 서구",
            "광주공항, 공항, 전남광주통합특별시 광산구"})
    void 지역을_붙여_적거나_줄여_적어도_그_지역의_역만_나온다(String query, String name, String regionName) {
        assertThat(search(query)).singleElement().satisfies(station -> {
            assertThat(station.name()).isEqualTo(name);
            assertThat(station.regionName()).isEqualTo(regionName);
        });
    }

    @Test
    void 줄인_시도_이름으로_시작하는_역_이름도_입력하는_대로_찾는다() {
        assertThat(titles("인천시")).containsExactly("인천시청역");
    }

    @Test
    void 지역_이름으로_시작하는_역_이름은_다른_역으로_넓히지_않는다() {
        assertThat(titles("서울대입구")).containsExactly("서울대입구역");
    }

    @Test
    void 지역이나_노선을_함께_적으면_다른_곳의_같은_이름을_뺀다() {
        assertThat(descriptions("부산 시청역")).startsWith("부산광역시 연제구 · 부산 1호선")
                .noneMatch(description -> description.startsWith("서울") || description.startsWith("대전"));
        assertThat(descriptions("시청 2호선")).startsWith("서울특별시 중구 · 1호선, 2호선")
                .allMatch(description -> description.contains("2호선"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2호선", "강남구 2호선", "없는역이름", "역 역"})
    void 역_이름이_없는_검색어는_노선이나_지역의_모든_역을_쏟아내지_않는다(String query) {
        assertThat(search(query)).isEmpty();
    }

    @Test
    void 괄호_이름으로도_찾고_그_이름을_함께_보인다() {
        assertThat(titles("이수역")).startsWith("총신대입구역(이수)");
        assertThat(titles("총신대입구")).containsExactly("총신대입구역");
    }

    @Test
    void 잘못된_목록은_빈_검색_대신_시작을_막는다() {
        String row = "A-1,강남,,2호선,서울특별시 강남구,37.49,127.02\n";

        for (String content : List.of("name\n", HEADER + row + row, HEADER + "A-1,강남,,,서울특별시 강남구,37.49,127.02\n")) {
            assertThatThrownBy(() -> new SubwayStationCatalog(
                    new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8))))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    private List<SubwayStation> search(String query) {
        return catalog.search(SearchMatch.from(query));
    }

    private List<String> titles(String query) {
        SearchMatch match = SearchMatch.from(query);
        return catalog.search(match).stream().map(station -> station.title(match)).toList();
    }

    private List<String> descriptions(String query) {
        return search(query).stream().map(SubwayStation::description).toList();
    }
}
