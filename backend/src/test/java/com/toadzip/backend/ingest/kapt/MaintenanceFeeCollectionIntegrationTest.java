package com.toadzip.backend.ingest.kapt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.global.config.TestClock;
import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import com.toadzip.backend.ingest.collection.domain.ExternalDataSource;
import com.toadzip.backend.ingest.failure.service.ExternalDataFailureRecorder;
import com.toadzip.backend.ingest.kapt.domain.KaptBasicInfo;
import com.toadzip.backend.ingest.kapt.domain.KaptFeeItem;
import com.toadzip.backend.ingest.kapt.domain.KaptListing;
import com.toadzip.backend.ingest.kapt.domain.KaptListingPage;
import com.toadzip.backend.ingest.kapt.repository.KaptClient;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineExecutionStatus;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineType;
import com.toadzip.backend.ingest.pipeline.service.DataPipelineExecutionQueryService;
import com.toadzip.backend.ingest.pipeline.service.DataPipelineExecutionService;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@IntegrationTest
class MaintenanceFeeCollectionIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-28T00:00:00Z");
    private static final YearMonth OCTOBER = YearMonth.of(2026, 10);
    private static final String DONG = "4713025631";
    private static final String CODE = "A78090101";
    private static final String LINK = "/api/admin/housing-complexes/{id}/kapt-link";
    private static final String ADDRESS = "경상북도 경주시 건천읍 대곡용명길 27";

    @Autowired private DataPipelineExecutionService executions;
    @Autowired private DataPipelineExecutionQueryService query;
    @Autowired private KaptClient kapt;
    @Autowired private ExternalDataFailureRecorder failures;
    @Autowired private JdbcClient jdbc;
    @Autowired private MockMvc mockMvc;
    @Autowired private TestClock clock;
    @Autowired @Qualifier("dataPipelineExecutor") private Executor executor;
    private final AtomicReference<Runnable> task = new AtomicReference<>();
    private long complexId;

    @AfterEach
    void cleanUp() {
        jdbc.sql("""
                TRUNCATE housing_complexes, kapt_complexes, kapt_maintenance_fees, external_data_collection_failures
                    CASCADE
                """).update();
    }

    @BeforeEach
    void prepare() {
        cleanUp();
        clock.fixAt(NOW);
        doAnswer(invocation -> {
            task.set(invocation.getArgument(0));
            return null;
        }).when(executor).execute(any());
        complexId = complex("경주건천 휴먼시아", ADDRESS, 443);
        listings(new KaptListing(CODE, "건천휴먼시아", DONG), new KaptListing("A00000001", "먼 단지", "1111010100"));
        when(kapt.fetchBasicInfo(CODE)).thenReturn(new KaptBasicInfo(ADDRESS, 443, new BigDecimal("18209.93")));
        publish(OCTOBER, 40_863_900);
    }

    @Test
    void K_apt가_공개한_관리비를_주소가_같은_단지의_주택형에_보인다() throws Exception {
        assertThat(run()).isEqualTo(DataPipelineExecutionStatus.COMPLETED);

        assertThat(shownFee()).isEqualTo(89_100);
        verify(kapt, never()).fetchBasicInfo("A00000001");
    }

    @Test
    void 이미_받은_달은_다시_받지_않고_다음_달이_공개되면_새_값으로_바꾼다() throws Exception {
        run();
        clearInvocations(kapt);

        run();
        verify(kapt, never()).fetchListings(anyInt());
        verify(kapt, never()).fetchBasicInfo(anyString());
        verify(kapt, never()).fetchFee(anyString(), any(), any());

        clock.advance(Duration.ofDays(5));
        publish(OCTOBER.plusMonths(1), 50_000_000);
        run();
        assertThat(shownFee()).isEqualTo(109_100);
    }

    @Test
    void K_apt가_면적을_고치면_석_달_안에_다시_받아_그_면적으로_나눈다() throws Exception {
        run();
        when(kapt.fetchBasicInfo(CODE)).thenReturn(new KaptBasicInfo(ADDRESS, 443, new BigDecimal("36419.86")));

        clock.advance(Duration.ofDays(89));
        run();
        assertThat(shownFee()).isEqualTo(89_100);
        clock.advance(Duration.ofDays(1));
        run();

        assertThat(shownFee()).isEqualTo(44_600);
    }

    @Test
    void K_apt가_기본정보를_비워_보내면_앞서_받은_값을_그대로_쓴다() throws Exception {
        run();
        when(kapt.fetchBasicInfo(CODE)).thenReturn(new KaptBasicInfo("", 0, BigDecimal.ZERO));

        clock.advance(Duration.ofDays(90));
        run();

        assertThat(shownFee()).isEqualTo(89_100);
    }

    @Test
    void 아직_올리지_않은_달은_앞서_받은_달을_보이고_일주일_뒤에_다시_받는다() throws Exception {
        run();
        clock.advance(Duration.ofDays(5));
        YearMonth november = OCTOBER.plusMonths(1);
        publish(november, 0);

        run();
        assertThat(shownFee()).isEqualTo(89_100);

        publish(november, 50_000_000);
        clock.advance(Duration.ofDays(6));
        run();
        assertThat(shownFee()).isEqualTo(89_100);
        clock.advance(Duration.ofDays(1));
        run();
        assertThat(shownFee()).isEqualTo(109_100);
    }

    @Test
    void 한_항목이라도_받지_못하면_저장하지_않고_하루_뒤에_다시_받는다() throws Exception {
        doThrow(new ExternalDataRequestException("원천 오류")).when(kapt)
                .fetchFee(CODE, OCTOBER, KaptFeeItem.CLEANING);

        assertThat(run()).isEqualTo(DataPipelineExecutionStatus.FAILED);
        assertThat(shownFee()).isNull();
        assertThat(pendingFailures()).containsExactly(
                "kaptCode=A78090101, searchDate=2026-10, 항목=CLEANING");

        run();
        verify(kapt, times(1)).fetchFee(CODE, OCTOBER, KaptFeeItem.CLEANING);

        clock.advance(Duration.ofDays(1));
        publish(OCTOBER, 40_863_900);
        run();
        assertThat(shownFee()).isEqualTo(89_100);
        assertThat(pendingFailures()).isEmpty();
    }

    /** 포털은 짧은 시간에 이어 부르면 한동안 모든 단지에 일시 오류를 보낸다. 단지마다 하루씩 쉬면 회복된 뒤에도 받지 못한다. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void 포털의_일시_오류나_호출_제한으로_받지_못한_단지는_쉬지_않고_다음_실행에서_이어_받는다(boolean rateLimited) throws Exception {
        ExternalDataRequestException unavailable = ExternalDataRequestException.retryable("resultCode=04, HTTP_ERROR");
        if (rateLimited) {
            unavailable = ExternalDataRequestException.rateLimited("resultCode=22");
        }
        doThrow(unavailable).when(kapt).fetchBasicInfo(CODE);
        run();
        assertThat(pendingFailures()).containsExactly("kaptCode=A78090101");

        doReturn(new KaptBasicInfo(ADDRESS, 443, new BigDecimal("18209.93"))).when(kapt).fetchBasicInfo(CODE);
        doThrow(unavailable).when(kapt).fetchFee(CODE, OCTOBER, KaptFeeItem.CLEANING);
        run();
        assertThat(shownFee()).isNull();
        assertThat(pendingFailures()).containsExactly("kaptCode=A78090101, searchDate=2026-10, 항목=CLEANING");

        publish(OCTOBER, 40_863_900);
        run();
        assertThat(shownFee()).isEqualTo(89_100);
        assertThat(pendingFailures()).isEmpty();
    }

    /** 이어서 다섯 번 실패하면 실행을 멈추므로, 늘 실패하는 단지가 앞에 모이면 뒤의 단지에 닿지 못한다. */
    @Test
    void 기본정보를_늘_받지_못하는_단지가_앞에_다섯_곳_있어도_뒤의_단지를_돌아가며_받는다() throws Exception {
        List<String> broken = brokenComplexes();
        ExternalDataRequestException failure = new ExternalDataRequestException("원천 오류");
        broken.forEach(code -> doThrow(failure).when(kapt).fetchBasicInfo(code));
        doThrow(failure).when(kapt).fetchBasicInfo(CODE);
        run();
        verify(kapt, never()).fetchBasicInfo(CODE);
        clock.advance(Duration.ofDays(1));
        run();
        verify(kapt).fetchBasicInfo(CODE);

        doReturn(new KaptBasicInfo(ADDRESS, 443, new BigDecimal("18209.93"))).when(kapt).fetchBasicInfo(CODE);
        for (int day = 1; day <= 2; day++) {
            clock.advance(Duration.ofDays(1));
            run();
        }

        assertThat(shownFee()).isEqualTo(89_100);
    }

    @Test
    void 관리비를_늘_받지_못하는_단지가_앞에_다섯_곳_있어도_뒤의_단지를_받는다() throws Exception {
        for (String code : brokenComplexes()) {
            String address = "경상북도 경주시 건천읍 다른길 " + code.substring(8);
            complex("건천 " + code, address, 200);
            doReturn(new KaptBasicInfo(address, 200, new BigDecimal("9104.97"))).when(kapt).fetchBasicInfo(code);
            doThrow(new ExternalDataRequestException("원천 오류")).when(kapt).fetchFee(eq(code), eq(OCTOBER), any());
        }
        run();
        assertThat(shownFee()).isNull();

        clock.advance(Duration.ofDays(1));
        run();

        assertThat(shownFee()).isEqualTo(89_100);
    }

    @Test
    void 저장된_관리비가_없으면_엑셀로_채우고_엑셀에_없는_달만_API로_받는다() throws Exception {
        long filled = excelComplex(1, 443);
        long partlyFilled = excelComplex(2, 300);
        listings(new KaptListing("A90000001", "엑셀 하나", DONG), new KaptListing("A90000002", "엑셀 둘", DONG));
        doThrow(new ExternalDataRequestException("원천 오류")).when(kapt).fetchFee(eq("A90000002"), any(), any());
        failedBefore(ExternalDataSource.KAPT_COMPLEX, "kaptCode=A90000001");
        failedBefore(ExternalDataSource.KAPT_MAINTENANCE_FEE, "kaptCode=A90000001, searchDate=2026-10, 항목=LABOR");

        run();

        assertThat(pendingFailures()).containsExactly("kaptCode=A90000002, searchDate=2026-10, 항목=LABOR");
        assertThat(shownFee(filled)).isEqualTo(89_100);
        assertThat(shownFee(partlyFilled)).isEqualTo(85_100);
        verify(kapt, never()).fetchBasicInfo(anyString());
        verify(kapt, never()).fetchFee(eq("A90000001"), any(), any());
        verify(kapt, never()).fetchFee(anyString(), eq(OCTOBER.minusMonths(1)), any());

        clock.advance(Duration.ofDays(1));
        publish(OCTOBER, 50_000_000);
        run();
        assertThat(shownFee(partlyFilled)).isEqualTo(109_100);
        assertThat(shownFee(filled)).isEqualTo(89_100);
    }

    @Test
    void API로_받은_값은_엑셀로_덮지_않고_나중에_보인_단지는_엑셀로_채운다() throws Exception {
        long received = excelComplex(1, 443);
        receivedFromApi("A90000001", "경상북도 경주시 엑셀로 1", 443, new BigDecimal("36419.86"), 50_000_000);
        long added = excelComplex(2, 300);
        long unpublished = excelComplex(3, 443);
        receivedFromApi("A90000003", "경상북도 경주시 엑셀로 3", 443, new BigDecimal("18209.93"), 0);
        listings(new KaptListing("A90000001", "엑셀 하나", DONG), new KaptListing("A90000002", "엑셀 둘", DONG),
                new KaptListing("A90000003", "엑셀 셋", DONG));
        doThrow(new ExternalDataRequestException("원천 오류")).when(kapt).fetchFee(eq("A90000002"), any(), any());

        run();

        assertThat(shownFee(received)).isEqualTo(54_500);
        assertThat(shownFee(added)).isEqualTo(85_100);
        assertThat(shownFee(unpublished)).isEqualTo(89_100);
        verify(kapt, never()).fetchFee(eq("A90000003"), any(), any());
    }

    @Test
    void 값을_받기_전의_실패만_해결로_바꾼다() {
        excelComplex(1, 443);
        listings(new KaptListing("A90000001", "엑셀 하나", DONG));
        receivedFromApi("A90000001", "경상북도 경주시 엑셀로 1", 443, new BigDecimal("36419.86"), 50_000_000);
        clock.fixAt(NOW.minus(Duration.ofDays(8)));
        failedBefore(ExternalDataSource.KAPT_MAINTENANCE_FEE, "kaptCode=A90000001, searchDate=2026-10, 항목=LABOR");
        clock.fixAt(NOW);
        failedBefore(ExternalDataSource.KAPT_COMPLEX, "kaptCode=A90000001");

        run();

        assertThat(pendingFailures()).containsExactly("kaptCode=A90000001");
    }

    @Test
    void 단지_목록을_모두_받지_못하면_저장하지_않고_다음_실행에서_다시_받는다() {
        KaptListing listing = new KaptListing(CODE, "건천휴먼시아", DONG);
        when(kapt.fetchListings(1)).thenReturn(new KaptListingPage(2, List.of(listing)));
        when(kapt.fetchListings(2)).thenReturn(new KaptListingPage(2, List.of()));

        assertThat(runToFailure()).isEqualTo("ALL_TARGETS_FAILED");
        assertThat(count("kapt_complexes")).isZero();
        assertThat(pendingFailures()).containsExactly("단지 목록");

        listings(listing);
        run();
        assertThat(count("kapt_complexes")).isEqualTo(1);
        assertThat(pendingFailures()).isEmpty();
    }

    @Test
    void 첫_목록부터_거부되면_전체_실패이고_받아_둔_단지가_있으면_한_곳의_실패는_일부_실패다() {
        when(kapt.fetchListings(1)).thenThrow(new ExternalDataRequestException("서버 수집 키를 거부했습니다(HTTP 403)."));

        assertThat(runToFailure()).isEqualTo("ALL_TARGETS_FAILED");

        doReturn(new KaptListingPage(1, List.of(new KaptListing(CODE, "건천휴먼시아", DONG)))).when(kapt).fetchListings(1);
        doThrow(new ExternalDataRequestException("원천 오류")).when(kapt).fetchFee(CODE, OCTOBER, KaptFeeItem.CLEANING);
        run();
        clock.advance(Duration.ofDays(1));

        assertThat(runToFailure()).isEqualTo("PARTIAL");
    }

    @Test
    void 면적에_견줘_금액이_말이_안_되는_단지는_관리비를_보이지_않는다() throws Exception {
        publish(OCTOBER, 1_000_000);

        run();

        assertThat(shownFee()).isNull();
        assertThat(count("kapt_maintenance_fees")).isEqualTo(1);
    }

    @Test
    void 이어진_K_apt_단지가_없어지면_관리비도_비운다() throws Exception {
        run();
        jdbc.sql("UPDATE housing_complexes SET road_address = '경상북도 경주시 다른로 1', name = '다른 단지'").update();

        run();

        assertThat(shownFee()).isNull();
    }

    @Test
    void 관리자가_정한_K_apt_단지를_바로_따르고_다시_수집해도_지킨다() throws Exception {
        String other = "A78090102";
        listings(new KaptListing(CODE, "건천휴먼시아", DONG), new KaptListing(other, "건천다른단지", DONG));
        when(kapt.fetchBasicInfo(other)).thenReturn(
                new KaptBasicInfo("경상북도 경주시 건천읍 다른길 1", 200, new BigDecimal("9104.97")));
        run();
        assertThat(shownFee()).isEqualTo(89_100);
        kaptLink(get(LINK, complexId)).andExpect(jsonPath("$.data.decidedByAdmin").value(false))
                .andExpect(jsonPath("$.data.linkedKaptCode").value(CODE))
                .andExpect(jsonPath("$.data.fee.month").value("2026-10"))
                .andExpect(jsonPath("$.data.fee.commonFeePerArea").value(2244))
                .andExpect(jsonPath("$.data.candidates[*].kaptCode").value(Matchers.contains(other, CODE)));

        decideKapt(0, null).andExpect(jsonPath("$.data.linkedKaptCode").value(Matchers.nullValue()));
        assertThat(shownFee()).isNull();
        run();
        assertThat(shownFee()).isNull();

        clock.fixAt(NOW.plusSeconds(1));
        decideKapt(1, other).andExpect(jsonPath("$.data.linkedKaptCode").value(other));
        assertThat(shownFee()).isNull();
        run();
        assertThat(shownFee()).isEqualTo(178_300);

        kaptLink(delete(LINK, complexId).param("version", "2"))
                .andExpect(jsonPath("$.data.linkedKaptCode").value(CODE));
        assertThat(shownFee()).isEqualTo(89_100);
        assertThat(jdbc.sql("SELECT action FROM admin_data_changes WHERE resource_id = :id").param("id", complexId)
                .query(String.class).list()).hasSize(3).containsOnly("LINK_KAPT_COMPLEX");
    }

    @Test
    void 한_단지를_정해도_어느_쪽인지_몰라_잇지_않던_다른_단지는_그대로다() throws Exception {
        jdbc.sql("UPDATE housing_complexes SET road_address = '경상북도 경주시 건천읍 대곡용명길 29'").update();
        long other = complex("건천 다른단지", "경상북도 경주시 건천읍 대곡용명길 31", 442);
        run();
        assertThat(shownFee()).isNull();
        assertThat(shownFee(other)).isNull();

        decideKapt(0, CODE);
        run();

        assertThat(shownFee()).isEqualTo(89_100);
        assertThat(shownFee(other)).isNull();
    }

    @Test
    void 다른_작업이_먼저_바꾼_단지와_받지_않은_K_apt_단지는_거절한다() throws Exception {
        run();

        mockMvc.perform(admin(put(LINK, complexId)).content(kaptBody(7, CODE))).andExpect(status().isConflict());
        mockMvc.perform(admin(put(LINK, complexId)).content(kaptBody(0, "NOWHERE"))).andExpect(status().isConflict());

        assertThat(count("kapt_link_decisions")).isZero();
        assertThat(shownFee()).isEqualTo(89_100);
    }

    private ResultActions decideKapt(long version, String kaptCode) throws Exception {
        return kaptLink(put(LINK, complexId).content(kaptBody(version, kaptCode)));
    }

    private ResultActions kaptLink(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(admin(request)).andExpect(status().isOk());
    }

    private static MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder request) {
        return request.with(user("admin").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON);
    }

    private static String kaptBody(long version, String kaptCode) {
        if (kaptCode == null) {
            return "{\"version\":" + version + ",\"kaptCode\":null}";
        }
        return "{\"version\":" + version + ",\"kaptCode\":\"" + kaptCode + "\"}";
    }

    private DataPipelineExecutionStatus run() {
        var accepted = executions.start(DataPipelineType.MAINTENANCE_FEE_COLLECTION);
        task.get().run();
        return query.find(accepted.executionId()).status();
    }

    private String runToFailure() {
        var accepted = executions.start(DataPipelineType.MAINTENANCE_FEE_COLLECTION);
        task.get().run();
        return query.find(accepted.executionId()).failure().cause();
    }

    private void listings(KaptListing... listings) {
        when(kapt.fetchListings(1)).thenReturn(new KaptListingPage(listings.length, List.of(listings)));
    }

    private void receivedFromApi(String kaptCode, String address, int households, BigDecimal area, long octoberFee) {
        Timestamp lastWeek = Timestamp.from(NOW.minus(Duration.ofDays(7)));
        jdbc.sql("""
                INSERT INTO kapt_complexes (kapt_code, name, legal_dong_code, listed_at, road_address, household_count,
                    exclusive_area_total, info_collected_at)
                VALUES (:code, 'API 단지', :dong, :at, :address, :households, :area, :at)""")
                .param("code", kaptCode).param("dong", DONG).param("at", lastWeek).param("address", address)
                .param("households", households).param("area", area).update();
        jdbc.sql("""
                INSERT INTO kapt_maintenance_fees (kapt_code, fee_month, items, published, collected_at)
                VALUES (:code, '2026-10-01', :items, :published, :at)""")
                .param("code", kaptCode).param("items", "{\"LABOR\":{\"pay\":" + octoberFee + "}}")
                .param("published", octoberFee > 0).param("at", lastWeek).update();
    }

    private void failedBefore(ExternalDataSource source, String request) {
        failures.record(source, request, new ExternalDataRequestException("원천 오류"), LoggerFactory.getLogger(getClass()),
                "앞선 실행의 실패");
    }

    private long excelComplex(int number, int households) {
        return complex("엑셀 단지 " + number, "경상북도 경주시 엑셀로 " + number, households);
    }

    /** 단지 코드 순서로 CODE보다 앞에 오는 K-apt 단지 다섯 곳을 목록에 더한다. */
    private List<String> brokenComplexes() {
        List<String> codes = List.of("A00000011", "A00000012", "A00000013", "A00000014", "A00000015");
        List<KaptListing> listings = new ArrayList<>(List.of(new KaptListing(CODE, "건천휴먼시아", DONG)));
        codes.forEach(code -> listings.add(new KaptListing(code, "건천 " + code, DONG)));
        listings(listings.toArray(KaptListing[]::new));
        return codes;
    }

    /** 인건비가 공용관리비 전체인 단지. */
    private void publish(YearMonth month, long common) {
        doReturn(Map.of("amount", 0L)).when(kapt).fetchFee(anyString(), eq(month), any());
        doReturn(Map.of("pay", common)).when(kapt).fetchFee(anyString(), eq(month), eq(KaptFeeItem.LABOR));
    }

    /** 단지 상세가 39.72㎡ 주택형에 보이는 공용관리비. 모르면 null이다. */
    private Integer shownFee() throws Exception {
        return shownFee(complexId);
    }

    private Integer shownFee(long complexId) throws Exception {
        return JsonPath.read(mockMvc.perform(get("/api/v1/complexes/" + complexId)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.data.housingTypes[0].maintenanceFee");
    }

    private List<String> pendingFailures() {
        return jdbc.sql("SELECT request_description FROM external_data_collection_failures WHERE status = 'PENDING'")
                .query(String.class).list();
    }

    private int count(String table) {
        return jdbc.sql("SELECT COUNT(*) FROM " + table).query(Integer.class).single();
    }

    private long complex(String name, String address, int households) {
        long id = jdbc.sql("""
                INSERT INTO housing_complexes (name, source_complex_identifier, supply_type, road_address,
                    legal_dong_code, province_code, city_county_district_code, latitude, longitude, provider,
                    total_household_count)
                VALUES (:name, :key, 'NATIONAL_RENTAL', :address, :dong, '47', '47130', 35.84, 129.1, 'LH', :households)
                RETURNING id""")
                .param("name", name).param("key", UUID.randomUUID().toString()).param("address", address)
                .param("dong", DONG).param("households", households).query(Long.class).single();
        jdbc.sql("INSERT INTO housing_types (housing_complex_id, name, exclusive_area) VALUES (:id, '39', 39.72)")
                .param("id", id).update();
        return id;
    }
}
