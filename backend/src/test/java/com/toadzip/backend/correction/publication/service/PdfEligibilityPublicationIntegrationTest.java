package com.toadzip.backend.correction.publication.service;

import static com.toadzip.backend.correction.publication.service.PdfPublicationFixture.file;
import static com.toadzip.backend.correction.publication.service.PdfPublicationFixture.pdf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.attachment.repository.external.AnnouncementAttachmentClient;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRequest;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Applied;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Apply;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Request;
import com.toadzip.backend.correction.apply.service.AnnouncementCorrectionApplyService;
import com.toadzip.backend.correction.apply.service.AnnouncementJsonCorrectionService;
import com.toadzip.backend.correction.publication.repository.PdfPublicationDecisions;
import com.toadzip.backend.correction.publication.service.PdfPublicationFixture.Candidate;
import com.toadzip.backend.global.config.MigratedSchemaIntegrationTest;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * 자동 공개는 공고와 신청자격을 한 트랜잭션에서 함께 공개한다. 신청자격 저장·공개가 JDBC 전용 테이블과 함수를 쓰므로 실제 Flyway 스키마에서 확인한다.
 */
@MigratedSchemaIntegrationTest
// 자동 공개는 기동할 때 공개 방식을 읽는다. 이 값을 켠 채 신청자격 테스트와 컨텍스트를 합치면 신청자격 테스트가 실패해 따로 띄운다.
// 이 클래스만 쓰는 컨텍스트라 끝나면 닫아 컨텍스트 캐시와 DB 연결을 비운다.
@TestPropertySource(properties = {"announcement.auto-run.enabled=true", "announcement.pdf-publication.mode=APPLY"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PdfEligibilityPublicationIntegrationTest {

    @Autowired private PdfPublicationScheduler publication;
    @Autowired private PdfPublicationFixture fixture;
    @Autowired private AnnouncementCorrectionApplyService applies;
    @Autowired private AnnouncementJsonCorrectionService corrections;
    @Autowired private PublicationCorrection proposals;
    @Autowired private AnnouncementRepository announcements;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcClient jdbc;
    @Autowired private MockMvc mvc;
    @Autowired private AnnouncementAttachmentClient client;
    /** 신청자격 공개 중의 실제 DB 호출 지점에서 일시 오류를 일으키는 데 쓴다. */
    @Autowired private PdfPublicationDecisions decisions;

    @BeforeEach
    void setUp() throws IOException {
        jdbc.sql("TRUNCATE ai_jobs, announcements CASCADE").update();
        byte[] pdf = pdf(1);
        doAnswer(invocation -> file(pdf)).when(client).read(anyString());
    }

    @Test
    void 신청자격까지_확인된_공고는_공고와_신청자격을_함께_공개한다() {
        Candidate candidate = fixture.candidate();
        Announcement notice = candidate.notice();
        // 운영의 공고는 정제가 원천 지문을 남긴다. 자동 공개가 그 지문을 확인한 것으로 두며 공고 버전이 한 번 더 올라도
        // 신청자격 공개가 보는 버전과 어긋나지 않아야 한다.
        jdbc.sql("UPDATE announcements SET source_fingerprint = 'collected-source' WHERE id = ?").param(notice.getId())
                .update();
        long job = succeededJob(candidate);

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "PUBLISHED")
                .containsEntry("eligibility_status", "PUBLISHED").containsEntry("reason", "공고와 신청자격 공개 완료");
        assertThat(announcements.findById(notice.getId()).orElseThrow().isPublished()).isTrue();
        assertThat(ruleSets(notice)).singleElement().satisfies(ruleSet -> {
            assertThat(ruleSet.get("status")).isEqualTo("PUBLISHED");
            assertThat(ruleSet.get("version")).isEqualTo(1L);
            assertThat(json.readTree(ruleSet.get("content").toString()).path("paths").get(0).path("label").asString())
                    .isEqualTo("청년");
        });
    }

    @Test
    void 원문으로_뜻을_확인하지_못한_요건이_있어도_신청자격을_공개하고_그_요건은_판정하지_않고_목록으로만_보인다() {
        Candidate candidate = fixture.candidate();
        Announcement notice = candidate.notice();
        ObjectNode tree = verifiedExtraction(candidate);
        tree.withObject("publicationReview").putArray("unconfirmedRequirements").add("eligibility.common.requirements[0]");
        long job = fixture.succeededJob(candidate, tree);

        publication.process();

        assertThat(decisionOf(job)).containsEntry("eligibility_status", "PUBLISHED").containsEntry("reason",
                "공고와 신청자격 공개 완료 · 원문으로 뜻을 확인하지 못한 요건 1개는 판정하지 않고 공고문에서 확인할 자격으로 보임");
        JsonNode content = json.readTree(ruleSets(notice).getFirst().get("content").toString());
        // 무주택 요건은 판정 조건(commonChecks)에 없고 판정을 막지 않는 목록에만 있다.
        assertThat(content.path("commonChecks").isEmpty()).isTrue();
        assertThat(content.path("guidances").valueStream()
                .filter(guidance -> guidance.path("id").asString().equals("list-common"))
                .flatMap(guidance -> guidance.path("items").valueStream()).map(JsonNode::asString).toList())
                .containsExactly("세대원 모두 무주택");
    }

    @Test
    void 운영자가_먼저_만든_신청자격이_있으면_공고도_공개하지_않고_검수로_남긴다() {
        Candidate candidate = fixture.candidate();
        Announcement notice = candidate.notice();
        long job = succeededJob(candidate);
        jdbc.sql("INSERT INTO basic_comparison_rule_sets(announcement_id, content) VALUES (?, '{}')")
                .param(notice.getId()).update();
        List<Map<String, Object>> before = ruleSets(notice);

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "REVIEW").containsEntry("eligibility_status", null)
                .containsEntry("reason", "기존 신청자격 검토본이 있습니다.");
        assertThat(announcements.findById(notice.getId()).orElseThrow().isPublished()).isFalse();
        assertThat(before).singleElement()
                .satisfies(ruleSet -> assertThat(ruleSet.get("status")).isEqualTo("DRAFT"));
        assertThat(ruleSets(notice)).isEqualTo(before);
    }

    @Test
    void 이미_공개된_공고에_운영자가_공개한_신청자격이_있으면_공급표는_확정하고_신청자격은_바꾸지_않는다() {
        Candidate candidate = fixture.publishedCandidate();
        Announcement notice = candidate.notice();
        jdbc.sql("""
                INSERT INTO basic_comparison_rule_sets(announcement_id, status, version, content, published_at)
                VALUES (?, 'PUBLISHED', 1, '{}', now())
                """).param(notice.getId()).update();
        long job = succeededJob(candidate);
        List<Map<String, Object>> before = ruleSets(notice);

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "CONFIRMED").containsEntry("eligibility_status", "REVIEW")
                .containsEntry("reason", "공고 보정 완료 · 기존 신청자격 검토본이 있습니다.");
        assertThat(announcements.findById(notice.getId()).orElseThrow().isSupplyConfirmed()).isTrue();
        assertThat(ruleSets(notice)).isEqualTo(before);
    }

    @Test
    void 신청자격_경로가_없는_공급대상이_있어도_공통_요건_경로로_공개하고_안내는_판정_기록에_남긴다() {
        Candidate candidate = fixture.candidate();
        Announcement notice = candidate.notice();
        ObjectNode tree = verifiedExtraction(candidate);
        ObjectNode sheet = tree.withObject("data").withObject("supplySheet");
        sheet.withArray("targets").addObject().put("key", "t1").put("label", "신혼부부").putArray("groups")
                .add("NEWLYWED");
        Map<String, String> cell = Map.of("housingType", "h0", "target", "t1");
        sheet.withArray("cells").add(json.valueToTree(cell));
        ((ObjectNode) sheet.withArray("quotas").get(0)).withArray("members").add(json.valueToTree(cell));
        long job = fixture.succeededJob(candidate, tree);

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "PUBLISHED")
                .containsEntry("eligibility_status", "PUBLISHED")
                .containsEntry("reason", "공고와 신청자격 공개 완료 · 신청자격 경로가 없는 공급대상(신혼부부)에는"
                        + " 공통 요건만 담은 경로를 두었습니다. 공고문을 확인해 주세요.");
        JsonNode content = json.readTree(ruleSets(notice).getFirst().get("content").toString());
        assertThat(content.path("paths").valueStream().map(path -> path.path("label").asString()).toList())
                .containsExactly("청년", "신혼부부");
    }

    @Test
    void 어느_경로도_공급대상과_잇지_못해도_대상마다_공통_요건으로_판정하고_대상_해당은_직접_확인으로_공개한다() {
        Candidate candidate = fixture.candidate();
        Announcement notice = candidate.notice();
        ObjectNode tree = verifiedExtraction(candidate);
        ObjectNode target = (ObjectNode) tree.withObject("data").withObject("eligibility").withArray("targets").get(0);
        target.put("target", "고령자").put("supplyTarget", "고령자").put("summary", "고령자");
        target.putArray("supplyTargets").add("고령자");
        target.putArray("supplyTargetKeys").add("t9");
        target.putArray("groups").add("ELDERLY");
        long job = fixture.succeededJob(candidate, tree);

        publication.process();

        assertThat(decisionOf(job)).containsEntry("eligibility_status", "PUBLISHED")
                .containsEntry("reason", "공고와 신청자격 공개 완료 · 공급대상과 잇지 못한 신청자격 경로: 고령자"
                        + " · 신청자격 경로가 없는 공급대상(청년)에는 공통 요건만 담은 경로를 두었습니다. 공고문을 확인해 주세요.");
        JsonNode content = json.readTree(ruleSets(notice).getFirst().get("content").toString());
        assertThat(content.path("paths").valueStream().map(path -> path.path("label").asString()).toList())
                .containsExactly("청년");
        assertThat(content.path("commonChecks").size()).isEqualTo(1);
        assertThat(content.path("guidances").valueStream()
                .filter(guidance -> guidance.path("id").asString().equals("direct-path-1"))
                .flatMap(guidance -> guidance.path("items").valueStream()).map(JsonNode::asString).toList())
                .containsExactly("신청 대상 '청년'에 해당하는지");
        // 잇지 못한 경로의 요건은 판정하지 않지만 화면에서 사라지지 않게 공고 전체 목록으로 보인다.
        assertThat(content.path("guidances").valueStream()
                .filter(guidance -> guidance.path("id").asString().equals("list-common"))
                .flatMap(guidance -> guidance.path("items").valueStream()).map(JsonNode::asString).toList())
                .containsExactly("'고령자' 대상 · 입주 전까지 청약통장 가입");
    }

    @Test
    void 신청자격을_만들지_못하면_공고_적용까지_되돌려_공고도_공개하지_않고_내부_사유는_검수함에_보이지_않는다() {
        Candidate candidate = fixture.candidate();
        Announcement notice = candidate.notice();
        ObjectNode tree = verifiedExtraction(candidate);
        // 공개해도 된다는 판정과 달리 신청자격이 없는 결과다. 초안 서비스가 관리자 화면용 예외로 거절한다.
        tree.withObject("data").remove("eligibility");
        long job = fixture.succeededJob(candidate, tree);

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "REVIEW").containsEntry("eligibility_status", null)
                .containsEntry("reason", "신청자격을 함께 공개하지 못했습니다. 신청자격 조건과 대상 연결을 확인하세요.");
        Announcement stored = announcements.findById(notice.getId()).orElseThrow();
        assertThat(stored.isPublished()).isFalse();
        assertThat(stored.isSupplyConfirmed()).isFalse();
        assertThat(count("announcement_supply_targets", notice)).isZero();
        assertThat(count("notification_outbox_events", notice)).isZero();
        assertThat(ruleSets(notice)).isEmpty();
    }

    @Test
    void 공개_기록_중_일시_오류면_공고와_신청자격을_함께_되돌리고_다음_실행에서_함께_공개한다() {
        Candidate candidate = fixture.candidate();
        Announcement notice = candidate.notice();
        long job = succeededJob(candidate);
        // 공고를 적용하고 신청자격을 저장·공개한 뒤 같은 트랜잭션에서 결과를 기록하는 첫 호출이 잠금 대기 초과로 실패한다.
        doThrow(new CannotAcquireLockException("lock timeout")).doCallRealMethod()
                .when(decisions).record(eq(job), eq("PUBLISHED"), anyString(), anyLong(), eq("PUBLISHED"));

        publication.process();

        assertThat(decisions(job)).isEmpty();
        assertThat(announcements.findById(notice.getId()).orElseThrow().isPublished()).isFalse();
        assertThat(ruleSets(notice)).isEmpty();

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "PUBLISHED")
                .containsEntry("eligibility_status", "PUBLISHED").containsEntry("reason", "공고와 신청자격 공개 완료");
        assertThat(announcements.findById(notice.getId()).orElseThrow().isPublished()).isTrue();
        assertThat(ruleSets(notice)).singleElement()
                .satisfies(ruleSet -> assertThat(ruleSet.get("status")).isEqualTo("PUBLISHED"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void 관리자_PDF_보정으로_공개하면_신청자격도_같은_요청에서_함께_공개한다() {
        Candidate candidate = fixture.candidate();
        Announcement notice = candidate.notice();
        long job = succeededJob(candidate);

        Applied applied = applies.apply(notice.getId(), manualApply(job, verifiedExtraction(candidate), false), "admin");

        assertThat(applied.eligibility()).isNotNull()
                .satisfies(result -> assertThat(result.published()).isTrue());
        assertThat(announcements.findById(notice.getId()).orElseThrow().isPublished()).isTrue();
        assertThat(ruleSets(notice)).singleElement()
                .satisfies(ruleSet -> assertThat(ruleSet.get("status")).isEqualTo("PUBLISHED"));
    }

    /**
     * 공고문이 당첨자를 '자격 검증 후 개별 안내'하는 공고는 관리자가 당첨자 발표일을 비워 둔 채(화면의 '비워 두기'는 그 항목을 고르지
     * 않는다) 공개한다. 운영 Flyway 스키마의 공개 공고 필수값 제약이 발표일을 요구하지 않아야 저장된다.
     */
    @Test
    @WithMockUser(roles = "ADMIN")
    void 관리자_PDF_보정은_당첨자_발표일을_비워_둔_채로_공개한다() {
        Candidate candidate = fixture.candidate();
        Announcement notice = candidate.notice();
        long job = succeededJob(candidate);
        ObjectNode tree = verifiedExtraction(candidate);
        Request prepared = proposals.prepare(corrections.workspace(notice.getId()), tree, OffsetDateTime.now(), job,
                proposals.lookUpParcels(notice.getId(), tree));
        var document = prepared.document();
        var basics = document.announcement();
        var withoutWinner = new AdminAnnouncementImportRequest(document.schemaVersion(), document.source(),
                new AdminAnnouncementImportRequest.AnnouncementRequest(basics.name(), basics.rentalType(),
                        basics.recruitmentType(), basics.agencyCode(), basics.postedDate(),
                        basics.applicationStartDate(), basics.applicationEndDate(), null),
                document.receptionPlaces(), null, document.supplyRows(), document.schedules(), document.attachments(),
                document.unresolvedFields());
        Request request = new Request(prepared.snapshotToken(), withoutWinner, prepared.fields().stream()
                .filter(field -> !field.equals("winnerAnnouncementDate")).toList(), prepared.schedules(),
                prepared.attachments(), prepared.correction(), prepared.housingTypeValues(), true);
        String pdfSha256 = jdbc.sql("SELECT pdf_sha256 FROM ai_jobs WHERE id = ?").param(job).query(String.class).single();

        applies.apply(notice.getId(), new Apply(request, corrections.preview(notice.getId(), request).confirmationToken(),
                pdfSha256, false), "admin");

        assertThat(announcements.findById(notice.getId()).orElseThrow().isPublished()).isTrue();
        assertThat(jdbc.sql("SELECT winner_announcement_date FROM announcements WHERE id = ?").param(notice.getId())
                .query().singleRow().get("winner_announcement_date")).isNull();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void 관리자_PDF_보정으로_공개할_때_공개_전에_저장해_둔_신청자격_초안이_있으면_그_초안을_다시_만들어_함께_공개한다() {
        Candidate candidate = fixture.candidate();
        Announcement notice = candidate.notice();
        long job = succeededJob(candidate);
        // 공개 전 보정 적용은 신청자격을 저장만 한다. 그 뒤 공개하는 보정이 이 초안의 버전으로 덮어써야 충돌하지 않는다.
        long draftId = jdbc.sql("""
                INSERT INTO basic_comparison_rule_sets(announcement_id, revision, content) VALUES (?, 3, '{}') RETURNING id
                """).param(notice.getId()).query(Long.class).single();

        Applied applied = applies.apply(notice.getId(), manualApply(job, verifiedExtraction(candidate), false), "admin");

        assertThat(applied.eligibility()).isNotNull()
                .satisfies(result -> assertThat(result.published()).isTrue());
        assertThat(announcements.findById(notice.getId()).orElseThrow().isPublished()).isTrue();
        assertThat(ruleSets(notice)).singleElement().satisfies(ruleSet -> {
            assertThat(ruleSet.get("id")).isEqualTo(draftId);
            assertThat(ruleSet.get("status")).isEqualTo("PUBLISHED");
            assertThat(ruleSet.get("content")).isNotEqualTo("{}");
        });
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void 관리자_PDF_보정에서_신청자격을_만들지_못하면_공개하지_않고_관리자가_고르면_신청자격_없이_공개한다() throws Exception {
        Candidate candidate = fixture.candidate();
        Announcement notice = candidate.notice();
        ObjectNode tree = verifiedExtraction(candidate);
        tree.withObject("data").remove("eligibility");
        long job = fixture.succeededJob(candidate, tree);
        Apply together = manualApply(job, tree, false);

        // 관리자 화면이 받는 HTTP 계약: 409와 오류 코드로 '신청자격 없이 공개'를 고르게 한다.
        send(notice, together).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_ELIGIBILITY_UNAVAILABLE"));

        Announcement held = announcements.findById(notice.getId()).orElseThrow();
        assertThat(held.isPublished()).isFalse();
        assertThat(held.isSupplyConfirmed()).isFalse();
        assertThat(count("announcement_supply_targets", notice)).isZero();
        assertThat(count("notification_outbox_events", notice)).isZero();
        assertThat(ruleSets(notice)).isEmpty();

        // 같은 미리보기 확인 토큰으로 신청자격 없이 공개를 골라 다시 적용한다.
        send(notice, new Apply(together.request(), together.confirmationToken(), together.eligibilityPdfSha256(), true))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.eligibility").isEmpty());

        assertThat(announcements.findById(notice.getId()).orElseThrow().isPublished()).isTrue();
        assertThat(ruleSets(notice)).isEmpty();
    }

    /**
     * 이미 공개된 공고의 보정은 공급표를 남기고 신청자격 실패만 알린다(사용자 결정: 확인 후 신청자격 없이 공개). 화면을 연 사이 자동 공개가
     * 공고를 공개해 미확정일 때처럼 공개 요청(publish)이 오더라도 같다.
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @WithMockUser(roles = "ADMIN")
    void 이미_공개된_공고의_관리자_PDF_보정은_신청자격을_만들지_못해도_공급표를_적용하고_이유만_알린다(boolean publishRequested) {
        Candidate candidate = fixture.publishedCandidate();
        Announcement notice = candidate.notice();
        ObjectNode tree = verifiedExtraction(candidate);
        tree.withObject("data").remove("eligibility");
        long job = fixture.succeededJob(candidate, tree);

        Applied applied = applies.apply(notice.getId(), manualApply(job, tree, false, publishRequested), "admin");

        assertThat(applied.eligibility()).isNotNull().satisfies(result -> {
            assertThat(result.published()).isFalse();
            assertThat(result.error()).isNotBlank();
        });
        assertThat(announcements.findById(notice.getId()).orElseThrow().isSupplyConfirmed()).isTrue();
        assertThat(count("announcement_supply_targets", notice)).isPositive();
        assertThat(ruleSets(notice)).isEmpty();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void 이미_공개된_공고의_관리자_PDF_보정은_공개된_신청자격을_적용한_공급정보로_다시_만들어_공개한다() {
        Candidate candidate = fixture.publishedCandidate();
        Announcement notice = candidate.notice();
        jdbc.sql("""
                INSERT INTO basic_comparison_rule_sets(announcement_id, status, version, content, published_at)
                VALUES (?, 'PUBLISHED', 1, '{}', now())
                """).param(notice.getId()).update();
        long job = succeededJob(candidate);

        Applied applied = applies.apply(notice.getId(), manualApply(job, verifiedExtraction(candidate), false, false), "admin");

        assertThat(applied.eligibility()).isNotNull().satisfies(result -> assertThat(result.published()).isTrue());
        assertThat(ruleSets(notice)).filteredOn(ruleSet -> "PUBLISHED".equals(ruleSet.get("status"))).singleElement()
                .satisfies(ruleSet -> assertThat(ruleSet.get("content")).isNotEqualTo("{}"));
    }

    /** 화면처럼 HTTP로 미리보기해 받은 확인 토큰으로 같은 요청 JSON을 적용한다. */
    private ResultActions send(Announcement notice, Apply apply) throws Exception {
        String path = "/api/admin/announcements/" + notice.getId() + "/json-corrections";
        String request = json.writeValueAsString(apply.request());
        String token = json.readTree(mvc.perform(post(path + "/preview").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType("application/json").content(request))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .path("data").path("confirmationToken").asString();
        ObjectNode body = json.createObjectNode().put("confirmationToken", token)
                .put("eligibilityPdfSha256", apply.eligibilityPdfSha256());
        body.set("request", json.readTree(request));
        if (apply.publishWithoutEligibility()) { body.put("publishWithoutEligibility", true); }
        return mvc.perform(post(path).with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(body)));
    }

    /** 관리자 화면이 보내는 것처럼 추출 결과로 만든 보정 요청과 미리보기 확인 토큰, 연 공고문의 PDF 해시. */
    private Apply manualApply(long job, ObjectNode tree, boolean withoutEligibility) {
        return manualApply(job, tree, withoutEligibility, true);
    }

    /** publish는 화면이 미확정 공고에만 보내는 공개 요청이다. */
    private Apply manualApply(long job, ObjectNode tree, boolean withoutEligibility, boolean publish) {
        Map<String, Object> row = jdbc.sql("SELECT announcement_id, pdf_sha256 FROM ai_jobs WHERE id = ?").param(job)
                .query().singleRow();
        long id = ((Number) row.get("announcement_id")).longValue();
        Request prepared = proposals.prepare(corrections.workspace(id), tree, OffsetDateTime.now(), job,
                proposals.lookUpParcels(id, tree));
        Request request = new Request(prepared.snapshotToken(), prepared.document(), prepared.fields(), prepared.schedules(),
                prepared.attachments(), prepared.correction(), prepared.housingTypeValues(), publish);
        return new Apply(request, corrections.preview(id, request).confirmationToken(), (String) row.get("pdf_sha256"),
                withoutEligibility);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            housingTypes | 공급표에 주택형이 없습니다.
            cells        | 공급대상·모집 수량이 없습니다.
            quotas       | 공급대상·모집 수량이 없습니다.
            """)
    void 공고문_공급표_목록이_비면_공개하지_않고_사유를_남겨_검수로_넘긴다(String emptied, String reason) {
        Candidate candidate = fixture.candidate();
        ObjectNode tree = fixture.passedExtraction(candidate);
        tree.withObject("data").withObject("supplySheet").putArray(emptied);
        long job = fixture.succeededJob(candidate, tree);

        publication.process();

        assertThat(decisionOf(job)).containsEntry("outcome", "REVIEW").containsEntry("reason", reason);
        assertThat(announcements.findById(candidate.notice().getId()).orElseThrow().isPublished()).isFalse();
    }

    /** 방금 끝난 서버 추출 작업. 워커가 원문 대조를 모두 통과시켰고 신청자격도 확인했다. */
    private long succeededJob(Candidate candidate) {
        return fixture.succeededJob(candidate, verifiedExtraction(candidate));
    }

    /** 통과한 추출 결과의 공급대상을 '청년'으로 바꾸고 워커가 확인한 신청자격(공통 무주택, 청년 경로)을 더한다. */
    private ObjectNode verifiedExtraction(Candidate candidate) {
        ObjectNode tree = fixture.passedExtraction(candidate);
        ObjectNode data = tree.withObject("data");
        data.withObject("announcement").put("name", "자동 공개 공고");
        ObjectNode target = (ObjectNode) data.withObject("supplySheet").withArray("targets").get(0);
        target.put("label", "청년").putArray("groups").add("YOUTH");
        data.set("eligibility", json.valueToTree(Map.of(
                "common", Map.of("requirements", List.of(Map.of("kind", "NO_HOUSE", "scope", "HOUSEHOLD",
                        "asWritten", "무주택세대구성원")), "qualifications", List.of(), "summary", "무주택세대구성원"),
                "targets", List.of(Map.of("target", "청년", "supplyTarget", "청년", "supplyTargets", List.of("청년"),
                        "supplyTargetKeys", List.of("t0"), "groups", List.of("YOUTH"),
                        "requirements", List.of(Map.of("kind", "OTHER", "asWritten", "입주 전까지 청약통장 가입")),
                        "qualifications", List.of(), "summary", "청년")),
                "exclusions", List.of())));
        tree.putArray("evidence").addObject().put("path", "eligibility.common.requirements[0]").put("page", 1)
                .put("quote", "무주택세대구성원");
        tree.withObject("publicationReview").put("eligibilityPublishable", true).putArray("unconfirmedRequirements");
        return tree;
    }

    private List<Map<String, Object>> decisions(long job) {
        return jdbc.sql("SELECT outcome FROM pdf_publication_decisions WHERE job_id=?").param(job).query().listOfRows();
    }

    private long count(String table, Announcement notice) {
        return jdbc.sql("SELECT count(*) FROM " + table + " WHERE announcement_id = ?").param(notice.getId())
                .query(Long.class).single();
    }

    private Map<String, Object> decisionOf(long job) {
        return jdbc.sql("SELECT outcome, reason, eligibility_status FROM pdf_publication_decisions WHERE job_id=?")
                .param(job).query().singleRow();
    }

    private List<Map<String, Object>> ruleSets(Announcement notice) {
        return jdbc.sql("""
                SELECT id, status, revision, version, content::text AS content, updated_at, published_at
                FROM basic_comparison_rule_sets WHERE announcement_id = ? ORDER BY id
                """).param(notice.getId()).query().listOfRows();
    }
}
