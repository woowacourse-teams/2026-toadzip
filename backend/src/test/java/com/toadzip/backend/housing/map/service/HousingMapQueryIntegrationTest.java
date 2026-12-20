package com.toadzip.backend.housing.map.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.BasicRentalCondition;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.domain.HousingTypeFixtures;
import com.toadzip.backend.housing.fixture.LegacyMyHomeRentalConditions;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.dto.request.HousingComplexSearchRequest;
import com.toadzip.backend.housing.dto.response.AgencyResponse;
import com.toadzip.backend.housing.map.dto.HousingMapAggregateNodeResponse;
import com.toadzip.backend.housing.map.dto.HousingMapIndividualNodeResponse;
import com.toadzip.backend.housing.map.dto.HousingMapRepresentation;
import com.toadzip.backend.housing.map.dto.HousingMapResponse;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

@IntegrationTest
@Transactional
class HousingMapQueryIntegrationTest {

    @Autowired private WebApplicationContext context;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        // 보안 필터를 빼고 컨트롤러만 확인한다. 필터 설정이 다른 컨텍스트를 새로 띄우지 않도록 공용 컨텍스트로 만든다.
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
        // 공용 컨텍스트에서는 다른 테스트가 커밋한 단지가 남아 집계에 섞이므로, 테스트 트랜잭션 안에서 비우고 끝나면 롤백한다.
        entityManager.createNativeQuery("TRUNCATE housing_complexes CASCADE").executeUpdate();
    }

    @Test
    void 모바일은_줌_12에서_개별_단지를_표시하고_기존_요청은_집계를_유지한다() throws Exception {
        mockMvc.perform(get("/api/v2/complexes/map")
                        .param("southWestLat", "37.0").param("southWestLng", "126.0")
                        .param("northEastLat", "38.0").param("northEastLng", "128.0")
                        .param("zoom", "12.00").param("previousResolvedStage", "3")
                        .param("clusteringProfile", "MOBILE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resolvedStage").value(4))
                .andExpect(jsonPath("$.data.policyVersion").value("2026-10-23-mobile-v1"));
        mockMvc.perform(get("/api/v2/complexes/map")
                        .param("southWestLat", "37.0").param("southWestLng", "126.0")
                        .param("northEastLat", "38.0").param("northEastLng", "128.0")
                        .param("zoom", "12.00").param("previousResolvedStage", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resolvedStage").value(3));
    }

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private HousingMapQueryService clusteringService;

    @Test
    void 전국_1단계는_11개_권역과_0건을_모두_집계한다() {
        HousingComplexSearchRequest request = request(null, "30", "120", "45", "135");

        HousingMapResponse response = clusteringService.getMap(request, decimal("6.0"), null);
        List<HousingMapAggregateNodeResponse> nodes = aggregateNodes(response);

        assertEquals(1, response.resolvedStage());
        assertEquals(HousingMapRepresentation.AGGREGATE, response.representation());
        assertEquals(11, nodes.size());
        assertTrue(nodes.stream().allMatch(node -> node.uniqueComplexCount() == 0L));
    }

    @Test
    void 경기_filter는_1단계와_2단계에서_관련_상위_지역만_응답한다() {
        HousingComplexSearchRequest request = request("41", "30", "120", "45", "135");

        HousingMapResponse serviceZone = clusteringService.getMap(request, decimal("6.0"), null);
        HousingMapResponse metropolitan = clusteringService.getMap(request, decimal("8.5"), 1);

        assertEquals(List.of("SERVICE_ZONE:GYEONGGI"), aggregateGroupKeys(serviceZone));
        assertEquals(List.of("METROPOLITAN:41"), aggregateGroupKeys(metropolitan));
    }

    @ParameterizedTest
    @CsvSource({"6.0, 1", "8.5, 2", "11.0, 3"})
    void 전국_범위의_클러스터도_같은_주택형에_가격과_면적_필터를_적용한다(String zoom, int expectedStage) {
        HousingComplex matched = persistComplex("조건 일치", "41131", "37.45", "127.14");
        persistHousingType(matched, "20A", "20", 10_000_000L, 100_000L);
        persistHousingType(matched, "20B", "20", 10_000_000L, 100_000L);
        HousingComplex crossType = persistComplex("주택형 간 조건 불일치", "41135", "37.35", "127.10");
        persistHousingType(crossType, "20A", "20", 50_000_000L, 500_000L);
        persistHousingType(crossType, "60A", "60", 10_000_000L, 100_000L);
        persistComplex("주택형 없는 단지", "41131", "37.40", "127.10");
        entityManager.flush();
        HousingComplexSearchRequest request = new HousingComplexSearchRequest(
                null, "41", null, null, null, null,
                10_000_000L, 10_000_000L, 100_000L, 100_000L, decimal("20"), decimal("20"),
                null, null, null, decimal("30"), decimal("120"), decimal("45"), decimal("135"), null
        );

        HousingMapResponse response = clusteringService.getMap(request, decimal(zoom), null);

        assertEquals(expectedStage, response.resolvedStage());
        assertEquals(HousingMapRepresentation.AGGREGATE, response.representation());
        assertEquals(1L, aggregateNodes(response).stream()
                .mapToLong(HousingMapAggregateNodeResponse::uniqueComplexCount).sum());
    }

    @Test
    void 개별_단계는_viewport_안의_단지를_ID_순서와_모든_지도_필드로_반환한다() {
        HousingComplex first = persistComplex("첫 단지", "41131", "37.45", "127.14");
        HousingComplex second = persistComplex("둘째 단지", "41135", "37.45", "127.14");
        persistComplex("영역 밖 단지", "41131", "36.00", "127.14");
        entityManager.flush();
        HousingComplexSearchRequest request = request(null, "37.0", "126.0", "38.0", "128.0");

        HousingMapResponse clustering = clusteringService.getMap(request, decimal("14.0"), 3);

        assertEquals(4, clustering.resolvedStage());
        assertEquals(HousingMapRepresentation.INDIVIDUAL, clustering.representation());
        assertEquals(List.of(
                expectedIndividualNode(first.getId(), "첫 단지"),
                expectedIndividualNode(second.getId(), "둘째 단지")
        ), individualNodes(clustering));
    }

    @Test
    void 경기_filter는_31개_지역과_성남_전체_count와_0건을_함께_응답한다() {
        persistComplex("수정구 단지", "41131", "37.45", "127.14");
        persistComplex("분당구 단지", "41135", "35.00", "127.14");
        entityManager.flush();
        HousingComplexSearchRequest request = request("41", "30", "120", "45", "135");

        HousingMapResponse response = clusteringService.getMap(request, decimal("11.0"), 3);
        List<HousingMapAggregateNodeResponse> nodes = aggregateNodes(response);

        assertEquals(31, nodes.size());
        assertEquals(2L, countOf(nodes, "BASIC_REGION:41130"));
        assertEquals(0L, countOf(nodes, "BASIC_REGION:41290"));
    }

    @Test
    void 마포구_검색_후_경계가_유지되는_확대에서_양끝_단지를_모두_표시한다() {
        HousingComplex west = persistComplex("상암 단지", "11440", "37.578", "126.884");
        HousingComplex east = persistComplex("공덕 단지", "11440", "37.544", "126.955");
        entityManager.flush();
        HousingComplexSearchRequest request = request(null, "37.50", "126.70", "37.65", "127.00");

        HousingMapResponse overview = clusteringService.getMap(request, decimal("11.70"), 4);
        HousingMapResponse expanded = clusteringService.getMap(request, decimal("12.60"), overview.resolvedStage());
        HousingMapResponse zoomedOut = clusteringService.getMap(request, decimal("12.30"), expanded.resolvedStage());

        assertEquals(3, overview.resolvedStage());
        assertEquals(2L, countOf(aggregateNodes(overview), "BASIC_REGION:11440"));
        assertEquals(HousingMapRepresentation.INDIVIDUAL, expanded.representation());
        assertEquals(List.of(west.getId(), east.getId()), individualNodes(expanded).stream()
                .map(HousingMapIndividualNodeResponse::complexId).toList());
        assertEquals(expanded.nodes(), zoomedOut.nodes());
    }

    private HousingComplex persistComplex(
            String name,
            String regionCode,
            String latitude,
            String longitude
    ) {
        HousingComplex complex = HousingComplex.create(
                name, "source-" + name, RentalType.HAPPY_HOUSING, address(regionCode, latitude, longitude),
                100, AgencyCode.LH, LocalDate.of(2020, 1, 1), null, null, null,
                true, 50, null, null
        );
        entityManager.persist(complex);
        return complex;
    }

    private void persistHousingType(HousingComplex complex, String name, String area, long deposit, long rent) {
        HousingType type = HousingTypeFixtures.create(
                complex, name, decimal(area), null, 50, "https://example.com/floor-plan.png", false, null);
        LegacyMyHomeRentalConditions.apply(type, new BasicRentalCondition(
                deposit, rent, Instant.parse("2026-10-15T00:00:00Z")));
        entityManager.persist(type);
    }

    private Address address(
            String regionCode,
            String latitude,
            String longitude
    ) {
        return Address.create(
                "경기도 성남시 두꺼비로 1", "4113110100100010000", "4113110100",
                regionCode.substring(0, 2), regionCode,
                decimal(latitude), decimal(longitude)
        );
    }

    private static HousingComplexSearchRequest request(
            String regionCode,
            String southWestLatitude,
            String southWestLongitude,
            String northEastLatitude,
            String northEastLongitude
    ) {
        return new HousingComplexSearchRequest(
                null, regionCode, null, null, null, null,
                null, null, null, null, null, null, null, null, null,
                decimal(southWestLatitude), decimal(southWestLongitude),
                decimal(northEastLatitude), decimal(northEastLongitude), null
        );
    }

    private static HousingMapIndividualNodeResponse expectedIndividualNode(long complexId, String name) {
        return new HousingMapIndividualNodeResponse(
                "INDIVIDUAL", complexId, name, decimal("37.450000"), decimal("127.140000"),
                "HAPPY_HOUSING", new AgencyResponse("LH", "한국토지주택공사"),
                null, null, null, null, null, null, null
        );
    }

    private static List<HousingMapIndividualNodeResponse> individualNodes(HousingMapResponse response) {
        return response.nodes().stream()
                .map(HousingMapIndividualNodeResponse.class::cast)
                .toList();
    }

    private static List<HousingMapAggregateNodeResponse> aggregateNodes(HousingMapResponse response) {
        return response.nodes().stream()
                .map(HousingMapAggregateNodeResponse.class::cast)
                .toList();
    }

    private static List<String> aggregateGroupKeys(HousingMapResponse response) {
        return aggregateNodes(response).stream()
                .map(HousingMapAggregateNodeResponse::groupKey)
                .toList();
    }

    private static long countOf(
            List<HousingMapAggregateNodeResponse> nodes,
            String groupKey
    ) {
        return nodes.stream()
                .filter(node -> node.groupKey().equals(groupKey))
                .findFirst()
                .orElseThrow()
                .uniqueComplexCount();
    }

    private static BigDecimal decimal(String value) {
        return new BigDecimal(value);
    }
}
