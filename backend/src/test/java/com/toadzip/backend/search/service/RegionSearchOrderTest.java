package com.toadzip.backend.search.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.toadzip.backend.region.repository.CsvRegionCodeResolver;
import com.toadzip.backend.region.repository.RegionCoordinateRepository;
import com.toadzip.backend.region.repository.RegionSearchRepository;
import com.toadzip.backend.search.domain.SearchType;
import com.toadzip.backend.search.dto.request.IntegratedSearchRequest;
import com.toadzip.backend.search.dto.response.SearchResultItemResponse;
import com.toadzip.backend.search.repository.InternalSearchRepository;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

/** 배포되는 지역 목록으로 확인한다. 목록이나 표시 문구가 바뀌어 순서가 달라지면 여기서 드러난다. */
class RegionSearchOrderTest {

    private static AnnotationConfigApplicationContext context;
    private static IntegratedSearchService service;

    @BeforeAll
    static void setUp() {
        context = new AnnotationConfigApplicationContext(CsvRegionCodeResolver.class);
        var coordinates = mock(RegionCoordinateRepository.class);
        when(coordinates.findByRegionCode(any())).thenReturn(Optional.empty());
        service = new IntegratedSearchService(mock(InternalSearchRepository.class),
                context.getBean(RegionSearchRepository.class), coordinates, Clock.systemUTC());
    }

    @AfterAll
    static void tearDown() {
        context.close();
    }

    @ParameterizedTest
    @CsvSource({
            "수원, 경기도 수원시", "성남, 경기도 성남시", "안양, 경기도 안양시", "부산, 부산광역시 전체", "세종, 세종특별자치시 전체",
            "경남, 경상남도 전체", "충북, 충청북도 전체", "서울시, 서울특별시 전체", "강원도, 강원특별자치도 전체",
            "경남 창원, 경상남도 창원시", "광주시, 경기도 광주시", "제주시, 제주특별자치도 제주시"
    })
    void 검색어가_가리키는_가장_넓은_지역이_맨_앞에_나온다(String query, String expected) {
        assertThat(titles(query)).first().isEqualTo(expected);
    }

    @Test
    void 줄여_적은_시도는_정식_이름과_같은_결과를_낸다() {
        assertThat(titles("경남")).isEqualTo(titles("경상남도"));
    }

    private static List<String> titles(String query) {
        var request = new IntegratedSearchRequest(query, false, 0, 15, List.of(), List.of(), null, SearchType.REGION);
        return service.search(request).regions().stream().map(SearchResultItemResponse::title).toList();
    }
}
