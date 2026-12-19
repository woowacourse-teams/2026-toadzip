package com.toadzip.backend.ingest.gh.refinement.service;

import com.toadzip.backend.ingest.collection.board.service.BoardAnnouncementCollection;
import com.toadzip.backend.ingest.gh.collection.domain.GhAnnouncementSource;
import com.toadzip.backend.ingest.refinement.service.BoardAnnouncementRefinementService;
import static com.toadzip.backend.ingest.gh.collection.domain.GhAnnouncementBoard.RENTAL_HOUSE;
import static com.toadzip.backend.ingest.pipeline.service.IngestExecutionExtension.owned;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.fixture.SupplySheetInputs;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.ingest.collection.fixture.GhAnnouncementFixtures;
import com.toadzip.backend.ingest.collection.fixture.GhAnnouncementFixtures.Row;
import com.toadzip.backend.ingest.failure.repository.ExternalDataCollectionFailureRepository;
import com.toadzip.backend.ingest.gh.collection.repository.GhAnnouncementExternalRepository;
import com.toadzip.backend.ingest.gh.collection.repository.GhAnnouncementSourceRepository;
import com.toadzip.backend.ingest.refinement.service.BoardRefinementSource;
import com.toadzip.backend.notification.delivery.repository.NotificationOutboxRepository;
import com.toadzip.backend.writeownership.service.WriteOwnershipService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.Sql.ExecutionPhase;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** GH 원천이 정제·관리자 단지 확인·PDF 보정 공개를 거쳐 사용자에게 나가는 흐름과, 그 뒤 재정제가 관리자 작업을 덮지 않는지 본다. */
@SpringBootTest(properties = {"spring.main.web-application-type=servlet", "ingest.gh.request-interval=0s",
        "ingest.gh.lookback-days=0", "app.notification.publisher-enabled=true",
        "app.notification.activation-at=2026-01-01T00:00:00Z"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
// 트랜잭션 없이 커밋하는 테스트라, 보정 화면이 쓰는 품질 비교 표를 만든 뒤 지워 다른 테스트의 같은 스크립트와 겹치지 않게 한다.
@Sql("/db/migration/V20261016_01__quality_comparison_workflow.sql")
@Sql(statements = {"DROP TABLE IF EXISTS admin_comparison_checks", "DROP TABLE IF EXISTS admin_comparison_sources"},
        executionPhase = ExecutionPhase.AFTER_TEST_METHOD)
class GhAnnouncementPublishFlowIntegrationTest {

    private static final Row ROW = new Row("801", "국민임대", "다산 국민임대주택 예비입주자 모집공고", "2026-07-10");

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private WriteOwnershipService ownership;
    @Autowired private BoardAnnouncementRefinementService refinement;
    @Autowired private BoardRefinementSource<GhAnnouncementSource> refiner;
    @Autowired @Qualifier("ghAnnouncementCollection") private BoardAnnouncementCollection collection;
    @Autowired private GhAnnouncementSourceRepository sources;
    @Autowired private ExternalDataCollectionFailureRepository failures;
    @Autowired private HousingComplexRepository complexes;
    @MockitoBean private GhAnnouncementExternalRepository externalRepository;
    @MockitoSpyBean private NotificationOutboxRepository outbox;

    @BeforeEach
    void housingTypeDetails() {
        when(externalRepository.fetchHousingTypeDetail(any(), any())).thenAnswer(invocation ->
                GhAnnouncementFixtures.housingTypeDetail(invocation.<Map<String, String>>getArgument(1).get("houseTyCd")));
    }

    @AfterEach
    void cleanUp() {
        String announcement = "(SELECT id FROM announcements WHERE source_announcement_identifier = 'GH:801')";
        jdbc.update("DELETE FROM notification_outbox_events WHERE source_identifier = 'GH:801'");
        jdbc.update("DELETE FROM admin_supply_corrections WHERE announcement_id IN " + announcement);
        jdbc.update("DELETE FROM admin_data_changes WHERE resource_type = 'ANNOUNCEMENT' AND resource_id IN "
                + announcement);
        jdbc.update("DELETE FROM supply_rows WHERE announcement_id IN " + announcement);
        jdbc.update("DELETE FROM announcement_complexes WHERE announcement_id IN " + announcement);
        jdbc.update("DELETE FROM announcement_attachments WHERE announcement_id IN " + announcement);
        jdbc.update("DELETE FROM announcements WHERE source_announcement_identifier = 'GH:801'");
        jdbc.update("DELETE FROM housing_complexes WHERE name IN ('잘못 고른 다산 단지', '관리자가 고른 다산 단지')");
        sources.deleteAll();
        failures.deleteAll();
    }

    @Test
    void 관리자가_공고문으로_공급표를_쓰고_단지를_골라_공개를_요청한_GH_공고만_공개되고_그_뒤_재정제는_정본을_덮지_않는다() throws Exception {
        long wrong = complex("잘못 고른 다산 단지");
        collect(ROW);
        owned(ownership, () -> GhRefinementTestSupport.refineAll(refinement, refiner, sources));
        long id = announcementId();
        // 정제는 준비 단지만 만들어 제품 단지를 미리 고른다. 공급표(정본)와 정본 공고 단지는 공고문으로 확정할 때 생긴다.
        assertThat(agencyComplexLink(id)).isEqualTo(wrong);
        assertThat(canonical(id)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM announcement_complexes WHERE announcement_id = ?",
                Long.class, id)).isZero();
        assertThat(data("/api/admin/announcements/" + id + "/supply-corrections").path("supplyConfirmed").asBoolean())
                .isFalse();
        assertThat(releaseStatus(id)).isEqualTo("UNCONFIRMED");

        // 관리자는 공고문(PDF) 보정에서 공급표를 쓰고 단지를 고른다. 준비 단지의 자동 연결은 그대로다.
        long right = complex("관리자가 고른 다산 단지");
        apply(id, publishRequest(id, right));
        assertThat(releaseStatus(id)).isEqualTo("PUBLISHED");
        assertThat(canonical(id)).extracting(row -> row.get("winner_count")).containsExactly(90);
        assertThat(jdbc.queryForObject("SELECT housing_complex_id FROM announcement_complexes WHERE id = ?",
                Long.class, dasanComplexId(id))).isEqualTo(right);
        assertThat(agencyComplexLink(id)).isEqualTo(wrong);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_outbox_events WHERE source_identifier = 'GH:801'",
                Long.class)).isOne();

        collect(new Row("801", ROW.supplyType(), "[정정] " + ROW.title(), ROW.postedDate()));
        // 기관 원천의 공급 수가 달라져도 정제는 확정한 정본을 쓰지 않는다.
        changeSourceSupplyCount("120", "80");
        owned(ownership, () -> GhRefinementTestSupport.refineAll(refinement, refiner, sources));
        assertThat(jdbc.queryForObject("SELECT name FROM announcements WHERE id = ?", String.class, id))
                .isEqualTo(ROW.title());
        assertThat(jdbc.queryForObject("SELECT source_review_required FROM announcements WHERE id = ?",
                Boolean.class, id)).isTrue();
        assertThat(canonical(id)).extracting(row -> row.get("winner_count")).containsExactly(90);
    }

    private long complex(String name) {
        return complexes.saveAndFlush(HousingComplex.create(name, UUID.randomUUID().toString(), RentalType.NATIONAL_RENTAL,
                Address.create("경기도 남양주시 다산순환로 20", "4136010100161070000", "4136010100", "41", "41360",
                        new BigDecimal("37.600000"), new BigDecimal("127.150000")),
                100, AgencyCode.GH, LocalDate.of(2020, 6, 30), "INDIVIDUAL", "APARTMENT", "STAIR", true, 80, null, 0)).getId();
    }

    private void collect(Row row) {
        when(externalRepository.fetchList(RENTAL_HOUSE, 1)).thenReturn(GhAnnouncementFixtures.list(RENTAL_HOUSE, 1, 1, row));
        when(externalRepository.fetchDetail(RENTAL_HOUSE, row.pbancNo(), "01"))
                .thenReturn(GhAnnouncementFixtures.detail(RENTAL_HOUSE, row));
        owned(ownership, collection::collect);
    }

    private void changeSourceSupplyCount(String from, String to) {
        int changed = jdbc.update("""
                UPDATE gh_announcement_source SET districts = replace(districts, ?, ?)
                WHERE pbanc_no = '801' AND strpos(districts, ?) > 0
                """, "\"supplyCount\":\"" + from + "\"", "\"supplyCount\":\"" + to + "\"",
                "\"supplyCount\":\"" + from + "\"");
        assertThat(changed).isOne();
    }

    private long announcementId() {
        return jdbc.queryForObject("SELECT id FROM announcements WHERE source_announcement_identifier = 'GH:801'",
                Long.class);
    }

    /** 정제가 다산 준비 단지에 고른 제품 단지. */
    private long agencyComplexLink(long id) {
        return jdbc.queryForObject("""
                SELECT housing_complex_id FROM agency_complexes
                WHERE announcement_id = ? AND source_complex_name = '다산 센트럴파크6단지'
                """, Long.class, id);
    }

    private long dasanComplexId(long id) {
        return jdbc.queryForObject("""
                SELECT id FROM announcement_complexes WHERE announcement_id = ? AND source_complex_name = '다산 센트럴파크6단지'
                """, Long.class, id);
    }

    /** 공고 공급표(정본) 공급행. */
    private List<Map<String, Object>> canonical(long id) {
        return jdbc.queryForList("""
                SELECT r.announcement_complex_id,
                    (SELECT sum(q.household_count) FROM supply_quotas q WHERE q.kind = 'WINNER' AND EXISTS (
                        SELECT 1 FROM supply_quota_members m JOIN supply_row_targets c ON c.id = m.supply_row_target_id
                        WHERE m.supply_quota_id = q.id AND c.supply_row_id = r.id))::int AS winner_count
                FROM supply_rows r WHERE r.announcement_id = ? ORDER BY r.display_order
                """, id);
    }

    private String releaseStatus(long id) {
        return jdbc.queryForObject("SELECT release_status FROM announcements WHERE id = ?", String.class, id);
    }

    /**
     * 새 공고 알림은 공개한 트랜잭션 안에서 쌓인다. 알림을 쌓은 뒤 같은 트랜잭션이 실패하면 공개도 알림도 남지 않아야 한다. 공개가 커밋된 뒤
     * 알림을 따로 쌓으면 공개만 남는다.
     */
    @Test
    void 공개한_트랜잭션이_새_공고_알림을_쌓은_뒤_실패하면_공개와_알림이_함께_되돌아간다() throws Exception {
        collect(ROW);
        owned(ownership, () -> GhRefinementTestSupport.refineAll(refinement, refiner, sources));
        long id = announcementId();
        long right = complex("관리자가 고른 다산 단지");
        NotificationOutboxRepository target = AopTestUtils.getUltimateTargetObject(outbox);
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("after-outbox-probe");
        }).when(target).appendNewAnnouncement(any(Announcement.class));

        submit(id, publishRequest(id, right)).andExpect(status().isInternalServerError());

        assertThat(releaseStatus(id)).isEqualTo("UNCONFIRMED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_outbox_events WHERE source_identifier = 'GH:801'",
                Long.class)).isZero();
    }

    /** 공고문 공급표를 쓰고 단지를 골라 공개를 요청하는 보정. */
    private ObjectNode publishRequest(long id, long complexId) throws Exception {
        var correction = request(id);
        var sheet = (ObjectNode) correction.path("correction").path("sheet");
        sheet.withArray("housingTypes").addObject().put("key", "new:33a").put("complexName", "다산 센트럴파크6단지")
                .put("housingComplexId", complexId).put("name", "33A").put("category", "RESUPPLY")
                .put("displayOrder", 0);
        sheet.withArray("targets").addObject().put("key", "new:general").put("label", "일반").put("displayOrder", 0);
        sheet.withArray("cells").addObject().put("key", "new:cell").put("housingType", "new:33a")
                .put("target", "new:general").put("displayOrder", 0);
        sheet.withArray("quotas").addObject().put("kind", "WINNER").put("count", 90).putArray("members")
                .add("new:cell");
        correction.withArray("fields").add("rentalType").add("recruitmentType").add("applicationStartDate")
                .add("applicationEndDate").add("winnerAnnouncementDate");
        correction.put("publish", true);
        return correction;
    }

    private ObjectNode request(long id) throws Exception {
        var state = data("/api/admin/announcements/" + id + "/json-corrections");
        var document = (ObjectNode) json.readTree(new ClassPathResource("announcement/import-v1-valid.json")
                .getInputStream());
        var request = json.createObjectNode();
        request.put("snapshotToken", state.path("snapshotToken").asText());
        request.set("document", document);
        request.putArray("fields");
        request.putArray("schedules");
        request.putArray("attachments");
        var correction = request.putObject("correction");
        correction.put("operationId", UUID.randomUUID().toString());
        correction.put("snapshotToken", state.path("supply").path("snapshotToken").asText());
        correction.put("reason", "공식 공고문에서 확인");
        correction.put("sourceUrl", "https://example.com/notice");
        correction.putNull("sourcePage");
        correction.set("sheet", SupplySheetInputs.json(state.path("supply").path("sheet")));
        return request;
    }

    private void apply(long id, ObjectNode request) throws Exception {
        submit(id, request).andExpect(status().isOk());
    }

    /** 미리보기로 확인 토큰을 받아 보정을 적용한다. */
    private ResultActions submit(long id, ObjectNode request) throws Exception {
        String token = json.readTree(mvc.perform(post("/api/admin/announcements/" + id + "/json-corrections/preview")
                        .with(user("admin").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(request.toString())).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString()).path("data").path("confirmationToken").asText();
        var body = json.createObjectNode();
        body.set("request", request);
        body.put("confirmationToken", token);
        return mvc.perform(post("/api/admin/announcements/" + id + "/json-corrections")
                .with(user("admin").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(body.toString()));
    }

    private JsonNode data(String path) throws Exception {
        return json.readTree(mvc.perform(get(path).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("data");
    }
}
