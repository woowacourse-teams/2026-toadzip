package com.toadzip.backend.ingest.kapt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.global.config.TestClock;
import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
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
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@IntegrationTest
class MaintenanceFeeCollectionIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-28T00:00:00Z");
    private static final YearMonth OCTOBER = YearMonth.of(2026, 10);
    private static final String DONG = "4713025631";
    private static final String CODE = "A78090101";
    private static final String ADDRESS = "경상북도 경주시 건천읍 대곡용명길 27";

    @Autowired private DataPipelineExecutionService executions;
    @Autowired private DataPipelineExecutionQueryService query;
    @Autowired private KaptClient kapt;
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

        detail().andExpect(jsonPath("$.data.maintenance.month").value("2026-10"))
                .andExpect(jsonPath("$.data.maintenance.averageUsageFee.electricity").value(19_900))
                .andExpect(jsonPath("$.data.housingTypes[0].maintenanceFee").value(89_100));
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
        detail().andExpect(jsonPath("$.data.maintenance.month").value("2026-11"))
                .andExpect(jsonPath("$.data.housingTypes[0].maintenanceFee").value(109_100));
    }

    @Test
    void 아직_올리지_않은_달은_앞서_받은_달을_보이고_일주일_뒤에_다시_받는다() throws Exception {
        run();
        clock.advance(Duration.ofDays(5));
        YearMonth november = OCTOBER.plusMonths(1);
        publish(november, 0);

        run();
        detail().andExpect(jsonPath("$.data.maintenance.month").value("2026-10"));

        publish(november, 50_000_000);
        clock.advance(Duration.ofDays(6));
        run();
        detail().andExpect(jsonPath("$.data.maintenance.month").value("2026-10"));
        clock.advance(Duration.ofDays(1));
        run();
        detail().andExpect(jsonPath("$.data.maintenance.month").value("2026-11"));
    }

    @Test
    void 한_항목이라도_받지_못하면_저장하지_않고_하루_뒤에_다시_받는다() throws Exception {
        doThrow(new ExternalDataRequestException("원천 오류")).when(kapt)
                .fetchFee(CODE, OCTOBER, KaptFeeItem.WATER);

        assertThat(run()).isEqualTo(DataPipelineExecutionStatus.FAILED);
        detail().andExpect(jsonPath("$.data.maintenance").doesNotExist());
        assertThat(pendingFailures()).containsExactly(
                "kaptCode=A78090101, searchDate=2026-10, 항목=WATER");

        run();
        verify(kapt, times(1)).fetchFee(CODE, OCTOBER, KaptFeeItem.WATER);

        clock.advance(Duration.ofDays(1));
        publish(OCTOBER, 40_863_900);
        run();
        detail().andExpect(jsonPath("$.data.maintenance.month").value("2026-10"));
        assertThat(pendingFailures()).isEmpty();
    }

    @Test
    void 단지_목록을_모두_받지_못하면_저장하지_않고_다음_실행에서_다시_받는다() {
        KaptListing listing = new KaptListing(CODE, "건천휴먼시아", DONG);
        when(kapt.fetchListings(1)).thenReturn(new KaptListingPage(2, List.of(listing)));
        when(kapt.fetchListings(2)).thenReturn(new KaptListingPage(2, List.of()));

        run();
        assertThat(count("kapt_complexes")).isZero();
        assertThat(pendingFailures()).containsExactly("단지 목록");

        listings(listing);
        run();
        assertThat(count("kapt_complexes")).isEqualTo(1);
        assertThat(pendingFailures()).isEmpty();
    }

    @Test
    void 면적에_견줘_금액이_말이_안_되는_단지는_관리비를_보이지_않는다() throws Exception {
        publish(OCTOBER, 1_000_000);

        run();

        detail().andExpect(jsonPath("$.data.maintenance").doesNotExist());
        assertThat(count("kapt_maintenance_fees")).isEqualTo(1);
    }

    @Test
    void 이어진_K_apt_단지가_없어지면_관리비도_비운다() throws Exception {
        run();
        jdbc.sql("UPDATE housing_complexes SET road_address = '경상북도 경주시 다른로 1', name = '다른 단지'").update();

        run();

        detail().andExpect(jsonPath("$.data.maintenance").doesNotExist());
    }

    private DataPipelineExecutionStatus run() {
        var accepted = executions.start(DataPipelineType.MAINTENANCE_FEE_COLLECTION);
        task.get().run();
        return query.find(accepted.executionId()).status();
    }

    private void listings(KaptListing... listings) {
        when(kapt.fetchListings(1)).thenReturn(new KaptListingPage(listings.length, List.of(listings)));
    }

    /** 인건비가 공용관리비 전체이고, 개별사용료는 전기와 수도만 있는 단지. */
    private void publish(YearMonth month, long common) {
        doAnswer(invocation -> {
            KaptFeeItem item = invocation.getArgument(2);
            return switch (item) {
                case LABOR -> Map.of("pay", common);
                case ELECTRICITY -> Map.of("electC", 467_255L, "electP", 8_337_305L);
                case WATER -> Map.of("waterCoolC", 40_320L, "waterCoolP", 4_327_660L);
                default -> Map.of("amount", 0L);
            };
        }).when(kapt).fetchFee(anyString(), eq(month), any());
    }

    private ResultActions detail() throws Exception {
        return mockMvc.perform(get("/api/v1/complexes/" + complexId)).andExpect(status().isOk());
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
