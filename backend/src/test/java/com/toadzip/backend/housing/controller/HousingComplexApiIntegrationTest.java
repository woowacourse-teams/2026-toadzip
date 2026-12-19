package com.toadzip.backend.housing.controller;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.toadzip.backend.announcement.complex.domain.AgencyComplex;
import com.toadzip.backend.announcement.complex.domain.ComplexLinkMethod;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.domain.ReceptionPlace;
import com.toadzip.backend.announcement.domain.RecruitmentType;
import com.toadzip.backend.announcement.supply.domain.SupplyCategory;
import com.toadzip.backend.announcement.supply.domain.SupplyRow;
import com.toadzip.backend.announcement.supply.domain.SupplyRowSeed;
import com.toadzip.backend.announcement.supply.domain.SupplySheetSeed;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.BasicRentalCondition;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.domain.HousingTypeFixtures;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.fixture.LegacyMyHomeRentalConditions;
import com.toadzip.backend.housing.query.domain.ComplexSort;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "spring.main.web-application-type=servlet")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@Import(HousingComplexApiIntegrationTest.FixedClockConfiguration.class)
class HousingComplexApiIntegrationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 8, 27);

    private static final String SOUTH_WEST_LATITUDE = "37.400000";

    private static final String SOUTH_WEST_LONGITUDE = "126.800000";

    private static final String NORTH_EAST_LATITUDE = "37.600000";

    private static final String NORTH_EAST_LONGITUDE = "127.100000";

    private static final String SEARCH_SOUTH_WEST_LATITUDE = "35.000000";

    private static final String SEARCH_SOUTH_WEST_LONGITUDE = "126.700000";

    private static final String SEARCH_NORTH_EAST_LATITUDE = "35.500000";

    private static final String SEARCH_NORTH_EAST_LONGITUDE = "127.200000";

    private static final int MAX_FILTERED_LIST_PAGES = 10;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private MockMvc mockMvc;

    private HousingComplex boundaryComplex;

    private HousingComplex insideComplex;

    private HousingComplex sameDateComplex;

    private HousingComplex outsideComplex;

    private HousingType firstInsideType;

    private HousingType secondInsideType;

    private Announcement correction;

    private HousingComplex matchingFirstComplex;

    private HousingComplex matchingSecondComplex;

    private HousingComplex matchingThirdComplex;

    private HousingComplex filterExcludedComplex;

    private Map<FullFilterSentinel, HousingComplex> fullFilterSentinels;

    private HousingComplex firstNullSortComplex;

    private HousingComplex secondNullSortComplex;

    @BeforeEach
    void setUpFixture() {
        boundaryComplex = persistComplex("남서 경계 단지", SOUTH_WEST_LATITUDE, SOUTH_WEST_LONGITUDE);
        sameDateComplex = persistComplex("동일 게시일 단지", "37.450000", "126.850000");
        insideComplex = persistComplex("경계 안 단지", "37.500000", "126.900000");
        outsideComplex = persistComplex("경계 밖 단지", "37.700000", "126.900000");

        HousingType boundaryType = persistHousingType(
                boundaryComplex,
                "29A",
                "29.00",
                "35.00",
                "https://example.com/29a.png",
                false,
                "70000"
        );
        HousingType sameDateType = persistHousingType(
                sameDateComplex,
                "33A",
                "33.00",
                "39.00",
                "https://example.com/33a.png",
                false,
                "90000"
        );
        firstInsideType = persistHousingType(
                insideComplex,
                "36A",
                "36.12",
                "41.10",
                "https://example.com/36a.png",
                false,
                "100000"
        );
        secondInsideType = persistHousingType(
                insideComplex,
                "44B",
                "44.87",
                "51.10",
                "https://example.com/44b.png",
                true,
                "120000"
        );

        persistCorrectionChain(sameDateType);
        LegacyMyHomeRentalConditions.apply(firstInsideType, new BasicRentalCondition(
                10_000_000L, 100_000L, Instant.parse("2026-10-07T00:00:00Z")));
        LegacyMyHomeRentalConditions.apply(secondInsideType, new BasicRentalCondition(
                30_000_000L, 300_000L, Instant.parse("2026-10-07T00:00:00Z")));
        persistCancellationChain(boundaryType);
        persistEndedLeaf();
        persistUnmatchedCurrentRow();
        persistSearchFixture();
        entityManager.flush();
    }

    @Test
    void 모집공고가_없어도_주택형_기본_금액과_수집시각을_반환한다() throws Exception {
        HousingType type = HousingTypeFixtures.createFromAnnouncement(
                outsideComplex, "8:3147381019:11110101001000100004:행복주택3:59A5:59.97-1:",
                "59A", new BigDecimal("59.97"), null, null);
        LegacyMyHomeRentalConditions.apply(type, new BasicRentalCondition(
                31_650_000L, 0L, Instant.parse("2026-10-05T10:40:16Z")));
        entityManager.persist(type);
        entityManager.flush();

        mockMvc.perform(get("/api/v1/complexes/{id}", outsideComplex.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.housingTypes[0].basicRentalCondition.deposit").value(31_650_000))
                .andExpect(jsonPath("$.data.housingTypes[0].basicRentalCondition.monthlyRent").value(0))
                .andExpect(jsonPath("$.data.housingTypes[0].basicRentalCondition.source").value("MYHOME"))
                .andExpect(jsonPath("$.data.housingTypes[0].basicRentalCondition.sourceUrl").value(
                        "https://www.myhome.go.kr/hws/portal/sch/selectRentalHouseInfoDetail.do"
                                + "?hsmpSn=31473810&suplyTy=09&rthousSe=C"))
                .andExpect(jsonPath("$.data.housingTypes[0].basicRentalCondition.collectedAt")
                        .value("2026-10-05T10:40:16Z"))
                .andExpect(jsonPath("$.data.housingTypes[0].totalHouseholdCount").value(nullValue()))
                .andExpect(jsonPath("$.data.housingTypes[0].currentSupplyConditions").isEmpty());
    }

    @Test
    void PDF_보정이_공고_값으로_바꾼_기본_금액은_출처를_공고문으로_마이홈_링크_없이_공고일과_함께_반환한다() throws Exception {
        HousingType type = HousingTypeFixtures.createFromAnnouncement(
                outsideComplex, "8:3147381019:11110101001000100004:행복주택3:59A5:59.97-1:",
                "59A", new BigDecimal("59.97"), null, null);
        LegacyMyHomeRentalConditions.apply(type, new BasicRentalCondition(
                31_650_000L, 0L, Instant.parse("2026-10-05T10:40:16Z")));
        type.observeAnnouncement(new HousingType.AnnouncementValues(null, null, null, 32_000_000L, 10_000L),
                Instant.parse("2026-10-20T15:00:00Z"));
        entityManager.persist(type);
        entityManager.flush();

        mockMvc.perform(get("/api/v1/complexes/{id}", outsideComplex.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.housingTypes[0].basicRentalCondition.deposit").value(32_000_000))
                .andExpect(jsonPath("$.data.housingTypes[0].basicRentalCondition.source").value("ANNOUNCEMENT"))
                .andExpect(jsonPath("$.data.housingTypes[0].basicRentalCondition.sourceUrl").value(nullValue()))
                .andExpect(jsonPath("$.data.housingTypes[0].basicRentalCondition.collectedAt")
                        .value("2026-10-20T15:00:00Z"));
    }

    @Test
    void 같은_단지의_주택형도_원래_마이홈_단지별_출처로_연결한다() throws Exception {
        for (String complexNumber : List.of("31473810", "31473811")) {
            HousingType type = HousingTypeFixtures.createFromAnnouncement(outsideComplex,
                    "8:" + complexNumber + "-1:4:국민임대3:59A5:59.97-1:",
                    "59A", new BigDecimal("59.97"), null, null);
            LegacyMyHomeRentalConditions.apply(type, new BasicRentalCondition(
                    10_000_000L, 100_000L, Instant.parse("2026-10-05T10:40:16Z")));
            entityManager.persist(type);
        }
        entityManager.flush();

        mockMvc.perform(get("/api/v1/complexes/{id}", outsideComplex.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.housingTypes[0].basicRentalCondition.sourceUrl").value(
                        "https://www.myhome.go.kr/hws/portal/sch/selectRentalHouseInfoDetail.do"
                                + "?hsmpSn=31473810&suplyTy=02&rthousSe=C"))
                .andExpect(jsonPath("$.data.housingTypes[1].basicRentalCondition.sourceUrl").value(
                        "https://www.myhome.go.kr/hws/portal/sch/selectRentalHouseInfoDetail.do"
                                + "?hsmpSn=31473811&suplyTy=02&rthousSe=C"));
    }

    @Test
    void 단지_전체_세대수와_LH_주택형_세대수를_분리해_반환한다() throws Exception {
        firstInsideType.enrichHouseholdCount(37);
        entityManager.flush();

        mockMvc.perform(get("/api/v1/complexes/{id}", insideComplex.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalHouseholdCount").value(insideComplex.getTotalHouseholdCount()))
                .andExpect(jsonPath("$.data.housingTypes[0].totalHouseholdCount").value(37));
    }

    @Test
    void 지역_목록은_지도_좌표_없이_해당_지역_전체를_커서로_조회한다() throws Exception {
        List<Long> ids = new ArrayList<>();
        String cursor = null;
        for (int page = 0; page < 10; page++) {
            MockHttpServletRequestBuilder request = get("/api/v1/complexes")
                    .param("regionCode", "11140")
                    .param("agencyCodes", "LH")
                    .param("size", "2");
            if (cursor != null) {
                request.param("cursor", cursor);
            }
            String body = mockMvc.perform(request)
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            ids.addAll(readComplexIds(body));
            cursor = JsonPath.read(body, "$.data.nextCursor");
            if (!JsonPath.<Boolean>read(body, "$.data.hasNext")) {
                break;
            }
        }
        assertEquals(Set.of(boundaryComplex.getId(), insideComplex.getId(),
                sameDateComplex.getId(), outsideComplex.getId()), new HashSet<>(ids));
        assertEquals(ids.size(), new HashSet<>(ids).size());
        assertNull(cursor);
    }

    @Test
    void 읍면동_목록은_같은_구의_다른_동을_제외한다() throws Exception {
        entityManager.flush();
        entityManager.createNativeQuery("UPDATE housing_complexes SET legal_dong_code = '1114010200' WHERE id = :id")
                .setParameter("id", outsideComplex.getId()).executeUpdate();
        var result = mockMvc.perform(get("/api/v1/complexes").param("regionCode", "1114010100"))
                .andExpect(status().isOk()).andReturn();
        assertEquals(Set.of(boundaryComplex.getId(), insideComplex.getId(), sameDateComplex.getId()),
                new HashSet<>(readComplexIds(result.getResponse().getContentAsString())));
    }

    @Test
    void 읍면동_검색은_공개_단지들의_위치로_지도_이동_좌표를_제공한다() throws Exception {
        mockMvc.perform(get("/api/v1/search").param("query", "서울특별시 중구 무교동").param("type", "REGION"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.regions[0].regionCode").value("1114010100"))
                .andExpect(jsonPath("$.data.regions[0].latitude").isNumber())
                .andExpect(jsonPath("$.data.regions[0].longitude").isNumber());
    }

    @Test
    void 읍_지역_목록은_소속_리의_단지를_포함한다() throws Exception {
        entityManager.flush();
        entityManager.createNativeQuery("UPDATE housing_complexes SET legal_dong_code = '4182025021', "
                + "province_code = '41', city_county_district_code = '41820' WHERE id = :id")
                .setParameter("id", insideComplex.getId()).executeUpdate();
        var result = mockMvc.perform(get("/api/v1/complexes").param("regionCode", "4182025000"))
                .andExpect(status().isOk()).andReturn();
        assertEquals(List.of(insideComplex.getId()), readComplexIds(result.getResponse().getContentAsString()));
    }

    @Test
    void 지역만_보낸_지도와_일부_좌표만_보낸_목록은_거절한다() throws Exception {
        mockMvc.perform(get("/api/v1/complexes/map").param("regionCode", "11140"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/complexes").param("regionCode", "11140")
                        .param("southWestLat", "37.4"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/complexes"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 같은_전체_검색조건의_목록과_지도는_같은_단지_ID_집합을_반환한다() throws Exception {
        List<Long> listIds = fetchEveryFilteredListPage();
        List<Long> mapIds = fetchFilteredMapIds();

        Set<Long> expectedIds = Set.of(
                matchingFirstComplex.getId(),
                matchingSecondComplex.getId(),
                matchingThirdComplex.getId()
        );
        Set<Long> sentinelIds = fullFilterSentinels.values().stream()
                .map(HousingComplex::getId)
                .collect(Collectors.toSet());

        assertEquals(expectedIds, new HashSet<>(listIds));
        assertEquals(expectedIds, new HashSet<>(mapIds));
        assertEquals(List.of(
                matchingFirstComplex.getId(),
                matchingSecondComplex.getId(),
                matchingThirdComplex.getId()
        ), mapIds);
        assertTrue(listIds.stream().noneMatch(sentinelIds::contains));
        assertTrue(mapIds.stream().noneMatch(sentinelIds::contains));
    }

    @ParameterizedTest
    @EnumSource(ComplexSort.class)
    void 다섯_정렬은_동률과_null을_포함한_HTTP_두_페이지를_중복과_누락_없이_잇는다(
            ComplexSort sort
    ) throws Exception {
        MvcResult firstPage = mockMvc.perform(sortRequest(sort, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(3))
                .andExpect(jsonPath("$.data.hasNext").value(true))
                .andExpect(jsonPath("$.data.nextCursor").isNotEmpty())
                .andReturn();
        String firstBody = firstPage.getResponse().getContentAsString();
        List<Long> firstIds = readComplexIds(firstBody);
        String cursor = JsonPath.read(firstBody, "$.data.nextCursor");

        MvcResult secondPage = mockMvc.perform(sortRequest(sort, cursor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.hasNext").value(false))
                .andExpect(jsonPath("$.data.nextCursor").value(nullValue()))
                .andReturn();
        List<Long> secondIds = readComplexIds(secondPage.getResponse().getContentAsString());

        Set<Long> overlap = new HashSet<>(firstIds);
        overlap.retainAll(secondIds);
        List<Long> allIds = new ArrayList<>(firstIds);
        allIds.addAll(secondIds);
        assertTrue(overlap.isEmpty());
        assertEquals(expectedSortOrder(sort), allIds);
        assertEquals(searchFixtureIds(), new HashSet<>(allIds));
    }

    @Test
    void v1_최신공고_커서_HTTP_요청은_성공하고_다음_커서를_v2로_발급한다() throws Exception {
        String legacyCursor = encodedCursor(
                "v1|" + TODAY.minusDays(1) + "|" + filterExcludedComplex.getId()
        );

        MvcResult response = mockMvc.perform(sortRequest(ComplexSort.LATEST_ANNOUNCEMENT, legacyCursor, "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].complexId").value(matchingFirstComplex.getId()))
                .andExpect(jsonPath("$.data.hasNext").value(true))
                .andExpect(jsonPath("$.data.nextCursor").isNotEmpty())
                .andReturn();

        String nextCursor = JsonPath.read(response.getResponse().getContentAsString(), "$.data.nextCursor");
        String payload = new String(Base64.getUrlDecoder().decode(nextCursor), StandardCharsets.UTF_8);
        assertTrue(payload.startsWith("v2|LATEST_ANNOUNCEMENT|"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidRequestCases")
    void 의미가_잘못된_검색값은_정확한_INVALID_REQUEST_계약으로_반환한다(HttpErrorCase errorCase)
            throws Exception {
        assertHttpError(
                requestFor("/api/v1/complexes", errorCase),
                "INVALID_REQUEST",
                "단지 조회 요청값이 올바르지 않습니다.",
                errorCase.expectedField()
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("constraintViolationCases")
    void 제약을_어긴_검색값은_field와_reason이_있는_VALIDATION_FAILED로_반환한다(ConstraintCase constraintCase)
            throws Exception {
        MockHttpServletRequestBuilder request = get("/api/v1/complexes");
        addDefaultBounds(request);
        for (int index = 0; index < constraintCase.parameterPairs().size(); index += 2) {
            request.param(constraintCase.parameterPairs().get(index), constraintCase.parameterPairs().get(index + 1));
        }

        mockMvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("요청값이 올바르지 않습니다."))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value(constraintCase.field()))
                .andExpect(jsonPath("$.errors[0].reason").value(constraintCase.reason()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidRegionCases")
    void 잘못된_지역_코드는_정확한_INVALID_REGION_CODE_계약으로_반환한다(HttpErrorCase errorCase)
            throws Exception {
        assertHttpError(
                requestFor("/api/v1/complexes", errorCase),
                "INVALID_REGION_CODE",
                "지역 코드를 확인해 주세요.",
                errorCase.expectedField()
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("malformedBindingCases")
    void 변환할_수_없는_검색값은_정확한_VALIDATION_FAILED와_field를_반환한다(HttpErrorCase errorCase)
            throws Exception {
        assertHttpError(
                requestFor("/api/v1/complexes", errorCase),
                "VALIDATION_FAILED",
                "요청값이 올바르지 않습니다.",
                errorCase.expectedField()
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidCursorCases")
    void 잘못된_커서는_정확한_INVALID_CURSOR_계약으로_반환한다(HttpErrorCase errorCase)
            throws Exception {
        assertHttpError(
                requestFor("/api/v1/complexes", errorCase),
                "INVALID_CURSOR",
                "단지 조회 커서가 올바르지 않습니다.",
                errorCase.expectedField()
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidBoundsCases")
    void 잘못된_지도_경계는_정확한_INVALID_MAP_BOUNDS_계약으로_반환한다(HttpErrorCase errorCase)
            throws Exception {
        assertHttpError(
                requestFor("/api/v2/complexes/map", errorCase).param("zoom", "14.00"),
                "INVALID_MAP_BOUNDS",
                "지도 범위 좌표가 올바르지 않습니다.",
                errorCase.expectedField()
        );
    }

    @Test
    void 잘못된_bounds는_filter와_cursor_오류보다_먼저_INVALID_MAP_BOUNDS로_반환한다() throws Exception {
        assertHttpError(
                get("/api/v1/complexes")
                        .param("keyword", " ")
                        .param("cursor", "bad!")
                        .param("southWestLng", SOUTH_WEST_LONGITUDE)
                        .param("northEastLat", NORTH_EAST_LATITUDE)
                        .param("northEastLng", NORTH_EAST_LONGITUDE),
                "INVALID_MAP_BOUNDS",
                "지도 범위 좌표가 올바르지 않습니다.",
                null
        );
    }

    @Test
    void 지도는_경계를_포함하고_영역_밖을_제외해_ID_순으로_모두_반환한다() throws Exception {
        mockMvc.perform(get("/api/v2/complexes/map").param("zoom", "14.00")
                        .param("southWestLat", SOUTH_WEST_LATITUDE)
                        .param("southWestLng", SOUTH_WEST_LONGITUDE)
                        .param("northEastLat", NORTH_EAST_LATITUDE)
                        .param("northEastLng", NORTH_EAST_LONGITUDE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resolvedStage").value(4))
                .andExpect(jsonPath("$.data.representation").value("INDIVIDUAL"))
                .andExpect(jsonPath("$.data.nodes.length()").value(3))
                .andExpect(jsonPath("$.data.nodes[*].complexId", contains(
                        boundaryComplex.getId().intValue(),
                        sameDateComplex.getId().intValue(),
                        insideComplex.getId().intValue()
                )))
                .andExpect(jsonPath("$.data.nodes[*].complexId", not(hasItem(outsideComplex.getId().intValue()))))
                .andExpect(jsonPath("$.data.nodes[0].latitude").value(37.400000))
                .andExpect(jsonPath("$.data.nodes[0].longitude").value(126.800000))
                .andExpect(jsonPath("$.data.nextCursor").doesNotExist())
                .andExpect(jsonPath("$.data.hasNext").doesNotExist());
    }

    @Test
    void 목록은_정정_leaf를_대표로_삼고_커서_다음_페이지와_겹치지_않는다() throws Exception {
        MvcResult firstPage = mockMvc.perform(get("/api/v1/complexes")
                        .param("size", "1")
                        .param("southWestLat", SOUTH_WEST_LATITUDE)
                        .param("southWestLng", SOUTH_WEST_LONGITUDE)
                        .param("northEastLat", NORTH_EAST_LATITUDE)
                        .param("northEastLng", NORTH_EAST_LONGITUDE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].complexId").value(insideComplex.getId()))
                .andExpect(jsonPath("$.data.items[0].regionName").value("서울특별시 중구"))
                .andExpect(jsonPath("$.data.items[0].representativeAnnouncement.announcementId")
                        .value(correction.getId()))
                .andExpect(jsonPath("$.data.items[0].representativeAnnouncement.publicationType")
                        .value("CORRECTION"))
                .andExpect(jsonPath("$.data.items[0].depositMin").value(10000000))
                .andExpect(jsonPath("$.data.items[0].depositMax").value(30000000))
                .andExpect(jsonPath("$.data.items[0].monthlyRentMin").value(100000))
                .andExpect(jsonPath("$.data.items[0].monthlyRentMax").value(300000))
                .andExpect(jsonPath("$.data.hasNext").value(true))
                .andExpect(jsonPath("$.data.nextCursor").isNotEmpty())
                .andReturn();

        String firstBody = firstPage.getResponse().getContentAsString();
        String nextCursor = JsonPath.read(firstBody, "$.data.nextCursor");
        Integer firstComplexId = JsonPath.read(firstBody, "$.data.items[0].complexId");

        MvcResult secondPage = mockMvc.perform(get("/api/v1/complexes")
                        .param("cursor", nextCursor)
                        .param("size", "1")
                        .param("southWestLat", SOUTH_WEST_LATITUDE)
                        .param("southWestLng", SOUTH_WEST_LONGITUDE)
                        .param("northEastLat", NORTH_EAST_LATITUDE)
                        .param("northEastLng", NORTH_EAST_LONGITUDE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].complexId").value(sameDateComplex.getId()))
                .andExpect(jsonPath("$.data.items[0].representativeAnnouncement.announcementId")
                        .value(correction.getId()))
                .andExpect(jsonPath("$.data.hasNext").value(true))
                .andExpect(jsonPath("$.data.nextCursor").isNotEmpty())
                .andReturn();

        String secondBody = secondPage.getResponse().getContentAsString();
        Integer secondComplexId = JsonPath.read(secondBody, "$.data.items[0].complexId");
        assertNotEquals(firstComplexId, secondComplexId);

        String secondCursor = JsonPath.read(secondBody, "$.data.nextCursor");
        mockMvc.perform(get("/api/v1/complexes")
                        .param("cursor", secondCursor)
                        .param("size", "1")
                        .param("southWestLat", SOUTH_WEST_LATITUDE)
                        .param("southWestLng", SOUTH_WEST_LONGITUDE)
                        .param("northEastLat", NORTH_EAST_LATITUDE)
                        .param("northEastLng", NORTH_EAST_LONGITUDE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].complexId").value(boundaryComplex.getId()))
                .andExpect(jsonPath("$.data.items[0].representativeAnnouncement").value(nullValue()))
                .andExpect(jsonPath("$.data.hasNext").value(false))
                .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
    }

    @Test
    void 상세는_좌표와_정렬된_주택형_정정_leaf의_현재_공급조건만_반환한다() throws Exception {
        mockMvc.perform(get("/api/v1/complexes/{complexId}", insideComplex.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.depositMin").value(10000000))
                .andExpect(jsonPath("$.data.depositMax").value(30000000))
                .andExpect(jsonPath("$.data.monthlyRentMin").value(100000))
                .andExpect(jsonPath("$.data.monthlyRentMax").value(300000))
                .andExpect(jsonPath("$.data.address.regionName").value("서울특별시 중구"))
                .andExpect(jsonPath("$.data.address.latitude").value(37.500000))
                .andExpect(jsonPath("$.data.address.longitude").value(126.900000))
                .andExpect(jsonPath("$.data.housingTypes.length()").value(2))
                .andExpect(jsonPath("$.data.housingTypes[*].housingTypeId", contains(
                        firstInsideType.getId().intValue(),
                        secondInsideType.getId().intValue()
                )))
                .andExpect(jsonPath("$.data.housingTypes[0].currentSupplyConditions.length()").value(2))
                .andExpect(jsonPath("$.data.housingTypes[0].currentSupplyConditions[0].target").value("대학생"))
                .andExpect(jsonPath("$.data.housingTypes[0].currentSupplyConditions[0].deposit")
                        .value(10000000))
                .andExpect(jsonPath("$.data.housingTypes[0].currentSupplyConditions[0].monthlyRent")
                        .value(100000))
                .andExpect(jsonPath("$.data.housingTypes[0].currentSupplyConditions[0].postedDate")
                        .value(TODAY.minusDays(1).toString()))
                .andExpect(jsonPath("$.data.housingTypes[0].currentSupplyConditions[1].target").value("청년"))
                .andExpect(jsonPath("$.data.housingTypes[0].currentSupplyConditions[1].deposit")
                        .value(20000000))
                .andExpect(jsonPath("$.data.housingTypes[1].currentSupplyConditions.length()").value(1))
                .andExpect(jsonPath("$.data.housingTypes[1].currentSupplyConditions[0].target")
                        .value("신혼부부"))
                .andExpect(jsonPath("$.data.housingTypes[1].currentSupplyConditions[0].deposit")
                        .value(30000000))
                .andExpect(jsonPath("$.data.housingTypes[1].currentSupplyConditions[0].monthlyRent")
                        .value(300000))
                .andExpect(jsonPath("$.data.housingTypes[1].currentSupplyConditions[0].convertibleDeposit")
                        .value(3000000))
                .andExpect(jsonPath("$.data.currentAnnouncements.length()").value(1))
                .andExpect(jsonPath("$.data.currentAnnouncements[0].announcementId").value(correction.getId()))
                .andExpect(jsonPath("$.data.currentAnnouncements[0].publicationType").value("CORRECTION"))
                .andExpect(jsonPath("$.data.currentAnnouncements[0].actualCompetitionRate").value(2.5))
                .andExpect(jsonPath("$.data.currentAnnouncements[0].targets", contains(
                        "대학생",
                        "청년",
                        "신혼부부"
                )))
                .andExpect(content().string(not(containsString("정정 전 대상"))))
                .andExpect(content().string(not(containsString("취소 전 대상"))))
                .andExpect(content().string(not(containsString("취소 공고 대상"))))
                .andExpect(content().string(not(containsString("종료 대상"))))
                .andExpect(content().string(not(containsString("미매칭 대상"))));
    }

    @Test
    void 관리자가_한_단지의_공급행을_모두_제외하면_그_단지는_모집중과_지도에서_빠지고_다른_단지는_남는다() throws Exception {
        HousingComplex kept = persistComplex("제외 시험 남는 단지", "36.000000", "127.000000");
        HousingComplex excluded = persistComplex("제외 시험 빠지는 단지", "36.010000", "127.010000");
        Announcement announcement = persistAnnouncement(null, "ORIGINAL", "exclusion", TODAY.minusDays(3),
                TODAY.minusDays(1), TODAY.plusDays(3));
        persistSupplyRow(announcement, kept, persistHousingType(kept, "26A", "26.00", "30.00",
                "https://example.com/kept.png", false, "0"),
                "exclusion-kept", 0);
        HousingType excludedType = persistHousingType(excluded, "36A", "36.00", "40.00",
                "https://example.com/excluded.png", false, "0");
        SupplyRow first = persistSupplyRow(announcement, excluded, excludedType, "exclusion-first", 1);
        SupplyRow second = persistSupplyRow(announcement, excluded, excludedType, "exclusion-second", 2);
        entityManager.flush();
        entityManager.createNativeQuery("UPDATE supply_rows SET admin_excluded = true WHERE id IN (:ids)")
                .setParameter("ids", List.of(first.getId(), second.getId())).executeUpdate();
        entityManager.clear();

        assertRecruitingOnMap(kept.getId());
        mockMvc.perform(get("/api/v1/complexes/{id}", kept.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentAnnouncements[*].announcementId",
                        contains(announcement.getId().intValue())));
        mockMvc.perform(get("/api/v1/complexes/{id}", excluded.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentAnnouncements").isEmpty());
    }

    @Test
    void 공급행이_없는_확정_전_공고도_단지에_이어진_준비_단지로_단지_상세와_지도에_보인다() throws Exception {
        HousingComplex complex = persistComplex("공급행 없는 공고 단지", "36.000000", "127.000000");
        Announcement announcement = persistAnnouncement(null, "ORIGINAL", "no-rows", TODAY.minusDays(3),
                TODAY.minusDays(1), TODAY.plusDays(3));
        AgencyComplex link = AgencyComplex.observe(announcement, "공고문 단지", null, null);
        link.linkBySource(complex, ComplexLinkMethod.AUTO, "refiner", Instant.parse("2026-08-01T00:00:00Z"));
        entityManager.persist(link);
        entityManager.flush();

        assertRecruitingOnMap(complex.getId());
        mockMvc.perform(get("/api/v1/complexes/{id}", complex.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentAnnouncements[*].announcementId",
                        contains(announcement.getId().intValue())));
    }

    /** 위도 36 부근의 시험 단지 중 이 단지만 모집중으로 지도에 보인다. */
    private void assertRecruitingOnMap(long complexId) throws Exception {
        mockMvc.perform(get("/api/v2/complexes/map").param("zoom", "18.00")
                        .param("southWestLat", "35.900000").param("southWestLng", "126.900000")
                        .param("northEastLat", "36.100000").param("northEastLng", "127.100000")
                        .param("hasActiveAnnouncement", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nodes[*].complexId", contains((int) complexId)))
                .andExpect(jsonPath("$.data.nodes[0].applicationStatus").value("APPLYING"));
        mockMvc.perform(get("/api/v1/complexes")
                        .param("southWestLat", "35.900000").param("southWestLng", "126.900000")
                        .param("northEastLat", "36.100000").param("northEastLng", "127.100000")
                        .param("hasActiveAnnouncement", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[*].complexId", contains((int) complexId)));
    }

    private void persistSearchFixture() {
        matchingFirstComplex = persistSearchComplex(
                "통합 검색 커서 정렬 A 단지",
                "35.100000",
                "126.900000",
                "HAPPY_HOUSING",
                "LH",
                LocalDate.of(2020, 1, 1),
                true
        );
        persistSearchSupply(
                matchingFirstComplex,
                "filter-a",
                "행복주택",
                "신규모집",
                "LH",
                TODAY.minusDays(1),
                TODAY.minusDays(1),
                TODAY.plusDays(1),
                "40.00",
                "15000000",
                "150000"
        );
        matchingSecondComplex = persistSearchComplex(
                "통합 검색 커서 정렬 B 단지",
                "35.200000",
                "127.000000",
                "국민임대",
                "서울주택도시공사",
                LocalDate.of(2021, 1, 1),
                true
        );
        persistSearchSupply(
                matchingSecondComplex,
                "filter-b",
                "국민임대",
                "예비입주자",
                "서울주택도시공사",
                TODAY.minusDays(2),
                TODAY.minusDays(4),
                TODAY.minusDays(1),
                "45.00",
                "20000000",
                "200000"
        );
        matchingThirdComplex = persistSearchComplex(
                "통합 검색 C 단지",
                "35.250000",
                "127.050000",
                "HAPPY_HOUSING",
                "LH",
                LocalDate.of(2020, 1, 1),
                true
        );
        persistSearchSupply(
                matchingThirdComplex,
                "filter-c",
                "행복주택",
                "신규모집",
                "LH",
                TODAY.minusDays(1),
                TODAY.minusDays(1),
                TODAY.plusDays(1),
                "42.00",
                "18000000",
                "180000"
        );

        fullFilterSentinels = new EnumMap<>(FullFilterSentinel.class);
        for (FullFilterSentinel sentinel : FullFilterSentinel.values()) {
            fullFilterSentinels.put(sentinel, persistFullFilterSentinel(sentinel));
        }
        filterExcludedComplex = fullFilterSentinels.get(FullFilterSentinel.KEYWORD);

        firstNullSortComplex = persistSearchComplex(
                "커서 정렬 null A 단지",
                "35.350000",
                "127.120000",
                "HAPPY_HOUSING",
                "LH",
                LocalDate.of(2020, 1, 1),
                true
        );
        secondNullSortComplex = persistSearchComplex(
                "커서 정렬 null B 단지",
                "35.400000",
                "127.150000",
                "HAPPY_HOUSING",
                "LH",
                LocalDate.of(2020, 1, 1),
                true
        );
    }

    private HousingComplex persistFullFilterSentinel(FullFilterSentinel sentinel) {
        String suffix = sentinel.name().toLowerCase(Locale.ROOT);
        String name = "통합 검색 sentinel " + suffix;
        String roadAddress = "전남광주통합특별시 동구 통합 검색로 1";
        String latitude = "35.300000";
        String longitude = "127.100000";
        String complexSupplyType = "HAPPY_HOUSING";
        String announcementSupplyType = "행복주택";
        String complexProvider = "LH";
        String announcementProvider = "LH";
        String provinceCode = "12";
        String districtCode = "12210";
        LocalDate completionDate = LocalDate.of(2020, 1, 1);
        boolean elevatorInstalled = true;
        String recruitmentType = "신규모집";
        LocalDate applicationStartDate = TODAY.minusDays(1);
        LocalDate applicationEndDate = TODAY.plusDays(1);
        String exclusiveArea = "40.00";
        String deposit = "15000000";
        String monthlyRent = "150000";

        switch (sentinel) {
            case KEYWORD -> {
                name = "커서 정렬 keyword sentinel";
                roadAddress = "전남광주특별시 동구 다른길 1";
            }
            case REGION -> districtCode = "12240";
            case RENTAL_TYPE -> {
                complexSupplyType = "PERMANENT_RENTAL";
                announcementSupplyType = "영구임대";
            }
            case APPLICATION_STATUS -> {
                applicationStartDate = TODAY.plusDays(1);
                applicationEndDate = TODAY.plusDays(2);
            }
            case AGENCY -> {
                complexProvider = "GH";
                announcementProvider = "GH";
            }
            case RECRUITMENT_TYPE -> recruitmentType = "기타";
            case MIN_DEPOSIT -> deposit = "9999999";
            case MAX_DEPOSIT -> deposit = "25000001";
            case MIN_MONTHLY_RENT -> monthlyRent = "99999";
            case MAX_MONTHLY_RENT -> monthlyRent = "250001";
            case MIN_EXCLUSIVE_AREA -> exclusiveArea = "38.99";
            case MAX_EXCLUSIVE_AREA -> exclusiveArea = "46.01";
            case BUILT_YEAR_FROM -> completionDate = LocalDate.of(2019, 12, 31);
            case BUILT_YEAR_TO -> completionDate = LocalDate.of(2022, 1, 1);
            case ELEVATOR -> elevatorInstalled = false;
            case SOUTH_WEST_LATITUDE -> latitude = "34.999999";
            case NORTH_EAST_LATITUDE -> latitude = "35.500001";
            case SOUTH_WEST_LONGITUDE -> longitude = "126.699999";
            case NORTH_EAST_LONGITUDE -> longitude = "127.200001";
        }

        HousingComplex complex = persistComplex(
                name,
                latitude,
                longitude,
                complexSupplyType,
                complexProvider,
                completionDate,
                elevatorInstalled,
                provinceCode,
                districtCode,
                roadAddress
        );
        persistSearchSupply(
                complex,
                "sentinel-" + suffix,
                announcementSupplyType,
                recruitmentType,
                announcementProvider,
                TODAY.minusDays(1),
                applicationStartDate,
                applicationEndDate,
                exclusiveArea,
                deposit,
                monthlyRent
        );
        return complex;
    }

    private HousingComplex persistSearchComplex(
            String name,
            String latitude,
            String longitude,
            String supplyType,
            String provider,
            LocalDate completionDate,
            boolean elevatorInstalled
    ) {
        return persistComplex(
                name,
                latitude,
                longitude,
                supplyType,
                provider,
                completionDate,
                elevatorInstalled,
                "12",
                "12210",
                "전남광주통합특별시 동구 통합로 1"
        );
    }

    private void persistSearchSupply(
            HousingComplex complex,
            String suffix,
            String supplyType,
            String recruitmentType,
            String provider,
            LocalDate postedDate,
            LocalDate applicationStartDate,
            LocalDate applicationEndDate,
            String exclusiveArea,
            String deposit,
            String monthlyRent
    ) {
        HousingType housingType = persistHousingType(
                complex,
                suffix + "-type",
                exclusiveArea,
                exclusiveArea,
                "https://example.com/" + suffix + ".png",
                false,
                "100000"
        );
        Announcement announcement = persistAnnouncement(
                null,
                "ORIGINAL",
                suffix,
                postedDate,
                applicationStartDate,
                applicationEndDate,
                null,
                supplyType,
                recruitmentType,
                provider
        );
        SupplyRow supplyRow = persistSupplyRow(announcement, complex, housingType, suffix + "-row", 1);
        persistSupplyTarget(supplyRow, suffix + "-target", deposit, monthlyRent, null, 1);
        LegacyMyHomeRentalConditions.apply(housingType, new BasicRentalCondition(
                Long.valueOf(deposit), Long.valueOf(monthlyRent), Instant.parse("2026-10-07T00:00:00Z")));
    }

    private List<Long> fetchEveryFilteredListPage() throws Exception {
        List<Long> ids = new ArrayList<>();
        Set<String> seenCursors = new HashSet<>();
        String cursor = null;
        boolean hasNext = true;
        int pageCount = 0;
        while (hasNext) {
            pageCount++;
            if (pageCount > MAX_FILTERED_LIST_PAGES) {
                fail("전체 filter 목록 조회가 최대 페이지 수를 초과했습니다.");
            }
            MockHttpServletRequestBuilder request = allFilterRequest("/api/v1/complexes")
                    .param("sort", "DEPOSIT_ASC")
                    .param("size", "1");
            if (cursor != null) {
                request.param("cursor", cursor);
            }
            MvcResult response = mockMvc.perform(request)
                    .andExpect(status().isOk())
                    .andReturn();
            String body = response.getResponse().getContentAsString();
            ids.addAll(readComplexIds(body));
            hasNext = JsonPath.read(body, "$.data.hasNext");
            String nextCursor = JsonPath.read(body, "$.data.nextCursor");
            if (hasNext) {
                assertFalse(nextCursor == null || nextCursor.isBlank());
                assertTrue(seenCursors.add(nextCursor), "반복된 next cursor를 반환했습니다.");
            } else {
                assertNull(nextCursor);
            }
            cursor = nextCursor;
        }
        return ids;
    }

    private List<Long> fetchFilteredMapIds() throws Exception {
        MvcResult response = mockMvc.perform(allFilterRequest("/api/v2/complexes/map").param("zoom", "14.00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.resolvedStage").value(4))
                .andExpect(jsonPath("$.data.representation").value("INDIVIDUAL"))
                .andReturn();
        List<Number> rawIds = JsonPath.read(response.getResponse().getContentAsString(), "$.data.nodes[*].complexId");
        return rawIds.stream().map(Number::longValue).toList();
    }

    private MockHttpServletRequestBuilder allFilterRequest(String path) {
        return get(path)
                .param("keyword", "통합 검색")
                .param("regionCode", "29110")
                .param("rentalTypes", "HAPPY_HOUSING", "NATIONAL_RENTAL")
                .param("applicationStatuses", "APPLYING", "CLOSED")
                .param("agencyCodes", "LH", "SH")
                .param("recruitmentTypes", "NEW", "WAITLIST")
                .param("minDeposit", "10000000")
                .param("maxDeposit", "25000000")
                .param("minMonthlyRent", "100000")
                .param("maxMonthlyRent", "250000")
                .param("minExclusiveArea", "39.00")
                .param("maxExclusiveArea", "46.00")
                .param("builtYearFrom", "2020")
                .param("builtYearTo", "2021")
                .param("hasElevator", "true")
                .param("southWestLat", SEARCH_SOUTH_WEST_LATITUDE)
                .param("southWestLng", SEARCH_SOUTH_WEST_LONGITUDE)
                .param("northEastLat", SEARCH_NORTH_EAST_LATITUDE)
                .param("northEastLng", SEARCH_NORTH_EAST_LONGITUDE);
    }

    private MockHttpServletRequestBuilder sortRequest(ComplexSort sort, String cursor) {
        return sortRequest(sort, cursor, "3");
    }

    private MockHttpServletRequestBuilder sortRequest(ComplexSort sort, String cursor, String size) {
        MockHttpServletRequestBuilder request = get("/api/v1/complexes")
                .param("keyword", "커서 정렬")
                .param("regionCode", "29110")
                .param("sort", sort.name())
                .param("size", size)
                .param("southWestLat", SEARCH_SOUTH_WEST_LATITUDE)
                .param("southWestLng", SEARCH_SOUTH_WEST_LONGITUDE)
                .param("northEastLat", SEARCH_NORTH_EAST_LATITUDE)
                .param("northEastLng", SEARCH_NORTH_EAST_LONGITUDE);
        if (cursor != null) {
            request.param("cursor", cursor);
        }
        return request;
    }

    private List<Long> readComplexIds(String body) {
        List<Number> rawIds = JsonPath.read(body, "$.data.items[*].complexId");
        return rawIds.stream().map(Number::longValue).toList();
    }

    private List<Long> expectedSortOrder(ComplexSort sort) {
        return switch (sort) {
            case LATEST_ANNOUNCEMENT, DEPOSIT_ASC, MONTHLY_RENT_ASC -> List.of(
                    filterExcludedComplex.getId(),
                    matchingFirstComplex.getId(),
                    matchingSecondComplex.getId(),
                    secondNullSortComplex.getId(),
                    firstNullSortComplex.getId()
            );
            case AREA_DESC -> List.of(
                    matchingSecondComplex.getId(),
                    filterExcludedComplex.getId(),
                    matchingFirstComplex.getId(),
                    secondNullSortComplex.getId(),
                    firstNullSortComplex.getId()
            );
            case COMPLETION_DATE_DESC -> List.of(
                    matchingSecondComplex.getId(),
                    secondNullSortComplex.getId(),
                    firstNullSortComplex.getId(),
                    filterExcludedComplex.getId(),
                    matchingFirstComplex.getId()
            );
        };
    }

    private Set<Long> searchFixtureIds() {
        return Set.of(
                matchingFirstComplex.getId(),
                matchingSecondComplex.getId(),
                filterExcludedComplex.getId(),
                firstNullSortComplex.getId(),
                secondNullSortComplex.getId()
        );
    }

    private void assertHttpError(
            MockHttpServletRequestBuilder request,
            String expectedCode,
            String expectedMessage,
            String expectedField
    ) throws Exception {
        MvcResult response = mockMvc.perform(request)
                .andExpect(status().isBadRequest())
                .andReturn();
        String body = response.getResponse().getContentAsString();
        Map<String, Object> document = JsonPath.read(body, "$");
        assertEquals(expectedCode, document.get("code"));
        assertEquals(expectedMessage, document.get("message"));
        String traceId = (String) document.get("traceId");
        assertTrue(traceId != null && !traceId.isBlank());
        if ("VALIDATION_FAILED".equals(expectedCode)) {
            assertEquals(Set.of("code", "message", "traceId", "errors"), document.keySet());
            List<Map<String, Object>> errors = JsonPath.read(body, "$.errors");
            assertEquals(1, errors.size());
            Map<String, Object> error = errors.getFirst();
            assertEquals(Set.of("field", "reason"), error.keySet());
            assertEquals(expectedField, error.get("field"));
            assertEquals("형식이 올바르지 않습니다.", error.get("reason"));
        } else {
            assertEquals(Set.of("code", "message", "traceId"), document.keySet());
        }
        assertNoInternalDetails(body);
    }

    private MockHttpServletRequestBuilder requestFor(String path, HttpErrorCase errorCase) {
        MockHttpServletRequestBuilder request = get(path);
        if (errorCase.addDefaultBounds()) {
            addDefaultBounds(request);
        }
        List<String> parameters = errorCase.parameterPairs();
        for (int index = 0; index < parameters.size(); index += 2) {
            request.param(parameters.get(index), parameters.get(index + 1));
        }
        return request;
    }

    private void addDefaultBounds(MockHttpServletRequestBuilder request) {
        request.param("southWestLat", SOUTH_WEST_LATITUDE)
                .param("southWestLng", SOUTH_WEST_LONGITUDE)
                .param("northEastLat", NORTH_EAST_LATITUDE)
                .param("northEastLng", NORTH_EAST_LONGITUDE);
    }

    private void assertNoInternalDetails(String body) {
        assertFalse(body.contains("SQL"));
        assertFalse(body.contains("Exception"));
        assertFalse(body.contains("java."));
        assertFalse(body.contains("org.springframework"));
        assertFalse(body.contains("com.toadzip"));
        assertFalse(body.contains("Failed to convert"));
        assertFalse(body.contains("For input string"));
        assertFalse(body.contains("stackTrace"));
        assertFalse(body.contains("\"stack\""));
        assertFalse(body.contains("\"stackTrace\""));
        assertFalse(body.contains("\"cause\""));
        assertFalse(body.contains("\"exception\""));
        assertFalse(body.contains("\"exceptionType\""));
        assertFalse(body.contains("\"type\""));
        assertFalse(body.contains("\"class\""));
    }

    private static List<Arguments> invalidRequestCases() {
        return List.of(
                errorCase("공백 keyword", null, true, "keyword", "   "),
                errorCase("역전 금액 범위", null, true, "minDeposit", "2", "maxDeposit", "1"),
                errorCase(
                        "역전 월 임대료 범위",
                        null,
                        true,
                        "minMonthlyRent",
                        "2",
                        "maxMonthlyRent",
                        "1"
                ),
                errorCase("역전 면적 범위", null, true, "minExclusiveArea", "2", "maxExclusiveArea", "1"),
                errorCase("역전 year 범위", null, true, "builtYearFrom", "2021", "builtYearTo", "2020"),
                errorCase("filter가 cursor보다 우선", null, true, "keyword", " ", "cursor", "bad!")
        );
    }

    private static List<Arguments> constraintViolationCases() {
        return List.of(
                constraintCase("음수 보증금", "minDeposit", "0 이상이어야 합니다.", "minDeposit", "-1"),
                constraintCase("음수 월 임대료", "maxMonthlyRent", "0 이상이어야 합니다.", "maxMonthlyRent", "-1"),
                constraintCase("음수 면적", "minExclusiveArea", "0 이상이어야 합니다.", "minExclusiveArea", "-0.01"),
                constraintCase("범위 밖 year 0", "builtYearFrom", "1 이상이어야 합니다.", "builtYearFrom", "0"),
                constraintCase("범위 밖 year 10000", "builtYearTo", "9999 이하여야 합니다.", "builtYearTo", "10000"),
                constraintCase("빈 enum 요소", "agencyCodes[1]", "목록 값은 비어 있을 수 없습니다.",
                        "agencyCodes", "LH", "agencyCodes", ""),
                constraintCase("범위 밖 size 0", "size", "1 이상이어야 합니다.", "size", "0"),
                constraintCase("범위 밖 size 51", "size", "50 이하여야 합니다.", "size", "51")
        );
    }

    private static Arguments constraintCase(String name, String field, String reason, String... parameterPairs) {
        return Arguments.of(new ConstraintCase(name, field, reason, List.of(parameterPairs)));
    }

    private record ConstraintCase(String name, String field, String reason, List<String> parameterPairs) {
        @Override
        public String toString() {
            return name;
        }
    }

    private static List<Arguments> invalidRegionCases() {
        return List.of(
                errorCase("공백 regionCode", null, true, "regionCode", " "),
                errorCase("형식 오류 regionCode", null, true, "regionCode", "111"),
                errorCase("리 단위 10자리 regionCode", null, true, "regionCode", "1114010121"),
                errorCase("미등록 2자리 regionCode", null, true, "regionCode", "99"),
                errorCase("미등록 5자리 regionCode", null, true, "regionCode", "99999"),
                errorCase("region이 cursor보다 우선", null, true, "regionCode", "99999", "cursor", "bad!")
        );
    }

    private static List<Arguments> malformedBindingCases() {
        return List.of(
                errorCase("malformed enum", "agencyCodes", true, "agencyCodes", "UNKNOWN"),
                errorCase("malformed number", "minDeposit", true, "minDeposit", "not-a-number"),
                errorCase("malformed decimal", "minExclusiveArea", true, "minExclusiveArea", "not-a-decimal"),
                errorCase("malformed boolean", "hasElevator", true, "hasElevator", "not-a-boolean")
        );
    }

    private static List<Arguments> invalidCursorCases() {
        return List.of(
                errorCase("malformed cursor", null, true, "cursor", "bad!"),
                errorCase(
                        "typed-value cursor",
                        null,
                        true,
                        "sort",
                        "DEPOSIT_ASC",
                        "cursor",
                        encodedCursor("v2|DEPOSIT_ASC|0|not-a-decimal|1")
                ),
                errorCase(
                        "sort mismatch cursor",
                        null,
                        true,
                        "sort",
                        "DEPOSIT_ASC",
                        "cursor",
                        encodedCursor("v2|LATEST_ANNOUNCEMENT|0|2026-08-27|1")
                )
        );
    }

    private static List<Arguments> invalidBoundsCases() {
        return List.of(
                errorCase(
                        "누락 bounds",
                        null,
                        false,
                        "southWestLng",
                        SOUTH_WEST_LONGITUDE,
                        "northEastLat",
                        NORTH_EAST_LATITUDE,
                        "northEastLng",
                        NORTH_EAST_LONGITUDE
                ),
                errorCase(
                        "범위초과 bounds",
                        null,
                        false,
                        "southWestLat",
                        "-91",
                        "southWestLng",
                        SOUTH_WEST_LONGITUDE,
                        "northEastLat",
                        NORTH_EAST_LATITUDE,
                        "northEastLng",
                        NORTH_EAST_LONGITUDE
                ),
                errorCase(
                        "역전 bounds",
                        null,
                        false,
                        "southWestLat",
                        NORTH_EAST_LATITUDE,
                        "southWestLng",
                        SOUTH_WEST_LONGITUDE,
                        "northEastLat",
                        SOUTH_WEST_LATITUDE,
                        "northEastLng",
                        NORTH_EAST_LONGITUDE
                )
        );
    }

    private static Arguments errorCase(
            String name,
            String expectedField,
            boolean addDefaultBounds,
            String... parameterPairs
    ) {
        return Arguments.of(new HttpErrorCase(
                name,
                expectedField,
                addDefaultBounds,
                List.of(parameterPairs)
        ));
    }

    private static String encodedCursor(String payload) {
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
    }

    private record HttpErrorCase(
            String name,
            String expectedField,
            boolean addDefaultBounds,
            List<String> parameterPairs
    ) {
        @Override
        public String toString() {
            return name;
        }
    }

    private enum FullFilterSentinel {
        KEYWORD,
        REGION,
        RENTAL_TYPE,
        APPLICATION_STATUS,
        AGENCY,
        RECRUITMENT_TYPE,
        MIN_DEPOSIT,
        MAX_DEPOSIT,
        MIN_MONTHLY_RENT,
        MAX_MONTHLY_RENT,
        MIN_EXCLUSIVE_AREA,
        MAX_EXCLUSIVE_AREA,
        BUILT_YEAR_FROM,
        BUILT_YEAR_TO,
        ELEVATOR,
        SOUTH_WEST_LATITUDE,
        NORTH_EAST_LATITUDE,
        SOUTH_WEST_LONGITUDE,
        NORTH_EAST_LONGITUDE
    }

    private void persistCorrectionChain(HousingType sameDateType) {
        Announcement original = persistAnnouncement(
                null,
                "ORIGINAL",
                "correction-original",
                TODAY.minusDays(10),
                TODAY.minusDays(2),
                TODAY.plusDays(3)
        );
        SupplyRow originalRow = persistSupplyRow(
                original,
                insideComplex,
                firstInsideType,
                "correction-original-row",
                1
        );
        persistSupplyTarget(originalRow, "정정 전 대상", "90000000", "900000", null, 1);

        correction = persistAnnouncement(
                original,
                "CORRECTION",
                "correction",
                TODAY.minusDays(1),
                TODAY.minusDays(1),
                TODAY.plusDays(3),
                new BigDecimal("2.5000")
        );
        SupplyRow firstCorrectionRow = persistSupplyRow(
                correction,
                insideComplex,
                firstInsideType,
                "correction-first-row",
                1
        );
        persistSupplyTarget(firstCorrectionRow, "대학생", "10000000", "100000", null, 1);
        persistSupplyTarget(firstCorrectionRow, "청년", "20000000", "200000", null, 2);
        SupplyRow secondCorrectionRow = persistSupplyRow(
                correction,
                insideComplex,
                secondInsideType,
                "correction-second-row",
                2
        );
        persistSupplyTarget(secondCorrectionRow, "신혼부부", "30000000", "300000", "3000000", 1);
        SupplyRow sameDateCorrectionRow = persistSupplyRow(
                correction,
                sameDateComplex,
                sameDateType,
                "correction-same-date-row",
                1
        );
        persistSupplyTarget(sameDateCorrectionRow, "일반", "15000000", "150000", null, 1);
    }

    private void persistCancellationChain(HousingType boundaryType) {
        Announcement original = persistAnnouncement(
                null,
                "ORIGINAL",
                "cancelled-original",
                TODAY.minusDays(8),
                TODAY.minusDays(1),
                TODAY.plusDays(2)
        );
        persistCancellationRows(original, boundaryType, "cancelled-original", "취소 전 대상");

        Announcement cancellation = persistAnnouncement(
                original,
                "CANCELLATION",
                "cancellation",
                TODAY,
                TODAY.minusDays(1),
                TODAY.plusDays(2)
        );
        persistCancellationRows(cancellation, boundaryType, "cancellation", "취소 공고 대상");
    }

    private void persistCancellationRows(
            Announcement announcement,
            HousingType boundaryType,
            String sourcePrefix,
            String target
    ) {
        SupplyRow boundaryRow = persistSupplyRow(
                announcement,
                boundaryComplex,
                boundaryType,
                sourcePrefix + "-boundary-row",
                1
        );
        persistSupplyTarget(boundaryRow, target, "70000000", "700000", null, 1);
        SupplyRow insideRow = persistSupplyRow(
                announcement,
                insideComplex,
                firstInsideType,
                sourcePrefix + "-inside-row",
                2
        );
        persistSupplyTarget(insideRow, target, "80000000", "800000", null, 1);
    }

    private void persistEndedLeaf() {
        Announcement ended = persistAnnouncement(
                null,
                "ORIGINAL",
                "ended",
                TODAY.minusDays(2),
                TODAY.minusDays(4),
                TODAY.minusDays(1)
        );
        SupplyRow endedRow = persistSupplyRow(
                ended,
                insideComplex,
                firstInsideType,
                "ended-row",
                1
        );
        persistSupplyTarget(endedRow, "종료 대상", "60000000", "600000", null, 1);
    }

    private void persistUnmatchedCurrentRow() {
        Announcement unmatched = persistAnnouncement(
                null,
                "ORIGINAL",
                "unmatched",
                TODAY,
                TODAY.minusDays(1),
                TODAY.plusDays(2)
        );
        SupplyRow unmatchedRow = persistUnmatchedSupplyRow(unmatched);
        persistSupplyTarget(unmatchedRow, "미매칭 대상", "50000000", "500000", null, 1);
    }

    private HousingComplex persistComplex(String name, String latitude, String longitude) {
        return persistComplex(
                name,
                latitude,
                longitude,
                "행복주택",
                "LH",
                LocalDate.of(2020, 1, 1),
                true,
                "11",
                "11140",
                "서울특별시 중구 세종대로 110"
        );
    }

    private HousingComplex persistComplex(
            String name,
            String latitude,
            String longitude,
            String supplyType,
            String provider,
            LocalDate completionDate,
            boolean elevatorInstalled,
            String provinceCode,
            String districtCode,
            String roadAddress
    ) {
        HousingComplex complex = HousingComplex.create(
                name,
                "source-" + name,
                RentalType.fromStoredValue(supplyType),
                Address.create(
                        roadAddress,
                        districtCode + "101001000100000",
                        districtCode + "10100",
                        provinceCode,
                        districtCode,
                        new BigDecimal(latitude),
                        new BigDecimal(longitude)
                ),
                100,
                AgencyCode.fromStoredValue(provider),
                completionDate,
                "개별난방",
                "아파트",
                "계단식",
                elevatorInstalled,
                80,
                "https://example.com/" + name + ".png",
                7
        );
        entityManager.persist(complex);
        return complex;
    }

    private HousingType persistHousingType(
            HousingComplex complex,
            String name,
            String exclusiveArea,
            String supplyArea,
            String floorPlanUrl,
            Boolean duplex,
            String maintenanceFee
    ) {
        HousingType housingType = HousingTypeFixtures.create(
                complex,
                name,
                new BigDecimal(exclusiveArea),
                new BigDecimal(supplyArea),
                50,
                floorPlanUrl,
                duplex,
                new BigDecimal(maintenanceFee)
        );
        entityManager.persist(housingType);
        return housingType;
    }

    private Announcement persistAnnouncement(
            Announcement previous,
            String status,
            String suffix,
            LocalDate postedDate,
            LocalDate applicationStartDate,
            LocalDate applicationEndDate
    ) {
        return persistAnnouncement(
                previous,
                status,
                suffix,
                postedDate,
                applicationStartDate,
                applicationEndDate,
                null,
                "행복주택",
                "신규모집",
                "LH"
        );
    }

    private Announcement persistAnnouncement(
            Announcement previous,
            String status,
            String suffix,
            LocalDate postedDate,
            LocalDate applicationStartDate,
            LocalDate applicationEndDate,
            BigDecimal actualCompetitionRate
    ) {
        return persistAnnouncement(
                previous,
                status,
                suffix,
                postedDate,
                applicationStartDate,
                applicationEndDate,
                actualCompetitionRate,
                "행복주택",
                "신규모집",
                "LH"
        );
    }

    private Announcement persistAnnouncement(
            Announcement previous,
            String status,
            String suffix,
            LocalDate postedDate,
            LocalDate applicationStartDate,
            LocalDate applicationEndDate,
            BigDecimal actualCompetitionRate,
            String supplyType,
            String recruitmentType,
            String provider
    ) {
        String previousSourceIdentifier = null;
        if (previous != null) {
            previousSourceIdentifier = previous.getSourceAnnouncementIdentifier();
        }
        Announcement announcement = AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier("ADMIN_ENTRY-source-" + suffix)
                .revisionOf(previous, previousSourceIdentifier, AnnouncementPublicationType.fromStoredValue(status))
                .name("공고 " + suffix)
                .supplyType(RentalType.fromStoredValue(supplyType))
                .recruitmentType(RecruitmentType.fromStoredValue(recruitmentType))
                .provider(AgencyCode.fromStoredValue(provider))
                .postedDate(postedDate)
                .applicationPeriod(applicationStartDate, applicationEndDate)
                .winnerAnnouncementDate(applicationEndDate.plusMonths(1))
                .originalUrl("https://example.com/announcements/" + suffix)
                .actualCompetitionRate(actualCompetitionRate)
                .receptionPlaces(List.of(ReceptionPlace.create("LH 청약센터", "인터넷", null, "1600-1004", null)))
                .build();
        entityManager.persist(announcement);
        return announcement;
    }

    private SupplyRow persistSupplyRow(
            Announcement announcement,
            HousingComplex complex,
            HousingType housingType,
            String sourceIdentifier,
            int displayOrder
    ) {
        SupplyRow supplyRow = SupplyRowSeed.create(entityManager,
                announcement,
                complex,
                housingType,
                displayOrder,
                complex.getName(),
                housingType.getName(),
                "1114010100100010000",
                YearMonth.of(2027, 3),
                SupplyCategory.NEW_SUPPLY);
        entityManager.persist(supplyRow);
        return supplyRow;
    }

    private SupplyRow persistUnmatchedSupplyRow(Announcement announcement) {
        SupplyRow supplyRow = SupplyRowSeed.create(entityManager,
                announcement,
                null,
                null,
                1,
                "매칭되지 않은 단지",
                "36A",
                "1114010100100010000",
                YearMonth.of(2027, 3),
                SupplyCategory.NEW_SUPPLY);
        entityManager.persist(supplyRow);
        return supplyRow;
    }

    private void persistSupplyTarget(
            SupplyRow supplyRow,
            String target,
            String deposit,
            String monthlyRent,
            String convertibleDeposit,
            int displayOrder
    ) {
        BigDecimal convertedDeposit = null;
        if (convertibleDeposit != null) {
            convertedDeposit = new BigDecimal(convertibleDeposit);
        }
        new SupplySheetSeed(entityManager).target(supplyRow, target, "신청 조건", 5, 5, new BigDecimal(deposit),
                new BigDecimal(monthlyRent), convertedDeposit, displayOrder);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfiguration {

        @Bean
        @Primary
        Clock fixedSeoulClock() {
            return Clock.fixed(
                    Instant.parse("2026-08-26T15:00:00Z"),
                    ZoneId.of("Asia/Seoul")
            );
        }
    }
}
