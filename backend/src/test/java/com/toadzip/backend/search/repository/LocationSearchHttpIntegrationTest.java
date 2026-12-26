package com.toadzip.backend.search.repository;

import java.util.List;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.search.controller.LocationSearchController;
import com.toadzip.backend.global.exception.GlobalExceptionAdvice;
import com.toadzip.backend.search.service.LocationSearchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;

class LocationSearchHttpIntegrationTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        NaverLocationSearchRepository withoutKeys = new NaverLocationSearchRepository(RestClient.create(), "", "");
        SubwayStationCatalog catalog = new SubwayStationCatalog(new ClassPathResource("station/stations.csv"));
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new LocationSearchController(new LocationSearchService(withoutKeys, catalog)))
                .setControllerAdvice(new GlobalExceptionAdvice(List.of())).build();
    }

    @Test
    void 외부_키가_없어도_지하철역의_이름과_지역과_노선과_좌표를_반환한다() throws Exception {
        mockMvc.perform(get("/api/v1/locations/search").param("query", "강남역").param("type", "SUBWAY_STATION"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].type").value("SUBWAY_STATION"))
                .andExpect(jsonPath("$.data.items[0].title").value("강남역"))
                .andExpect(jsonPath("$.data.items[0].subtitle").value("서울특별시 강남구 · 2호선, 신분당선"))
                .andExpect(jsonPath("$.data.items[0].latitude").isNumber())
                .andExpect(jsonPath("$.data.items[0].longitude").isNumber())
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(5));
    }

    @Test
    void 지역_키가_없으면_빈_성공_대신_503을_반환한다() throws Exception {
        mockMvc.perform(get("/api/v1/locations/search").param("query", "역삼동").param("type", "REGION"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("LOCATION_SEARCH_UNAVAILABLE"));
    }
}
