package com.toadzip.backend.announcement.controller;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.attachment.domain.AnnouncementAttachment;
import com.toadzip.backend.announcement.attachment.domain.AttachmentType;
import com.toadzip.backend.announcement.attachment.repository.AnnouncementAttachmentRepository;
import com.toadzip.backend.announcement.complex.domain.AgencyComplex;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.announcement.fixture.SupplySheetInputs;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.global.config.AutomationEnabledIntegrationTest;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.interest.domain.BookmarkType;
import com.toadzip.backend.interest.repository.BookmarkRepository;
import com.toadzip.backend.notification.NotificationFixtures;
import com.toadzip.backend.notification.delivery.repository.NotificationAudienceRepository;
import com.toadzip.backend.notification.delivery.repository.NotificationOutboxRepository;
import com.toadzip.backend.writeownership.service.WriteOwnershipService;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@AutomationEnabledIntegrationTest
@Transactional
@Sql("/db/migration/V20261016_01__quality_comparison_workflow.sql")
class UnconfirmedAnnouncementIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private AnnouncementRepository announcements;
    @Autowired private BookmarkRepository bookmarks;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager entityManager;
    @Autowired private AnnouncementAttachmentRepository attachments;
    @Autowired private NotificationAudienceRepository audiences;
    @Autowired private NotificationOutboxRepository outbox;
    @Autowired private WriteOwnershipService ownership;

    @BeforeEach
    void isolateOwnershipFromTestTransaction() {
        doAnswer(invocation -> mock(WriteOwnershipService.Execution.class)).when(ownership).acquire();
    }

    @Test
    void 값을_모두_가진_공고도_미확정이면_공개_상세와_북마크에서_숨긴다() throws Exception {
        LocalDate date = LocalDate.of(2026, 11, 2);
        Announcement announcement = announcements.saveAndFlush(AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier("SH:900002")
                .name("SH 값이 있는 미확정 공고")
                .supplyType(RentalType.HAPPY_HOUSING)
                .provider(AgencyCode.SH)
                .postedDate(date)
                .applicationPeriod(date, date.plusDays(4))
                .winnerAnnouncementDate(date.plusDays(30))
                .originalUrl("https://example.com/sh/900002")
                .build());
        jdbc.update("UPDATE announcements SET lifecycle_state = 'UNCONFIRMED' WHERE id = ?", announcement.getId());
        entityManager.clear();

        mvc.perform(get("/api/v1/announcements/" + announcement.getId())).andExpect(status().isNotFound());
        assertThat(bookmarks.save(member(), BookmarkType.ANNOUNCEMENT, announcement.getId())).isFalse();
    }

    @Test
    void 미확정_공고는_관리자가_필수값을_채워_수정해도_공개하지_않고_관리자_PDF_추출은_공개_전에도_첨부를_읽는다() throws Exception {
        Announcement unconfirmed = announcements.saveAndFlush(AnnouncementFixture.unconfirmed("SH:900001",
                "SH 미확정 공고", AgencyCode.SH, LocalDate.of(2026, 11, 2), "https://example.com/sh/900001"));
        String publicPath = "/api/v1/announcements/" + unconfirmed.getId();
        String adminPath = "/api/admin/announcements/" + unconfirmed.getId();

        AnnouncementAttachment attachment = attachments.saveAndFlush(AnnouncementAttachment.createFromSource(
                unconfirmed, "1", "공고문.pdf", AttachmentType.ANNOUNCEMENT, "https://www.i-sh.co.kr/file.pdf", 1));
        mvc.perform(get(publicPath)).andExpect(status().isNotFound());
        assertThat(attachments.findPublicSource(unconfirmed.getId(), attachment.getId())).isEmpty();
        assertThat(attachments.findAdminSource(unconfirmed.getId(), attachment.getId())).isPresent();
        assertThat(audiences.visibleTitle(unconfirmed.getId())).isEmpty();
        assertThat(outbox.appendNewAnnouncement(unconfirmed)).isFalse();
        assertThat(bookmarks.save(member(), BookmarkType.ANNOUNCEMENT, unconfirmed.getId())).isFalse();
        var detail = json.readTree(mvc.perform(get(adminPath).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.announcement.releaseStatus").value("UNCONFIRMED"))
                .andExpect(jsonPath("$.data.summary.rental").isEmpty())
                .andReturn().getResponse().getContentAsString()).get("data");

        var values = (ObjectNode) detail.get("data");
        values.put("rentalType", "HAPPY_HOUSING").put("recruitmentType", "NEW")
                .put("applicationStartDate", "2026-11-10").put("applicationEndDate", "2026-11-14")
                .put("winnerAnnouncementDate", "2026-12-01");
        mvc.perform(put(adminPath).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(values.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.announcement.releaseStatus").value("UNCONFIRMED"));

        mvc.perform(get(publicPath)).andExpect(status().isNotFound());
        assertThat(outboxCount("SH:900001")).isZero();
    }

    @Test
    void 이을_단지가_아직_없는_공고도_준비_단지_주소의_지역을_보이고_그_지역으로_거르면_나온다() throws Exception {
        LocalDate date = LocalDate.now().plusDays(10);
        Announcement announcement = announcements.saveAndFlush(AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier("LH:900012")
                .name("과천 신축 공고")
                .supplyType(RentalType.HAPPY_HOUSING)
                .postedDate(LocalDate.now())
                .applicationPeriod(date, date.plusDays(4))
                .winnerAnnouncementDate(date.plusDays(30))
                .originalUrl("https://example.com/lh/900012")
                .build());
        entityManager.persist(AgencyComplex.observe(announcement, "과천주암 C2", "경기도 과천시 주암동", 344));
        entityManager.flush();
        entityManager.clear();

        String listed = "$.data.items[?(@.announcementId == " + announcement.getId() + ")]";
        for (String regionCode : List.of("41", "41290", "4129010600")) {
            mvc.perform(get("/api/v1/announcements").param("regionCode", regionCode))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath(listed + ".regionNames[0]").value("경기도 과천시"))
                    .andExpect(jsonPath(listed + ".applicationStatus").value("BEFORE_APPLICATION"));
        }
        mvc.perform(get("/api/v1/announcements").param("regionCode", "11140"))
                .andExpect(jsonPath(listed).isEmpty());
        mvc.perform(get("/api/v1/announcements/" + announcement.getId()))
                .andExpect(jsonPath("$.data.regionNames[0]").value("경기도 과천시"))
                .andExpect(jsonPath("$.data.supplyComplexCount").value(0));
        mvc.perform(get("/api/v1/search").param("query", "주암동"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("과천 신축 공고")));

        jdbc.update("UPDATE agency_complexes SET present_in_source = false WHERE announcement_id = ?",
                announcement.getId());
        mvc.perform(get("/api/v1/announcements").param("regionCode", "41290"))
                .andExpect(jsonPath(listed).isEmpty());
    }

    @Test
    void 관리자_공고_목록은_미확정_공고만_골라_볼_수_있다() throws Exception {
        Announcement unconfirmed = announcements.saveAndFlush(AnnouncementFixture.unconfirmed("GH:900010",
                "GH 미확정 공고", AgencyCode.GH, LocalDate.of(2026, 11, 2), "https://example.com/gh/900010"));
        LocalDate date = LocalDate.of(2026, 11, 2);
        Announcement published = announcements.saveAndFlush(AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier("LH:900011")
                .name("LH 공개 공고")
                .supplyType(RentalType.HAPPY_HOUSING)
                .postedDate(date)
                .applicationPeriod(date, date.plusDays(4))
                .winnerAnnouncementDate(date.plusDays(30))
                .originalUrl("https://example.com/lh/900011")
                .build());
        entityManager.clear();

        mvc.perform(get("/api/admin/announcements").param("unconfirmed", "true").param("size", "100")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[?(@.id == " + unconfirmed.getId() + ")]").isNotEmpty())
                .andExpect(jsonPath("$.data.items[?(@.id == " + published.getId() + ")]").isEmpty())
                .andExpect(jsonPath("$.data.items[?(@.announcement.releaseStatus != 'UNCONFIRMED')]").isEmpty());
        mvc.perform(get("/api/admin/announcements").param("size", "100").with(user("admin").roles("ADMIN")))
                .andExpect(jsonPath("$.data.items[?(@.id == " + published.getId() + ")]").isNotEmpty());
    }

    @Test
    void 단지에_연결한_공급행_없이_공개를_요청하면_거절하고_미확정으로_둔다() throws Exception {
        long id = unconfirmedWithValues().getId();

        var request = request(id);
        request.withArray("fields").add("name");
        request.put("publish", true);
        preview(id, request).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("단지에 연결")));

        assertThat(releaseStatus(id)).isEqualTo("UNCONFIRMED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_outbox_events", Long.class)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"excluded", "deletedComplex"})
    void 남는_연결_공급행이_없으면_공개를_요청해도_거절한다(String change) throws Exception {
        var fixtures = new NotificationFixtures(entityManager, jdbc);
        Announcement announcement = unconfirmedWithValues();
        var complex = fixtures.complex("11140", "1114010100");
        fixtures.link(announcement, complex);
        if (change.equals("deletedComplex")) {
            jdbc.update("UPDATE housing_complexes SET admin_deleted = true WHERE id = ?", complex.getId());
        }
        entityManager.clear();
        long id = announcement.getId();

        var request = request(id);
        request.put("publish", true);
        if (change.equals("excluded")) {
            // 공급표에서 주택형을 빼면 그 칸과 수량 묶음·임대조건도 함께 빠진다.
            var sheet = (ObjectNode) request.path("correction").path("sheet");
            for (var name : new String[] {"housingTypes", "cells", "quotas", "leaseTerms"}) { sheet.putArray(name); }
        }
        preview(id, request).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("단지에 연결")));

        assertThat(releaseStatus(id)).isEqualTo("UNCONFIRMED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_outbox_events", Long.class)).isZero();
    }

    @Test
    void 연결_없이_들어온_공급행을_같은_보정에서_단지에_연결하며_공개를_요청하면_공개한다() throws Exception {
        var fixtures = new NotificationFixtures(entityManager, jdbc);
        Announcement announcement = unconfirmedWithValues();
        fixtures.link(announcement, null);
        var complex = fixtures.complex("11140", "1114010100");
        entityManager.clear();
        long id = announcement.getId();

        var rename = request(id);
        rename.withArray("fields").add("name");
        preview(id, rename).andExpect(status().isOk()).andExpect(jsonPath("$.data.publishes").value(false));

        var request = request(id);
        firstType(request).put("housingComplexId", complex.getId());
        request.put("publish", true);
        preview(id, request).andExpect(status().isOk()).andExpect(jsonPath("$.data.publishes").value(true));
        apply(id, request).andExpect(status().isOk());

        assertThat(releaseStatus(id)).isEqualTo("PUBLISHED");
        assertThat(outboxCount(announcement.getSourceAnnouncementIdentifier())).isOne();
        assertThat(jdbc.queryForObject("""
                SELECT ac.housing_complex_id FROM supply_rows r
                JOIN announcement_complexes ac ON ac.id = r.announcement_complex_id WHERE r.announcement_id = ?
                """, Long.class, id)).isEqualTo(complex.getId());
    }

    @Test
    void 일정과_유형이_빈_미확정_공고는_필수값을_고르고_단지를_연결해_공개를_요청해야_공개한다() throws Exception {
        var fixtures = new NotificationFixtures(entityManager, jdbc);
        Announcement announcement = announcements.saveAndFlush(AnnouncementFixture.unconfirmed("SH:900003",
                "SH 일정 없는 미확정 공고", AgencyCode.SH, LocalDate.of(2026, 11, 2), "https://example.com/sh/900003"));
        fixtures.link(announcement, null);
        var complex = fixtures.complex("11140", "1114010100");
        entityManager.clear();
        long id = announcement.getId();

        var withoutValues = request(id);
        firstType(withoutValues).put("housingComplexId", complex.getId());
        withoutValues.put("publish", true);
        preview(id, withoutValues).andExpect(status().isBadRequest());
        assertThat(releaseStatus(id)).isEqualTo("UNCONFIRMED");

        var request = request(id);
        firstType(request).put("housingComplexId", complex.getId());
        request.withArray("fields").add("rentalType").add("recruitmentType").add("applicationStartDate")
                .add("applicationEndDate").add("winnerAnnouncementDate");
        request.put("publish", true);
        apply(id, request).andExpect(status().isOk());

        assertThat(releaseStatus(id)).isEqualTo("PUBLISHED");
        assertThat(outboxCount("SH:900003")).isOne();
    }

    /** 공고문이 당첨자를 '자격 검증 후 개별 안내'하는 공고는 당첨자 발표일을 비운 채 공개하고 DB에도 비워 둔다. */
    @Test
    void 당첨자_발표일을_비워_둔_보정으로도_미확정_공고를_공개한다() throws Exception {
        var fixtures = new NotificationFixtures(entityManager, jdbc);
        Announcement announcement = announcements.saveAndFlush(AnnouncementFixture.unconfirmed("SH:900004",
                "SH 개별 안내 공고", AgencyCode.SH, LocalDate.of(2026, 11, 2), "https://example.com/sh/900004"));
        fixtures.link(announcement, null);
        var complex = fixtures.complex("11140", "1114010100");
        entityManager.clear();
        long id = announcement.getId();

        var request = request(id);
        // 화면의 '비워 두기'는 당첨자 발표일 항목을 고르지 않고 보낸다.
        ((ObjectNode) request.path("document").path("announcement")).putNull("winnerAnnouncementDate");
        firstType(request).put("housingComplexId", complex.getId());
        request.withArray("fields").add("rentalType").add("recruitmentType").add("applicationStartDate")
                .add("applicationEndDate");
        request.put("publish", true);
        apply(id, request).andExpect(status().isOk());

        assertThat(releaseStatus(id)).isEqualTo("PUBLISHED");
        assertThat(jdbc.queryForObject("SELECT winner_announcement_date FROM announcements WHERE id = ?",
                LocalDate.class, id)).isNull();
    }

    @Test
    void 단지가_미리_연결돼_있어도_관리자가_공개를_요청한_보정에서만_공개하고_새공고_알림은_한_번만_쌓는다()
            throws Exception {
        var fixtures = new NotificationFixtures(entityManager, jdbc);
        Announcement announcement = unconfirmedWithValues();
        fixtures.link(announcement, fixtures.complex("11140", "1114010100"));
        // 공급표(정본)가 있는 공고는 정본을 확정한 공고다. 공개 연결은 확정한 공고의 공급행 있는 공고 단지로 정한다.
        announcements.findById(announcement.getId()).orElseThrow().confirmSupply(FIXED_NOW);
        announcements.flush();
        entityManager.clear();
        long id = announcement.getId();
        String identifier = announcement.getSourceAnnouncementIdentifier();

        var rename = request(id);
        rename.withArray("fields").add("name");
        apply(id, rename).andExpect(status().isOk());
        assertThat(releaseStatus(id)).isEqualTo("UNCONFIRMED");
        assertThat(outboxCount(identifier)).isZero();

        var publishOnly = request(id);
        publishOnly.put("publish", true);
        apply(id, publishOnly).andExpect(status().isOk());
        assertThat(releaseStatus(id)).isEqualTo("PUBLISHED");
        assertThat(outboxCount(identifier)).isOne();
        mvc.perform(get("/api/v1/announcements/" + id)).andExpect(status().isOk());
        assertThat(audiences.visibleTitle(id)).isPresent();

        var supplyOnly = request(id);
        ((ObjectNode) supplyOnly.path("correction").path("sheet").path("quotas").get(0)).put("count", 3);
        supplyOnly.put("publish", true);
        apply(id, supplyOnly).andExpect(status().isOk());
        assertThat(outboxCount(identifier)).isOne();
    }

    private Announcement unconfirmedWithValues() {
        Announcement announcement = new NotificationFixtures(entityManager, jdbc).announcement();
        jdbc.update("UPDATE announcements SET lifecycle_state = 'UNCONFIRMED' WHERE id = ?", announcement.getId());
        entityManager.clear();
        return announcement;
    }

    private ObjectNode request(long id) throws Exception {
        var state = data("/api/admin/announcements/" + id + "/json-corrections");
        var document = (ObjectNode) json.readTree(new ClassPathResource("announcement/import-v1-valid.json")
                .getInputStream());
        ((ObjectNode) document.get("announcement")).put("name", "PDF로 확인한 공고 " + UUID.randomUUID());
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

    private static ObjectNode firstType(ObjectNode request) {
        return (ObjectNode) request.path("correction").path("sheet").path("housingTypes").get(0);
    }

    private ResultActions preview(long id, ObjectNode request) throws Exception {
        return mvc.perform(post("/api/admin/announcements/" + id + "/json-corrections/preview")
                .with(user("admin").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(request.toString()));
    }

    private ResultActions apply(long id, ObjectNode request) throws Exception {
        String token = json.readTree(preview(id, request).andExpect(status().isOk()).andReturn().getResponse()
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

    private String releaseStatus(long id) {
        return jdbc.queryForObject("SELECT release_status FROM announcements WHERE id = ?", String.class, id);
    }

    /**
     * 커밋했을 때 쌓여 있을 새 공고 알림 수. 새 공고 알림은 공개한 트랜잭션이 커밋되기 직전에 쌓이는데 테스트 트랜잭션은 롤백되므로, 세기 전에
     * 커밋 직전 단계만 실행한다.
     */
    private long outboxCount(String sourceIdentifier) {
        TransactionSynchronizationUtils.triggerBeforeCommit(false);
        return jdbc.queryForObject("SELECT count(*) FROM notification_outbox_events WHERE source_identifier = ?",
                Long.class, sourceIdentifier);
    }

    private long member() {
        return jdbc.queryForObject("""
                INSERT INTO users (login_identifier, created_at) VALUES ('unconfirmed-member', CURRENT_TIMESTAMP)
                RETURNING id
                """, Long.class);
    }
}
