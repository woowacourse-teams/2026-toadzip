package com.toadzip.backend.correction.apply.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.fixture.SupplySheetInputs;
import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.notification.NotificationFixtures;
import com.toadzip.backend.writeownership.repository.WriteOwnershipLock;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * 공고 보정은 수집·정제의 쓰기 잠금 없이 저장한다. 같은 공고를 고치는 다른 쓰기와는 공고 행 잠금과 토큰으로 겹치지 않는지 실제
 * 잠금과 커밋으로 확인한다.
 */
@IntegrationTest
@Sql("/db/migration/V20261016_01__quality_comparison_workflow.sql")
@Sql(statements = {"DROP TABLE admin_comparison_checks", "DROP TABLE admin_comparison_sources"},
        executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class AnnouncementCorrectionConcurrencyIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private EntityManager entities;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TransactionTemplate transactions;
    @Autowired private WriteOwnershipLock lock;

    private long id;
    private long complexId;

    @BeforeEach
    void setUp() {
        clear();
        transactions.executeWithoutResult(status -> {
            var fixtures = new NotificationFixtures(entities, jdbc);
            var announcement = fixtures.announcement();
            fixtures.link(announcement, null);
            id = announcement.getId();
            complexId = fixtures.complex("11140", "1114010100").getId();
        });
    }

    @AfterEach
    void clear() {
        jdbc.update("TRUNCATE housing_complexes, announcements, admin_data_changes, notification_outbox_events CASCADE");
    }

    @Test
    void 수집_정제가_쓰기_잠금을_쥐고_있어도_PDF_보정을_저장한다() throws Exception {
        var request = pdfCorrection();
        String token = preview(pdfPath(), request);

        try (var held = lock.tryAcquire().orElseThrow()) {
            apply(pdfPath(), "request", request, token).andExpect(status().isOk());
        }

        assertThat(name()).isEqualTo("관리자가 고친 이름");
        assertThat(winnerCount()).isEqualTo(3);
    }

    @Test
    void 수집_정제가_쓰기_잠금을_쥐고_있어도_공급정보_보정을_저장한다() throws Exception {
        var request = supplyCorrection(data(supplyPath()));
        String token = preview(supplyPath(), request);

        try (var held = lock.tryAcquire().orElseThrow()) {
            apply(supplyPath(), "correction", request, token).andExpect(status().isOk());
        }

        assertThat(winnerCount()).isEqualTo(3);
    }

    @Test
    void 정제가_같은_공고를_고치는_중이면_PDF_보정은_기다렸다가_거절하고_정제한_값을_덮지_않는다() throws Exception {
        var request = pdfCorrection();
        String token = preview(pdfPath(), request);

        var response = whileUncommitted("UPDATE announcements SET name = '정제가 바꾼 이름', version = version + 1 WHERE id = " + id,
                () -> apply(pdfPath(), "request", request, token));

        response.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ADMIN_DATA_CONFLICT"));
        assertThat(name()).isEqualTo("정제가 바꾼 이름");
        assertThat(winnerCount()).isEqualTo(10);
    }

    @Test
    void 정제가_같은_공고를_잠갔어도_값을_바꾸지_않았으면_PDF_보정은_기다린_뒤_저장한다() throws Exception {
        var request = pdfCorrection();
        String token = preview(pdfPath(), request);

        var response = whileUncommitted("SELECT id FROM announcements WHERE id = " + id + " FOR NO KEY UPDATE",
                () -> apply(pdfPath(), "request", request, token));

        response.andExpect(status().isOk());
        assertThat(name()).isEqualTo("관리자가 고친 이름");
    }

    @Test
    void 다른_저장이_같은_단지에_같은_이름_주택형을_만드는_중이면_기다렸다가_거절해_하나만_남긴다() throws Exception {
        var request = supplyCorrection(data(supplyPath()));
        var type = (ObjectNode) request.path("sheet").path("housingTypes").get(0);
        type.put("housingComplexId", complexId).putNull("housingTypeId").putObject("newHousingType").put("name", "36A")
                .put("exclusiveArea", 36.5).put("supplyArea", 49.8);
        type.put("exclusiveArea", 36.5);
        String token = preview(supplyPath(), request);

        var response = whileUncommitted("""
                WITH locked AS (SELECT id FROM housing_complexes WHERE id = %d FOR NO KEY UPDATE)
                INSERT INTO housing_types (housing_complex_id, name, exclusive_area, admin_deleted)
                SELECT id, '36A', 36.5, FALSE FROM locked
                """.formatted(complexId), () -> apply(supplyPath(), "correction", request, token));

        response.andExpect(status().is4xxClientError());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM housing_types WHERE housing_complex_id = ? AND name = '36A'",
                Long.class, complexId)).isOne();
    }

    @Test
    void 공고_단지_연결은_같은_공고의_보정이_끝나기를_기다렸다가_바뀐_공급정보면_거절한다() throws Exception {
        long target = jdbc.queryForObject("SELECT id FROM announcement_complexes WHERE announcement_id = ?", Long.class, id);
        var link = json.createObjectNode().put("snapshotToken", data(supplyPath()).path("snapshotToken").asText())
                .put("housingComplexId", complexId);

        // 보정은 공고 행을 잠근 채 공급 수량을 바꾼다. 연결이 공고 행을 잠그지 않으면 이전 공급정보와 비교해 통과한다.
        var response = whileUncommitted("""
                WITH locked AS (SELECT id FROM announcements WHERE id = %1$d FOR NO KEY UPDATE)
                UPDATE supply_quotas SET household_count = 3 WHERE announcement_id = (SELECT id FROM locked)
                """.formatted(id), () -> send(supplyPath() + "/announcement-complexes/" + target + "/link", link));

        response.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ADMIN_DATA_STALE"));
        assertThat(jdbc.queryForObject("SELECT housing_complex_id FROM announcement_complexes WHERE id = ?", Long.class,
                target)).isNull();
    }

    @Test
    void 공고_단지_연결은_다른_저장이_새_단지의_주택형을_휴지통으로_옮기는_중이면_그_주택형을_고르지_않는다() throws Exception {
        long target = jdbc.queryForObject("SELECT id FROM announcement_complexes WHERE announcement_id = ?", Long.class, id);
        BigDecimal area = new BigDecimal("36.5");
        jdbc.update("UPDATE supply_rows SET exclusive_area = ? WHERE announcement_id = ?", area, id);
        jdbc.update("INSERT INTO housing_types (housing_complex_id, name, exclusive_area, admin_deleted) VALUES (?, '36A', ?, FALSE)",
                complexId, area);
        var link = json.createObjectNode().put("snapshotToken", data(supplyPath()).path("snapshotToken").asText())
                .put("housingComplexId", complexId);

        var response = whileUncommitted("""
                WITH locked AS (SELECT id FROM housing_complexes WHERE id = %d FOR NO KEY UPDATE)
                UPDATE housing_types SET admin_deleted = TRUE WHERE housing_complex_id = (SELECT id FROM locked)
                """.formatted(complexId), () -> send(supplyPath() + "/announcement-complexes/" + target + "/link", link));

        response.andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT housing_complex_id FROM announcement_complexes WHERE id = ?", Long.class,
                target)).isEqualTo(complexId);
        assertThat(jdbc.queryForObject("SELECT housing_type_id FROM supply_rows WHERE announcement_id = ?", Long.class, id))
                .isNull();
    }

    @Test
    void 공고_단지_연결은_잠글_단지가_없거나_휴지통에_있으면_이유를_알리고_연결을_바꾸지_않는다() throws Exception {
        long target = jdbc.queryForObject("SELECT id FROM announcement_complexes WHERE announcement_id = ?", Long.class, id);
        Long linked = jdbc.queryForObject("SELECT housing_complex_id FROM announcement_complexes WHERE id = ?", Long.class,
                target);
        String path = supplyPath() + "/announcement-complexes/" + target + "/link";
        var link = json.createObjectNode().put("snapshotToken", data(supplyPath()).path("snapshotToken").asText());

        send(path, link.deepCopy().put("housingComplexId", Long.MAX_VALUE)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("연결할 단지가 없습니다."));
        jdbc.update("UPDATE housing_complexes SET admin_deleted = TRUE WHERE id = ?", complexId);
        link.put("snapshotToken", data(supplyPath()).path("snapshotToken").asText());
        send(path, link.deepCopy().put("housingComplexId", complexId)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADMIN_DATA_TRASHED"));

        assertThat(jdbc.queryForObject("SELECT housing_complex_id FROM announcement_complexes WHERE id = ?", Long.class,
                target)).isEqualTo(linked);
    }

    /** 다른 트랜잭션이 sql을 실행하고 커밋하지 않은 동안 요청을 보낸다. 요청이 DB 잠금을 기다리는 것을 확인한 뒤 커밋한다. */
    private ResultActions whileUncommitted(String sql, Request request) throws Exception {
        CompletableFuture<ResultActions> response = transactions.execute(status -> {
            jdbc.execute(sql);
            var sent = CompletableFuture.supplyAsync(() -> {
                try {
                    return request.send();
                }
                catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
            });
            awaitLockWait(sent);
            return sent;
        });
        return response.get(20, TimeUnit.SECONDS);
    }

    private void awaitLockWait(CompletableFuture<ResultActions> sent) {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (System.nanoTime() < deadline) {
            assertThat(sent).as("요청은 잠근 공고를 기다려야 한다").isNotDone();
            if (jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM pg_stat_activity WHERE pg_backend_pid() = ANY(pg_blocking_pids(pid)))",
                    Boolean.class)) {
                return;
            }
            try {
                Thread.sleep(20);
            }
            catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(interrupted);
            }
        }
        throw new AssertionError("요청이 공고 행 잠금을 기다리지 않았다");
    }

    @FunctionalInterface
    private interface Request {
        ResultActions send() throws Exception;
    }

    private ObjectNode pdfCorrection() throws Exception {
        var workspace = data(pdfPath());
        var document = (ObjectNode) json.readTree(new ClassPathResource("announcement/import-v1-valid.json").getInputStream());
        ((ObjectNode) document.get("announcement")).put("name", "관리자가 고친 이름");
        var request = json.createObjectNode().put("snapshotToken", workspace.path("snapshotToken").asText());
        request.set("document", document);
        request.putArray("fields").add("name");
        request.putArray("schedules");
        request.putArray("attachments");
        request.set("correction", supplyCorrection(workspace.path("supply")));
        return request;
    }

    private ObjectNode supplyCorrection(JsonNode workspace) {
        var correction = json.createObjectNode().put("operationId", UUID.randomUUID().toString())
                .put("snapshotToken", workspace.path("snapshotToken").asText()).put("reason", "공식 공고문에서 확인")
                .put("sourceUrl", "https://example.com/notice").putNull("sourcePage");
        correction.set("sheet", SupplySheetInputs.json(workspace.path("sheet")));
        ((ObjectNode) correction.path("sheet").path("quotas").get(0)).put("count", 3);
        return correction;
    }

    private String pdfPath() { return "/api/admin/announcements/" + id + "/json-corrections"; }

    private String supplyPath() { return "/api/admin/announcements/" + id + "/supply-corrections"; }

    private JsonNode data(String path) throws Exception {
        return json.readTree(mvc.perform(get(path).with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("data");
    }

    private String preview(String path, ObjectNode request) throws Exception {
        return json.readTree(send(path + "/preview", request).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString()).path("data").path("confirmationToken").asText();
    }

    private ResultActions apply(String path, String key, ObjectNode request, String token) throws Exception {
        var body = json.createObjectNode().put("confirmationToken", token);
        body.set(key, request);
        return send(path, body);
    }

    private ResultActions send(String path, ObjectNode body) throws Exception {
        return mvc.perform(post(path).with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json")
                .content(body.toString()));
    }

    private String name() {
        return jdbc.queryForObject("SELECT name FROM announcements WHERE id = ?", String.class, id);
    }

    private int winnerCount() {
        return jdbc.queryForObject("SELECT household_count FROM supply_quotas WHERE announcement_id = ? AND kind = 'WINNER'",
                Integer.class, id);
    }
}
