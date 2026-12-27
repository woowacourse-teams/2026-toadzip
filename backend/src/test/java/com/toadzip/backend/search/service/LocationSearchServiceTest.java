package com.toadzip.backend.search.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.toadzip.backend.housing.domain.MapCoordinate;
import com.toadzip.backend.search.domain.LocationSearchType;
import com.toadzip.backend.search.domain.SubwayStation;
import com.toadzip.backend.search.dto.request.LocationSearchRequest;
import com.toadzip.backend.search.dto.response.LocationSearchItemResponse;
import com.toadzip.backend.search.exception.InvalidSearchRequestException;
import com.toadzip.backend.search.repository.LocationSearchPage;
import com.toadzip.backend.search.repository.NaverLocationSearchRepository;
import com.toadzip.backend.search.repository.SubwayStationCatalog;
import java.math.BigDecimal;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class LocationSearchServiceTest {

    private final NaverLocationSearchRepository regionRepository = mock(NaverLocationSearchRepository.class);
    private final SubwayStationCatalog stationCatalog = mock(SubwayStationCatalog.class);
    private final LocationSearchService service = new LocationSearchService(regionRepository, stationCatalog);

    @Test
    void 지역_검색은_검색어를_정규화하고_기본_페이지와_크기를_적용한다() {
        when(regionRepository.searchRegions("서울 역삼동", 0, 5)).thenReturn(new LocationSearchPage(List.of(), false, null));

        var response = service.search(new LocationSearchRequest(" 서울   역삼동 ", LocationSearchType.REGION, null, null));

        assertThat(response.page()).isZero();
        assertThat(response.size()).isEqualTo(5);
        assertThat(response.totalCount()).isNull();
        verifyNoInteractions(stationCatalog);
    }

    @Test
    void 지하철역은_외부_요청_없이_다섯개씩_끝까지_나눠_보인다() {
        when(stationCatalog.search(any())).thenReturn(IntStream.range(0, 7).mapToObj(this::station).toList());

        var first = service.search(new LocationSearchRequest("시청", LocationSearchType.SUBWAY_STATION, null, null));
        var second = service.search(new LocationSearchRequest("시청", LocationSearchType.SUBWAY_STATION, 1, null));
        var beyond = service.search(new LocationSearchRequest("시청", LocationSearchType.SUBWAY_STATION, 2, null));

        assertThat(first.items()).extracting(LocationSearchItemResponse::id).containsExactly("0", "1", "2", "3", "4");
        assertThat(first.hasNext()).isTrue();
        assertThat(first.totalCount()).isEqualTo(7);
        assertThat(second.items()).extracting(LocationSearchItemResponse::id).containsExactly("5", "6");
        assertThat(second.hasNext()).isFalse();
        assertThat(beyond.items()).isEmpty();
        assertThat(beyond.hasNext()).isFalse();
        verifyNoInteractions(regionRepository);
    }

    @Test
    void 잘못된_검색어는_찾기_전에_거부한다() {
        List<LocationSearchRequest> invalidRequests = List.of(
                new LocationSearchRequest("서", LocationSearchType.SUBWAY_STATION, 0, 5),
                new LocationSearchRequest("가".repeat(51), LocationSearchType.REGION, 0, 5)
        );
        invalidRequests.forEach(request -> assertThatThrownBy(() -> service.search(request))
                .isInstanceOf(InvalidSearchRequestException.class));
        verifyNoInteractions(regionRepository, stationCatalog);
    }

    private SubwayStation station(int index) {
        return new SubwayStation(Integer.toString(index), "시청", "", List.of("1호선"), "서울특별시 중구",
                new MapCoordinate(new BigDecimal("37.5"), new BigDecimal("127.0")));
    }
}
