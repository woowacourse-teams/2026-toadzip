package com.toadzip.backend.ingest.floorplan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.global.config.TestClock;
import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import com.toadzip.backend.ingest.lh.floorplan.repository.LhAnnouncementPageClient;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineCollectionScope;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineExecutionStatus;
import com.toadzip.backend.ingest.pipeline.domain.DataPipelineType;
import com.toadzip.backend.ingest.pipeline.service.DataPipelineExecutionQueryService;
import com.toadzip.backend.ingest.pipeline.service.DataPipelineExecutionService;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@IntegrationTest
class FloorPlanCollectionIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-28T00:00:00Z");
    private static final String HWASEONG = "경기도 화성시 동탄대로 900";
    private static final String PAJU = "경기도 파주시 독서울1길 40";

    @Autowired private DataPipelineExecutionService executions;
    @Autowired private DataPipelineExecutionQueryService query;
    @Autowired private LhAnnouncementPageClient pages;
    @Autowired private JdbcClient jdbc;
    @Autowired private MockMvc mockMvc;
    @Autowired private TestClock clock;
    @Autowired @Qualifier("dataPipelineExecutor") private Executor executor;
    private final AtomicReference<Runnable> task = new AtomicReference<>();

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbc.sql("""
                TRUNCATE announcements, housing_complexes, lh_announcement_catalog_entries, lh_announcement_pages,
                    gh_announcement_source, external_data_collection_failures CASCADE
                """).update();
    }

    @BeforeEach
    void captureTask() {
        clock.fixAt(NOW);
        doAnswer(invocation -> {
            task.set(invocation.getArgument(0));
            return null;
        }).when(executor).execute(any());
    }

    @Test
    void LH_공고_페이지의_평면도를_주소가_같은_단지에_붙여_로그인_없이_보여_준다() throws Exception {
        long complexId = complex("화성 행복주택", HWASEONG);
        long typeA = housingType(complexId, "26A", "26.80");
        housingType(complexId, "36A", "36.70");
        catalog("P1", "2026.12.09", NOW);
        page("P1", tab(HWASEONG), plan("26A(청년)", "1.jpg", "2.jpg"), plan("청년", "3.jpg", null));

        assertThat(run()).isEqualTo(DataPipelineExecutionStatus.COMPLETED);

        floorPlans(complexId)
                .andExpect(jsonPath("$.data.floorPlans.length()").value(2))
                .andExpect(jsonPath("$.data.floorPlans[0].typeName").value("26A"))
                .andExpect(jsonPath("$.data.floorPlans[0].imageUrl")
                        .value("https://apply.lh.or.kr/upload/Files/upload_dec/2026/1.jpg"))
                .andExpect(jsonPath("$.data.floorPlans[0].perspectiveImageUrl")
                        .value("https://apply.lh.or.kr/upload/Files/upload_dec/2026/2.jpg"))
                .andExpect(jsonPath("$.data.floorPlans[0].housingTypeIds[0]").value(typeA))
                .andExpect(jsonPath("$.data.floorPlans[0].source.agency").value("LH"))
                .andExpect(jsonPath("$.data.floorPlans[0].source.publishedDate").value("2026-12-09"))
                .andExpect(jsonPath("$.data.floorPlans[1].typeName").value("청년"))
                .andExpect(jsonPath("$.data.floorPlans[1].housingTypeIds").isEmpty());
    }

    @Test
    void 받은_페이지는_목록이_바뀔_때만_다시_받는다() {
        catalog("P1", "2026.12.09", NOW);
        page("P1", tab(HWASEONG), plan("26A", "1.jpg", null));

        run();
        run();
        verify(pages, times(1)).fetch(contains("panId=P1"));

        jdbc.sql("UPDATE lh_announcement_catalog_entries SET changed_at = :at").param("at", Timestamp.from(
                NOW.plusSeconds(60))).update();
        run();
        verify(pages, times(2)).fetch(contains("panId=P1"));
    }

    @Test
    void 자동_실행은_읽지_못한_페이지를_하루_간격으로_세_번까지만_받고_관리자_실행은_다시_받는다() throws Exception {
        long complexId = complex("화성 행복주택", HWASEONG);
        catalog("P1", "2026.12.09", NOW);
        page("P1", tab(HWASEONG), plan("26A", "1.jpg", null));
        run();
        jdbc.sql("UPDATE lh_announcement_catalog_entries SET changed_at = :at").param("at", Timestamp.from(
                NOW.plusSeconds(60))).update();
        reset(pages);
        when(pages.fetch(anyString())).thenReturn("<html>점검 중</html>");

        runAutomatically();
        runAutomatically();

        verify(pages, times(1)).fetch(anyString());
        floorPlans(complexId).andExpect(jsonPath("$.data.floorPlans.length()").value(1));
        for (int day = 1; day <= 4; day++) {
            clock.advance(Duration.ofDays(1));
            runAutomatically();
        }
        verify(pages, times(3)).fetch(anyString());
        floorPlans(complexId).andExpect(jsonPath("$.data.floorPlans.length()").value(1));

        reset(pages);
        page("P1", tab(HWASEONG), plan("26A", "1.jpg", null), plan("36B", "2.jpg", null));
        run();
        floorPlans(complexId).andExpect(jsonPath("$.data.floorPlans.length()").value(2));
    }

    @Test
    void 연결_장애는_페이지_문제로_남기지_않아_다음_실행에서_바로_다시_받는다() throws Exception {
        long complexId = complex("화성 행복주택", HWASEONG);
        catalog("P1", "2026.12.09", NOW);
        when(pages.fetch(anyString())).thenThrow(ExternalDataRequestException.retryable("HTTP 503"));
        run();
        floorPlans(complexId).andExpect(jsonPath("$.data.floorPlans").isEmpty());

        reset(pages);
        page("P1", tab(HWASEONG), plan("26A", "1.jpg", null));
        run();

        floorPlans(complexId).andExpect(jsonPath("$.data.floorPlans.length()").value(1));
    }

    @Test
    void 이어서_다섯_번_읽지_못하면_남은_공고를_받지_않고_다음_실행에서_먼저_받는다() {
        for (int number = 1; number <= 7; number++) {
            catalog("P" + number, "2026.12.0" + number, NOW);
        }
        when(pages.fetch(anyString())).thenReturn("<html>바뀐 화면</html>");

        run();

        verify(pages, times(5)).fetch(anyString());
        verify(pages, never()).fetch(contains("panId=P1"));

        run();

        verify(pages).fetch(contains("panId=P1"));
    }

    @Test
    void 파서를_고친_뒤_관리자_실행은_오래_실패한_공고보다_최근에_깨진_공고부터_받는다() throws Exception {
        for (int number = 1; number <= 5; number++) {
            catalog("P" + number, "2025.12.0" + number, NOW);
        }
        when(pages.fetch(anyString())).thenReturn("<html>없는 공고</html>");
        for (int attempt = 1; attempt <= 3; attempt++) {
            run();
        }
        clock.advance(Duration.ofMinutes(1));
        long complexId = complex("화성 행복주택", HWASEONG);
        catalog("P9", "2026.12.09", NOW);
        runAutomatically();
        page("P9", tab(HWASEONG), plan("26A", "1.jpg", null));

        run();

        floorPlans(complexId).andExpect(jsonPath("$.data.floorPlans.length()").value(1));
    }

    @Test
    void 이미_이어진_단지를_주소보다_먼저_따르고_연결이_바뀌면_옛_단지의_평면도를_비운다() throws Exception {
        long sameAddress = complex("주소가 같은 단지", HWASEONG);
        long linked = complex("관리자가 이은 단지", PAJU);
        long announcementId = announcement("LH:P1", "LH");
        catalog("P1", "2026.12.09", NOW);
        page("P1", tab(HWASEONG), plan("26A", "1.jpg", null));
        run();
        floorPlans(sameAddress).andExpect(jsonPath("$.data.floorPlans.length()").value(1));

        link(announcementId, "다른 이름", HWASEONG, linked);
        run();

        floorPlans(sameAddress).andExpect(jsonPath("$.data.floorPlans").isEmpty());
        floorPlans(linked).andExpect(jsonPath("$.data.floorPlans.length()").value(1));
    }

    @Test
    void 주소_표기가_달라도_공고에서_이름이_같은_단지_연결을_따른다() throws Exception {
        long linked = complex("새로 지은 단지", PAJU);
        catalog("P1", "2026.12.09", NOW);
        page("P1", tab("경기도 화성시 동탄지구 A1블록"), plan("26A", "1.jpg", null));
        link(announcement("LH:P1", "LH"), "LH 단지", "경기도 화성시 동탄2 A1BL", linked);

        run();

        floorPlans(linked).andExpect(jsonPath("$.data.floorPlans.length()").value(1));
    }

    @Test
    void 지번만_적힌_공고는_같은_시군에_이름이_같은_단지가_하나일_때만_붙인다() throws Exception {
        long namesake = complex("LH단지", HWASEONG);
        long elsewhere = complex("LH 단지", PAJU);
        catalog("P1", "2026.12.09", NOW);
        page("P1", tab("경기도 화성시 동탄동 12-3"), plan("26A", "1.jpg", null));

        run();

        floorPlans(namesake).andExpect(jsonPath("$.data.floorPlans.length()").value(1));
        floorPlans(elsewhere).andExpect(jsonPath("$.data.floorPlans").isEmpty());

        complex("LH 단지", "경기도 화성시 동탄대로 901");
        run();

        floorPlans(namesake).andExpect(jsonPath("$.data.floorPlans").isEmpty());
    }

    @Test
    void 주소를_못_맞춘_공고는_같은_LH_단지_번호로_정해진_단지를_따른다() throws Exception {
        long complexId = complex("화성 행복주택", HWASEONG);
        catalog("P1", "2026.12.09", NOW);
        catalog("P2", "2025.12.09", NOW);
        page("P1", tab(HWASEONG), plan("26A", "1.jpg", null));
        page("P2", tab("경기도 화성시 동탄지구 A1블록"), plan("36A", "9.jpg", null));

        run();

        floorPlans(complexId).andExpect(jsonPath("$.data.floorPlans[*].typeName").value(
                Matchers.contains("26A", "36A")));
    }

    @Test
    void 같은_LH_단지_번호가_서로_다른_단지로_정해지면_주소를_못_맞춘_공고는_붙이지_않는다() throws Exception {
        long first = complex("첫 단지", HWASEONG);
        long second = complex("둘째 단지", PAJU);
        catalog("P1", "2026.12.09", NOW);
        catalog("P2", "2025.12.09", NOW);
        catalog("P3", "2024.12.09", NOW);
        page("P1", tab(HWASEONG), plan("26A", "1.jpg", null));
        page("P2", tab(PAJU), plan("36A", "2.jpg", null));
        page("P3", tab("경기도 화성시 동탄지구 A1블록"), plan("46A", "3.jpg", null));

        run();

        floorPlans(first).andExpect(jsonPath("$.data.floorPlans[*].typeName").value(Matchers.contains("26A")));
        floorPlans(second).andExpect(jsonPath("$.data.floorPlans[*].typeName").value(Matchers.contains("36A")));
    }

    @Test
    void 공고_하나에_단지가_여럿이면_이어진_단지마다_제_평면도만_붙인다() throws Exception {
        long first = complex("첫 단지", "서울특별시 중구 세종대로 1");
        long second = complex("둘째 단지", "서울특별시 중구 세종대로 2");
        long announcementId = announcement("LH:P1", "LH");
        catalog("P1", "2026.12.09", NOW);
        link(announcementId, "동탄 A1", "경기도 화성시 동탄 A1블록", first);
        link(announcementId, "동탄 A2", "경기도 화성시 동탄 A2블록", second);
        when(pages.fetch(contains("panId=P1&"))).thenReturn(html(
                tab(0, "동탄 A1", "경기도 화성시 동탄 A1블록") + tab(1, "동탄 A2", "경기도 화성시 동탄 A2블록"),
                "[" + plan("26A", "1.jpg", null) + "],[" + plan("36A", "2.jpg", null) + "]"));

        run();

        floorPlans(first).andExpect(jsonPath("$.data.floorPlans[*].typeName").value(Matchers.contains("26A")));
        floorPlans(second).andExpect(jsonPath("$.data.floorPlans[*].typeName").value(Matchers.contains("36A")));
    }

    @Test
    void 한_단지의_평면도가_바뀌어도_다른_단지의_평면도는_그대로다() throws Exception {
        long unchanged = complex("그대로인 단지", HWASEONG);
        long changed = complex("바뀌는 단지", PAJU);
        catalog("P1", "2026.12.09", NOW);
        catalog("P2", "2026.12.08", NOW);
        page("P1", tab(HWASEONG), plan("26A", "1.jpg", null));
        page("P2", tab(PAJU), plan("36A", "2.jpg", null));
        run();

        jdbc.sql("UPDATE lh_announcement_catalog_entries SET changed_at = :at WHERE pan_id = 'P2'")
                .param("at", Timestamp.from(NOW.plusSeconds(60))).update();
        page("P2", tab(PAJU), plan("46A", "3.jpg", null));
        run();

        floorPlans(unchanged).andExpect(jsonPath("$.data.floorPlans[*].typeName").value(Matchers.contains("26A")));
        floorPlans(changed).andExpect(jsonPath("$.data.floorPlans[*].typeName").value(Matchers.contains("46A")));
    }

    @Test
    void 관리자가_정한_평면도는_새_공고를_수집해도_그대로다() throws Exception {
        long complexId = complex("화성 행복주택", HWASEONG);
        long typeId = housingType(complexId, "26", "26.80");
        long noPlan = housingType(complexId, "36A", "36.70");
        catalog("P1", "2025.12.09", NOW);
        page("P1", tab(HWASEONG), plan("청년", "1.jpg", null), plan("36A", "2.jpg", null));
        run();
        decide(complexId, typeId, "https://apply.lh.or.kr/upload/Files/upload_dec/2026/1.jpg");
        decide(complexId, noPlan);

        catalog("P2", "2026.12.09", NOW);
        page("P2", tab(HWASEONG), plan("청년", "9.jpg", null), plan("36A", "8.jpg", null));
        run();

        floorPlans(complexId)
                .andExpect(jsonPath("$.data.floorPlans.length()").value(2))
                .andExpect(jsonPath("$.data.floorPlans[0].imageUrl").value(Matchers.endsWith("/8.jpg")))
                .andExpect(jsonPath("$.data.floorPlans[0].housingTypeIds").isEmpty())
                .andExpect(jsonPath("$.data.floorPlans[1].imageUrl").value(Matchers.endsWith("/1.jpg")))
                .andExpect(jsonPath("$.data.floorPlans[1].housingTypeIds").value(Matchers.contains((int) typeId)));
    }

    @Test
    void 숨긴_평면도는_다시_수집해도_보이지_않고_이른_공고의_같은_형으로_채운다() throws Exception {
        long complexId = complex("화성 행복주택", HWASEONG);
        catalog("P1", "2026.12.09", NOW);
        page("P1", tab(HWASEONG), plan("26A", "wrong.jpg", null));
        catalog("P0", "2025.12.09", NOW);
        page("P0", tab(HWASEONG), plan("26A", "right.jpg", null));
        run();
        String wrong = JsonPath.read(floorPlans(complexId).andReturn().getResponse().getContentAsString(),
                "$.data.floorPlans[0].imageUrl");
        assertThat(wrong).contains("wrong.jpg");

        mockMvc.perform(put("/api/admin/housing-complexes/{id}/hidden-floor-plans", complexId)
                .with(user("admin").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"imageUrls\":[\"" + wrong + "\"]}")).andExpect(status().isOk());
        floorPlans(complexId).andExpect(jsonPath("$.data.floorPlans").isEmpty());
        run();

        floorPlans(complexId).andExpect(jsonPath("$.data.floorPlans.length()").value(1))
                .andExpect(jsonPath("$.data.floorPlans[0].imageUrl").value(Matchers.containsString("right.jpg")));
    }

    @Test
    void GH가_지운_주택형_그림을_숨기면_같은_공고의_지구_그림으로_채운다() throws Exception {
        long complexId = complex("평택고덕 단지", PAJU);
        link(announcement("GH:809", "GH"), "평택고덕 지구", "경기도 평택시 고덕동 1", complexId);
        jdbc.sql("""
                INSERT INTO gh_announcement_source (source_key, pbanc_no, board, kind_code, title, supply_type, region,
                    posted_date, original_url, list_url, collected_at, districts)
                VALUES ('GH:809', '809', 'RENTAL_HOUSE', '01', '평택고덕 행복주택 모집', '행복주택', '평택', DATE '2026-05-01',
                    'https://apply.gh.or.kr/809', 'https://apply.gh.or.kr', now(), :districts)
                """).param("districts", """
                [{"name":"평택고덕 지구","images":[{"name":"26A 평면도","url":"https://gh/26a"},
                  {"name":"26B 평면도","url":"https://gh/26b"}],
                  "housingTypes":[
                    {"name":"26A1 청년","exclusiveArea":"26.50","detail":{"images":["https://gh/image?1&atchFlag=gp"]}},
                    {"name":"26B 청년","exclusiveArea":"26.80","detail":{"images":["https://gh/image?2&atchFlag=gp"]}}]}]
                """).update();
        run();
        floorPlans(complexId).andExpect(jsonPath("$.data.floorPlans[*].imageUrl").value(Matchers.contains(
                "https://gh/image?1&atchFlag=gp", "https://gh/image?2&atchFlag=gp")));

        mockMvc.perform(put("/api/admin/housing-complexes/{id}/hidden-floor-plans", complexId)
                .with(user("admin").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"imageUrls\":[\"https://gh/image?1&atchFlag=gp\"]}"))
                .andExpect(status().isOk());
        run();

        floorPlans(complexId).andExpect(jsonPath("$.data.floorPlans[*].imageUrl").value(Matchers.containsInAnyOrder(
                "https://gh/26a", "https://gh/image?2&atchFlag=gp")));
    }

    @Test
    void 휴지통_주택형에_정한_평면도는_새_공고의_그림을_막지_않는다() throws Exception {
        long complexId = complex("화성 행복주택", HWASEONG);
        long typeId = housingType(complexId, "26", "26.80");
        catalog("P1", "2025.12.09", NOW);
        page("P1", tab(HWASEONG), plan("청년", "1.jpg", null));
        run();
        decide(complexId, typeId, "https://apply.lh.or.kr/upload/Files/upload_dec/2026/1.jpg");
        jdbc.sql("UPDATE housing_types SET admin_deleted = true").update();

        catalog("P2", "2026.12.09", NOW);
        page("P2", tab(HWASEONG), plan("청년", "9.jpg", null));
        run();

        floorPlans(complexId).andExpect(jsonPath("$.data.floorPlans.length()").value(1))
                .andExpect(jsonPath("$.data.floorPlans[0].imageUrl").value(Matchers.endsWith("/9.jpg")));
    }

    @Test
    void GH는_저장된_공고_원천의_평면도만_붙이고_모집하지_않는_형은_지구_그림으로_채운다() throws Exception {
        long complexId = complex("다산 단지", PAJU);
        long labeled = complex("그림 이름에 형을 적은 단지", HWASEONG);
        long typeId = housingType(complexId, "72A", "72.98");
        long announcementId = announcement("GH:808", "GH");
        link(announcementId, "다산 지구", "경기도 남양주시 다산동 1", complexId);
        link(announcementId, "동탄 지구", "경기도 화성시 동탄동 1", labeled);
        jdbc.sql("""
                INSERT INTO gh_announcement_source (source_key, pbanc_no, board, kind_code, title, supply_type, region,
                    posted_date, original_url, list_url, collected_at, districts)
                VALUES ('GH:808', '808', 'RENTAL_HOUSE', '01', '다산 장기전세 모집', '장기전세', '남양주', DATE '2026-05-01',
                    'https://apply.gh.or.kr/808', 'https://apply.gh.or.kr', now(), :districts)
                """).param("districts", """
                [{"name":"다산 지구","images":[{"name":"조감도","url":"https://gh/main"},
                  {"name":"세대평면도(72A)","url":"https://gh/72a"},{"name":"평면도[84B_신혼부부]","url":"https://gh/84b"}],
                  "housingTypes":[{"houseTypeCode":"72A","name":"72A 신혼부부","exclusiveArea":"72.98","detail":{"images":[
                    "https://gh/image?atchFileSn=1&atchFlag=gp","https://gh/image?atchFileSn=2&atchFlag=tdp"]}}]},
                 {"name":"동탄 지구","images":[{"name":"조감도","url":"https://gh/main"},
                  {"name":"평면도(49형)","url":"https://gh/49"}],"housingTypes":[]},
                 {"name":"이어지지 않은 지구","images":[{"name":"평면도(59형)","url":"https://gh/59"}],"housingTypes":[]}]
                """).update();

        assertThat(run()).isEqualTo(DataPipelineExecutionStatus.COMPLETED);

        floorPlans(complexId)
                .andExpect(jsonPath("$.data.floorPlans[*].typeName").value(Matchers.contains("72A", "84B")))
                .andExpect(jsonPath("$.data.floorPlans[0].exclusiveArea").value(72.98))
                .andExpect(jsonPath("$.data.floorPlans[0].imageUrl").value("https://gh/image?atchFileSn=1&atchFlag=gp"))
                .andExpect(jsonPath("$.data.floorPlans[0].perspectiveImageUrl").doesNotExist())
                .andExpect(jsonPath("$.data.floorPlans[0].housingTypeIds[0]").value(typeId))
                .andExpect(jsonPath("$.data.floorPlans[0].source.agency").value("GH"));
        floorPlans(labeled)
                .andExpect(jsonPath("$.data.floorPlans.length()").value(1))
                .andExpect(jsonPath("$.data.floorPlans[0].typeName").value("49형"))
                .andExpect(jsonPath("$.data.floorPlans[0].imageUrl").value("https://gh/49"));
    }

    @Test
    void LH_공공데이터_평면도는_분양전환_공공임대_단지에만_붙이고_적힌_면적으로_주택형을_찾는다() throws Exception {
        String address = "강원특별자치도 원주시 혁신로 346";
        long happyHousing = complex("같은 주소 행복주택", address);
        long publicRental = complex("푸른숨9단지", address);
        jdbc.sql("UPDATE housing_complexes SET supply_type = 'PUBLIC_RENTAL' WHERE id = :id")
                .param("id", publicRental).update();
        long typeId = housingType(publicRental, "59", "59.81");

        assertThat(run()).isEqualTo(DataPipelineExecutionStatus.COMPLETED);

        String plan = "$.data.floorPlans[?(@.typeName == '59A')]";
        floorPlans(happyHousing).andExpect(jsonPath("$.data.floorPlans").isEmpty());
        floorPlans(publicRental)
                .andExpect(jsonPath(plan + ".housingTypeIds[*]").value((int) typeId))
                .andExpect(jsonPath(plan + ".exclusiveArea").value(59.81))
                .andExpect(jsonPath(plan + ".imageUrl")
                        .value(Matchers.contains(Matchers.startsWith("/floor-plans/lh/"))))
                .andExpect(jsonPath(plan + ".source.kind").value("OPEN_DATA"));
    }

    @Test
    void 없는_단지와_휴지통_단지는_찾을_수_없음이다() throws Exception {
        long complexId = complex("휴지통 단지", HWASEONG);
        jdbc.sql("UPDATE housing_complexes SET admin_deleted = true WHERE id = :id").param("id", complexId).update();

        for (long id : new long[]{complexId, Long.MAX_VALUE}) {
            mockMvc.perform(get("/api/v1/complexes/{id}/floor-plans", id)).andExpect(status().isNotFound());
        }
    }

    private void decide(long complexId, long typeId, String... imageUrls) throws Exception {
        long version = jdbc.sql("SELECT version FROM housing_complexes WHERE id = :id").param("id", complexId)
                .query(Long.class).single();
        String images = Stream.of(imageUrls).map(url -> "\"" + url + "\"").collect(Collectors.joining(","));
        mockMvc.perform(put("/api/admin/housing-complexes/{id}/housing-types/{typeId}/floor-plans", complexId, typeId)
                        .with(user("admin").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":" + version + ",\"imageUrls\":[" + images + "]}"))
                .andExpect(status().isOk());
    }

    private DataPipelineExecutionStatus run() {
        var accepted = executions.start(DataPipelineType.FLOOR_PLAN_COLLECTION);
        task.get().run();
        return query.find(accepted.executionId()).status();
    }

    private void runAutomatically() {
        executions.startScheduled(DataPipelineType.FLOOR_PLAN_COLLECTION, clock.instant(),
                DataPipelineCollectionScope.INCREMENTAL);
        task.get().run();
    }

    private ResultActions floorPlans(long complexId) throws Exception {
        return mockMvc.perform(get("/api/v1/complexes/{id}/floor-plans", complexId)).andExpect(status().isOk());
    }

    private void page(String panId, String tab, String... plans) {
        when(pages.fetch(contains("panId=" + panId + "&"))).thenReturn(html(tab, "[" + String.join(",", plans) + "]"));
    }

    private static String html(String tabs, String floorPlans) {
        return "<html>" + tabs + "<script>\n\tvar wrtancFloorplan = JSON.parse('[" + floorPlans
                + "]');\n</script></html>";
    }

    private static String tab(String address) {
        return tab(0, "LH 단지", address);
    }

    private static String tab(int index, String name, String address) {
        return "<div id=\"wrtancSbdTab" + index + "\"><h4>" + name + "</h4><ul><li>소재지 : " + address + "</li></ul>"
                + "<h4>주택형 안내</h4></div>";
    }

    private static String plan(String name, String file, String perspective) {
        String perspectiveFields = perspective == null ? ""
                : ",\"persCmnAhflPth\":\"/Files/upload/2026/\",\"persCmnPhyAhflNm\":\"" + perspective + "\"";
        return "{\"htyNna\":\"" + name + "\",\"sbdLgoNo\":\"C1\",\"cmnAhflPth\":\"/Files/upload/2026/\","
                + "\"cmnPhyAhflNm\":\"" + file + "\"" + perspectiveFields + "}";
    }

    private void catalog(String panId, String noticeDate, Instant changedAt) {
        UUID recordId = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO source_collection_records (
                    id, version, source, started_at, finished_at, status, stored_row_count)
                VALUES (:id, 0, 'LH_ANNOUNCEMENT_CATALOG', now(), now(), 'SUCCESS', 1)
                """).param("id", recordId).update();
        jdbc.sql("""
                INSERT INTO lh_announcement_catalog_entries (version, source_key, pan_id, connection_system_division_code,
                    upper_announcement_type_code, announcement_type_code, supply_info_type_code, announcement_name,
                    status, notice_date, detail_url, raw_payload, changed_at, collected_at, present_in_latest_catalog,
                    last_collection_record_id)
                VALUES (0, :panId, :panId, '03', '06', '10', '063', '행복주택 입주자 모집', '공고중', :noticeDate,
                    'https://apply.lh.or.kr/page?panId=' || :panId || '&mi=1026', '{}', :changedAt, :changedAt, true,
                    :record)
                """).param("panId", panId).param("noticeDate", noticeDate)
                .param("changedAt", Timestamp.from(changedAt)).param("record", recordId).update();
    }

    private long complex(String name, String roadAddress) {
        return jdbc.sql("""
                INSERT INTO housing_complexes (source_complex_identifier, name, admin_deleted, supply_type, provider,
                    road_address, pnu, legal_dong_code, province_code, city_county_district_code, latitude, longitude,
                    total_household_count, parking_space_count)
                VALUES (:identifier, :name, false, 'HAPPY_HOUSING', 'LH', :address, 'pnu', '11110', '41', '590',
                    37.2, 127.1, 10, 10) RETURNING id
                """).param("identifier", "FLOOR-PLAN-" + UUID.randomUUID()).param("name", name)
                .param("address", roadAddress).query(Long.class).single();
    }

    private long housingType(long complexId, String name, String area) {
        return jdbc.sql("""
                INSERT INTO housing_types (housing_complex_id, name, exclusive_area)
                VALUES (:complexId, :name, CAST(:area AS NUMERIC)) RETURNING id
                """).param("complexId", complexId).param("name", name).param("area", area)
                .query(Long.class).single();
    }

    private long announcement(String key, String agency) {
        return jdbc.sql("""
                INSERT INTO announcements (source_announcement_identifier, followed_source_key, name, provider,
                    supply_type, status, posted_date, original_url, application_schedule_reviewed,
                    followed_source_confirmed, view_count)
                VALUES (:key, :key, '행복주택 입주자 모집', :agency, 'HAPPY_HOUSING', 'ORIGINAL', DATE '2026-12-09',
                    'https://official.test', false, false, 0) RETURNING id
                """).param("key", key).param("agency", agency).query(Long.class).single();
    }

    private void link(long announcementId, String name, String address, long complexId) {
        jdbc.sql("""
                INSERT INTO agency_complexes (announcement_id, source_complex_name, road_address, present_in_source,
                    housing_complex_id, link_method, linked_by, linked_at)
                VALUES (:announcementId, :name, :address, true, :complexId, 'AUTO', '테스트', now())
                """).param("announcementId", announcementId).param("name", name).param("address", address)
                .param("complexId", complexId).update();
    }
}
