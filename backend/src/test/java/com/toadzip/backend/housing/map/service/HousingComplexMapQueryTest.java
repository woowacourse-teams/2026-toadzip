package com.toadzip.backend.housing.map.service;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.toadzip.backend.announcement.domain.RecruitmentType;
import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.dto.request.HousingComplexSearchRequest;
import com.toadzip.backend.housing.map.dto.HousingMapIndividualNodeResponse;
import com.toadzip.backend.housing.map.dto.HousingMapRepresentation;
import com.toadzip.backend.housing.map.dto.HousingMapResponse;
import com.toadzip.backend.housing.map.repository.CsvMapClusteringZoomPolicyRepository;
import com.toadzip.backend.housing.query.domain.MapBounds;
import com.toadzip.backend.housing.service.HousingComplexCodeMapper;
import com.toadzip.backend.housing.service.HousingComplexSearchRequestNormalizer;
import com.toadzip.backend.housing.service.HousingComplexSummaryMapper;
import com.toadzip.backend.region.domain.RegionCode;
import com.toadzip.backend.region.exception.InvalidRegionCodeException;
import com.toadzip.backend.housing.repository.ComplexSummaryQueryRepository;
import com.toadzip.backend.housing.repository.ComplexSummaryRow;
import com.toadzip.backend.housing.repository.HousingComplexFilterCondition;
import com.toadzip.backend.housing.repository.HousingComplexSearchCondition;
import com.toadzip.backend.region.repository.RegionCodeResolver;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ClassPathResource;

class HousingComplexMapQueryTest {

    private static final MapBounds BOUNDS = MapBounds.of(
            new BigDecimal("37.400000"),
            new BigDecimal("126.800000"),
            new BigDecimal("37.600000"),
            new BigDecimal("127.100000")
    );

    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-08-26T15:30:00Z"),
            ZoneOffset.UTC
    );

    private ComplexSummaryQueryRepository repository;

    private HousingMapQueryService service;

    private RegionCodeResolver regionCodeResolver;

    @BeforeEach
    void setUp() {
        repository = mock(ComplexSummaryQueryRepository.class);
        regionCodeResolver = mock(RegionCodeResolver.class);
        when(regionCodeResolver.resolve("11", "11140")).thenReturn(Optional.of("서울특별시 중구"));
        when(regionCodeResolver.filterCodes("12"))
                .thenReturn(Optional.of(Set.of("12110", "12210", "29110", "46110")));
        when(regionCodeResolver.filterCodes("12210"))
                .thenReturn(Optional.of(Set.of("12210", "29110")));
        when(regionCodeResolver.equivalentCodes("41110"))
                .thenReturn(Optional.of(Set.of("41110")));
        when(regionCodeResolver.filterCodes("41110"))
                .thenReturn(Optional.of(Set.of("41110", "41111", "41113")));
        when(regionCodeResolver.filterCodes("99")).thenReturn(Optional.empty());
        HousingComplexCodeMapper codeMapper = new HousingComplexCodeMapper();
        HousingComplexSummaryMapper summaryMapper = new HousingComplexSummaryMapper(
                codeMapper, (provinceCode, cityCountyDistrictCode) -> Optional.empty());
        service = new HousingMapQueryService(
                new HousingComplexSearchRequestNormalizer(regionCodeResolver, CLOCK),
                new CsvMapClusteringZoomPolicyRepository(
                        new ClassPathResource("map-clustering/stage-transitions.csv"),
                        new ClassPathResource("map-clustering/stage-transitions-mobile.csv")
                ),
                new HousingMapResponseFactory(
                        mock(MapClusteringAggregateNodeQuery.class), repository, summaryMapper
                )
        );
    }

    @Test
    void 목록과_같은_정규화로_지도_검색조건을_조립해_repository에_전달한다() {
        when(repository.findAll(any(HousingComplexSearchCondition.class))).thenReturn(List.of());

        individualNodes(fullSearchRequest("12210"));

        ArgumentCaptor<HousingComplexSearchCondition> conditionCaptor =
                ArgumentCaptor.forClass(HousingComplexSearchCondition.class);
        verify(repository).findAll(conditionCaptor.capture());
        HousingComplexSearchCondition condition = conditionCaptor.getValue();
        HousingComplexFilterCondition filters = condition.filters();
        assertAll(
                () -> assertEquals(BOUNDS, condition.bounds()),
                () -> assertEquals("행복 단지", filters.keyword()),
                () -> assertNull(filters.provinceCode()),
                () -> assertEquals(RegionCode.setOf(Set.of("12210", "29110")), filters.regionCodes()),
                () -> assertEquals(Set.of(RentalType.HAPPY_HOUSING, RentalType.NATIONAL_RENTAL),
                        filters.rentalTypes()),
                () -> assertEquals(Set.of(ApplicationStatus.APPLYING, ApplicationStatus.CLOSED),
                        filters.applicationStatuses()),
                () -> assertEquals(Set.of(AgencyCode.LH, AgencyCode.SH), filters.agencyCodes()),
                () -> assertEquals(Set.of(RecruitmentType.NEW, RecruitmentType.WAITLIST),
                        filters.recruitmentTypes()),
                () -> assertEquals(new BigDecimal("10000000"), filters.minDeposit()),
                () -> assertEquals(new BigDecimal("70000000"), filters.maxDeposit()),
                () -> assertEquals(new BigDecimal("100000"), filters.minMonthlyRent()),
                () -> assertEquals(new BigDecimal("300000"), filters.maxMonthlyRent()),
                () -> assertEquals(new BigDecimal("36.12"), filters.minExclusiveArea()),
                () -> assertEquals(new BigDecimal("44.87"), filters.maxExclusiveArea()),
                () -> assertEquals(2018, filters.builtYearFrom()),
                () -> assertEquals(2026, filters.builtYearTo()),
                () -> assertEquals(true, filters.hasElevator()),
                () -> assertEquals(true, filters.hasActiveAnnouncement()),
                () -> assertEquals(LocalDate.of(2026, 8, 27), filters.today())
        );
    }

    @Test
    void 통합_시도_지역은_현행과_과거_시군구_코드_집합으로_지도_검색조건에_전달한다() {
        when(repository.findAll(any(HousingComplexSearchCondition.class))).thenReturn(List.of());

        individualNodes(fullSearchRequest("12"));

        ArgumentCaptor<HousingComplexSearchCondition> conditionCaptor =
                ArgumentCaptor.forClass(HousingComplexSearchCondition.class);
        verify(repository).findAll(conditionCaptor.capture());
        HousingComplexSearchCondition condition = conditionCaptor.getValue();
        assertAll(
                () -> assertNull(condition.filters().provinceCode()),
                () -> assertEquals(
                        RegionCode.setOf(Set.of("12110", "12210", "29110", "46110")),
                        condition.filters().regionCodes()
                )
        );
    }

    @Test
    void 등록되지_않은_시도_지역은_repository_호출_전에_거부한다() {
        assertThrows(
                InvalidRegionCodeException.class,
                () -> individualNodes(fullSearchRequest("99"))
        );

        verifyNoInteractions(repository);
    }

    @Test
    void 상위_시_지역은_하위_구만_지도_검색조건에_포함한다() {
        when(repository.findAll(any(HousingComplexSearchCondition.class))).thenReturn(List.of());

        individualNodes(fullSearchRequest("41110"));

        ArgumentCaptor<HousingComplexSearchCondition> conditionCaptor =
                ArgumentCaptor.forClass(HousingComplexSearchCondition.class);
        verify(repository).findAll(conditionCaptor.capture());
        HousingComplexSearchCondition condition = conditionCaptor.getValue();
        assertAll(
                () -> assertNull(condition.filters().provinceCode()),
                () -> assertEquals(
                        RegionCode.setOf(Set.of("41110", "41111", "41113")),
                        condition.filters().regionCodes()
                )
        );
    }

    @Test
    void 지도_영역의_단지를_canonical_코드와_좌표로_반환한다() {
        when(repository.findAll(any(HousingComplexSearchCondition.class))).thenReturn(List.of(row(
                17L,
                "행복 단지",
                "HAPPY_HOUSING",
                "LH",
                "50000000",
                "70000000",
                "200000",
                "300000"
        )));

        List<HousingMapIndividualNodeResponse> response = individualNodes(baseSearchRequest());
        HousingMapIndividualNodeResponse item = response.getFirst();

        assertAll(
                () -> assertEquals(17L, item.complexId()),
                () -> assertEquals("행복 단지", item.name()),
                () -> assertEquals("HAPPY_HOUSING", item.rentalType()),
                () -> assertEquals("LH", item.agency().code()),
                () -> assertEquals("한국토지주택공사", item.agency().name()),
                () -> assertEquals(new BigDecimal("37.500000"), item.latitude()),
                () -> assertEquals(new BigDecimal("126.900000"), item.longitude()),
                () -> assertEquals(50000000L, item.depositMin()),
                () -> assertEquals(70000000L, item.depositMax()),
                () -> assertEquals(200000L, item.monthlyRentMin()),
                () -> assertEquals(300000L, item.monthlyRentMax())
        );
    }

    @ParameterizedTest
    @CsvSource({
            "HAPPY_HOUSING, HAPPY_HOUSING",
            "행복주택, HAPPY_HOUSING",
            "NATIONAL_RENTAL, NATIONAL_RENTAL",
            "국민임대, NATIONAL_RENTAL",
            "PERMANENT_RENTAL, PERMANENT_RENTAL",
            "영구임대, PERMANENT_RENTAL",
            "PUBLIC_RENTAL_50Y, PUBLIC_RENTAL_50Y",
            "50년공공임대, PUBLIC_RENTAL_50Y",
            "INTEGRATED_PUBLIC_RENTAL, INTEGRATED_PUBLIC_RENTAL",
            "통합공공임대, INTEGRATED_PUBLIC_RENTAL",
            "REDEVELOPMENT_RENTAL, REDEVELOPMENT_RENTAL",
            "재개발임대, REDEVELOPMENT_RENTAL",
            "ETC, ETC",
            "기타, ETC"
    })
    void canonical과_legacy_공급유형을_canonical_코드로_반환한다(String storedValue, String expectedCode) {
        when(repository.findAll(any(HousingComplexSearchCondition.class))).thenReturn(List.of(row(
                1L,
                "공급유형 단지",
                storedValue,
                "LH",
                null,
                null,
                null,
                null
        )));

        String rentalType = individualNodes(baseSearchRequest()).getFirst().rentalType();

        assertEquals(expectedCode, rentalType);
    }

    @ParameterizedTest
    @CsvSource({
            "LH, LH, 한국토지주택공사",
            "한국토지주택공사, LH, 한국토지주택공사",
            "SH, SH, 서울주택도시공사",
            "서울주택도시공사, SH, 서울주택도시공사",
            "GH, GH, 경기주택도시공사",
            "경기주택도시공사, GH, 경기주택도시공사",
            "ETC, ETC, 기타",
            "기타, ETC, 기타"
    })
    void canonical과_legacy_공급기관을_고정된_코드와_이름으로_반환한다(
            String storedValue,
            String expectedCode,
            String expectedName
    ) {
        when(repository.findAll(any(HousingComplexSearchCondition.class))).thenReturn(List.of(row(
                1L,
                "공급기관 단지",
                "HAPPY_HOUSING",
                storedValue,
                null,
                null,
                null,
                null
        )));

        HousingMapIndividualNodeResponse item = individualNodes(baseSearchRequest()).getFirst();

        assertAll(
                () -> assertEquals(expectedCode, item.agency().code()),
                () -> assertEquals(expectedName, item.agency().name())
        );
    }

    @Test
    void 알_수_없는_공급유형_저장값을_거부한다() {
        when(repository.findAll(any(HousingComplexSearchCondition.class))).thenReturn(List.of(row(
                1L,
                "알 수 없는 공급유형",
                "UNKNOWN_RENTAL",
                "LH",
                null,
                null,
                null,
                null
        )));

        assertThrows(IllegalStateException.class, () -> individualNodes(baseSearchRequest()));
    }

    @Test
    void 알_수_없는_공급기관_저장값을_거부한다() {
        when(repository.findAll(any(HousingComplexSearchCondition.class))).thenReturn(List.of(row(
                1L,
                "알 수 없는 공급기관",
                "HAPPY_HOUSING",
                "UNKNOWN_AGENCY",
                null,
                null,
                null,
                null
        )));

        assertThrows(IllegalStateException.class, () -> individualNodes(baseSearchRequest()));
    }

    @Test
    void 대표_공고가_없는_단지의_가격_범위를_null로_반환한다() {
        when(repository.findAll(any(HousingComplexSearchCondition.class))).thenReturn(List.of(row(
                1L,
                "공고 없는 단지",
                "HAPPY_HOUSING",
                "LH",
                null,
                null,
                null,
                null
        )));

        HousingMapIndividualNodeResponse item = individualNodes(baseSearchRequest()).getFirst();

        assertAll(
                () -> assertNull(item.depositMin()),
                () -> assertNull(item.depositMax()),
                () -> assertNull(item.monthlyRentMin()),
                () -> assertNull(item.monthlyRentMax())
        );
    }

    @Test
    void repository_findAll이_반환한_단지_ID_오름차순을_그대로_보존한다() {
        when(repository.findAll(any(HousingComplexSearchCondition.class))).thenReturn(List.of(
                row(3L, "작은 ID 단지", "HAPPY_HOUSING", "LH", null, null, null, null),
                row(9L, "큰 ID 단지", "NATIONAL_RENTAL", "SH", null, null, null, null)
        ));

        List<Long> complexIds = individualNodes(baseSearchRequest()).stream()
                .map(HousingMapIndividualNodeResponse::complexId)
                .toList();

        assertEquals(List.of(3L, 9L), complexIds);
    }

    @ParameterizedTest
    @ValueSource(strings = {"50000000.5", "9223372036854775808"})
    void 정수_long으로_정확히_표현할_수_없는_금액을_거부한다(String invalidAmount) {
        when(repository.findAll(any(HousingComplexSearchCondition.class))).thenReturn(List.of(row(
                1L,
                "잘못된 금액 단지",
                "HAPPY_HOUSING",
                "LH",
                invalidAmount,
                null,
                null,
                null
        )));

        assertThrows(ArithmeticException.class, () -> individualNodes(baseSearchRequest()));
    }

    private List<HousingMapIndividualNodeResponse> individualNodes(HousingComplexSearchRequest request) {
        HousingMapResponse response = service.getMap(request, new BigDecimal("14.00"), 3);
        assertEquals(4, response.resolvedStage());
        assertEquals(HousingMapRepresentation.INDIVIDUAL, response.representation());
        return response.nodes().stream()
                .map(HousingMapIndividualNodeResponse.class::cast)
                .toList();
    }

    private HousingComplexSearchRequest fullSearchRequest(String regionCode) {
        return new HousingComplexSearchRequest(
                " 행복 단지 ",
                regionCode,
                List.of(RentalType.HAPPY_HOUSING, RentalType.NATIONAL_RENTAL),
                List.of(ApplicationStatus.APPLYING, ApplicationStatus.CLOSED),
                List.of(AgencyCode.LH, AgencyCode.SH),
                List.of(RecruitmentType.NEW, RecruitmentType.WAITLIST),
                10_000_000L,
                70_000_000L,
                100_000L,
                300_000L,
                new BigDecimal("36.12"),
                new BigDecimal("44.87"),
                2018,
                2026,
                true,
                new BigDecimal("37.400000"),
                new BigDecimal("126.800000"),
                new BigDecimal("37.600000"),
                new BigDecimal("127.100000"),
                true
        );
    }

    private HousingComplexSearchRequest baseSearchRequest() {
        return new HousingComplexSearchRequest(
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                BOUNDS.southWestLat(),
                BOUNDS.southWestLng(),
                BOUNDS.northEastLat(),
                BOUNDS.northEastLng()
        );
    }

    private ComplexSummaryRow row(
            long complexId,
            String name,
            String rentalType,
            String agencyCode,
            String depositMin,
            String depositMax,
            String monthlyRentMin,
            String monthlyRentMax
    ) {
        return new ComplexSummaryRow(
                complexId,
                name,
                null,
                "11",
                "11140",
                rentalType,
                agencyCode,
                new BigDecimal("37.500000"),
                new BigDecimal("126.900000"),
                new BigDecimal("36.12"),
                new BigDecimal("44.87"),
                amount(depositMin),
                amount(depositMax),
                amount(monthlyRentMin),
                amount(monthlyRentMax),
                null,
                null,
                null,
                null,
                null,
                LocalDate.of(2020, 1, 1),
                null,
                null
        );
    }

    private BigDecimal amount(String value) {
        if (value == null) {
            return null;
        }
        return new BigDecimal(value);
    }
}
