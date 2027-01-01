package com.toadzip.backend.eligibility.controller;

import static com.toadzip.backend.eligibility.domain.EligibilityWork.Kind.PROFILE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.toadzip.backend.eligibility.BasicComparisonFixtures;
import com.toadzip.backend.eligibility.domain.EligibilityProfile;
import com.toadzip.backend.eligibility.domain.ProfileField;
import com.toadzip.backend.eligibility.dto.EligibilityRequests.SaveProfile;
import com.toadzip.backend.eligibility.service.EligibilityExtractionDraftService;
import com.toadzip.backend.eligibility.service.EligibilityRecheckWorker;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronizationUtils;
import tools.jackson.databind.JsonNode;

/** PDF 보정 화면의 최신 추출(AI 신청자격)과 적용한 공급행으로 신청자격 초안을 만드는 관리자 API. 실제 Flyway 스키마에서 확인한다. */
class EligibilityExtractionDraftIntegrationTest extends EligibilityIntegrationSupport {
    private static final String SHA = "a".repeat(64);
    private static final String FILE = "인천석남 공고문.pdf";

    @Autowired EligibilityRecheckWorker rechecks;

    @Test
    void 최신_추출과_공급행으로_신청자격을_만들어_곧바로_사용자에게_공개한다() throws Exception {
        long announcement = notice(true);

        JsonNode created = response(fromExtraction(announcement, SHA, null, 0).andExpect(status().isOk()));

        JsonNode draft = created.path("ruleSet");
        JsonNode content = draft.path("content");
        assertThat(created.path("published").asBoolean()).isTrue();
        assertThat(draft.path("status").asString()).isEqualTo("PUBLISHED");
        assertThat(content.path("metadata").path("reviewStatus").asString()).isEqualTo("REVIEWED");
        assertThat(content.path("metadata").path("referenceDate").asString()).isEqualTo("2026-09-30");
        assertThat(content.path("documents").get(0).path("downloadUrl").asString())
                .isEqualTo("https://apply.lh.or.kr/notice.pdf");
        assertThat(content.path("documents").get(0).path("pageCount").asInt()).isEqualTo(23);
        assertThat(texts(content.path("paths"), "label")).containsExactly("청년");
        // 공통 모집수 묶음에 든 청년(소득有) 대상은 묶음 모집수로 모집 중이고, 관리자가 뺀 대상은 잇지 않는다.
        assertThat(texts(content.path("options"), "recruitmentStatus")).containsExactly("RECRUITING");
        assertThat(content.path("supplyUnits").get(0).path("label").asString()).isEqualTo("인천석남 21A");
        assertThat(texts(content.path("commonChecks"), "label")).containsExactly("무주택세대구성원");
        assertThat(content.path("guidances").get(0).path("kind").asString()).isEqualTo("REQUIRED_QUALIFICATION");
        assertThat(content.path("metadata").path("scopeNote").asString()).doesNotContain("고령자");
        assertThat(texts(created.path("notices"))).containsExactly("공급대상과 잇지 못한 신청자격 경로: 고령자");
        // 공개본만 남고 초안은 남지 않는다. 관리자 화면은 공개본을 그대로 다시 읽는다.
        String base = "/api/admin/announcements/" + announcement + "/basic-comparison-rule-set";
        assertThat(response(mvc.perform(get(base + "/draft").with(user("admin").roles("ADMIN")))).isNull()).isTrue();
        JsonNode published = response(mvc.perform(get(base + "/published").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()));
        assertThat(published.path("id").asLong()).isEqualTo(draft.path("id").asLong());
        assertThat(published.path("version").asLong()).isEqualTo(1);
        mvc.perform(get(base + "/published").with(user(Long.toString(USER)).roles("USER")))
                .andExpect(status().isForbidden());
    }

    @Test
    void 다시_적용하면_공개본을_다음_버전으로_바꾼다() throws Exception {
        long announcement = notice(true);
        JsonNode first = response(fromExtraction(announcement, SHA, null, 0).andExpect(status().isOk())).path("ruleSet");

        JsonNode second = response(fromExtraction(announcement, SHA, null, 0).andExpect(status().isOk())).path("ruleSet");

        assertThat(second.path("status").asString()).isEqualTo("PUBLISHED");
        assertThat(second.path("version").asLong()).isEqualTo(first.path("version").asLong() + 1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM basic_comparison_rule_sets WHERE announcement_id = ?",
                Long.class, announcement)).isOne();
    }

    @Test
    void 공개_전_공고는_저장만_하고_그_이유를_알린다() throws Exception {
        long announcement = notice(true);
        jdbc.update("UPDATE announcements SET lifecycle_state = 'UNCONFIRMED' WHERE id = ?", announcement);

        JsonNode created = response(fromExtraction(announcement, SHA, null, 0).andExpect(status().isOk()));

        assertThat(created.path("published").asBoolean()).isFalse();
        assertThat(created.path("ruleSet").path("status").asString()).isEqualTo("DRAFT");
        assertThat(texts(created.path("notices"))).contains(
                "공고가 아직 공개 전이라 신청자격은 저장만 했습니다. 공고를 공개한 뒤 신청자격을 다시 반영하면 사용자에게 보입니다.");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM basic_comparison_rule_sets WHERE announcement_id = ?"
                + " AND status = 'PUBLISHED'", Long.class, announcement)).isZero();
    }

    @Test
    void 주택목록에_집이_있는_공급행은_모집수가_없어도_모집_중이고_예비_0명이면_잇지_않는다() throws Exception {
        // 매입임대는 당첨자 모집수가 없고 예비 모집인원도 비울 수 있다. 집마다 신청하는 공고에는 두 수가 모두 없다.
        long announcement = notice(true);
        jdbc.update("DELETE FROM supply_quotas WHERE announcement_id = ?", announcement);
        JsonNode unknown = response(fromExtraction(announcement, SHA, null, 0).andExpect(status().isOk()));
        assertThat(texts(unknown.at("/ruleSet/content/options"), "recruitmentStatus")).containsOnly("UNKNOWN");
        home(announcement);

        JsonNode recruiting = response(fromExtraction(announcement, SHA, null, 0).andExpect(status().isOk()));

        assertThat(texts(recruiting.at("/ruleSet/content/options"), "recruitmentStatus")).containsOnly("RECRUITING");
        jdbc.update("""
                WITH quota AS (INSERT INTO supply_quotas (announcement_id, kind, household_count, admin_modified)
                    VALUES (?, 'RESERVE', 0, false) RETURNING id, announcement_id)
                INSERT INTO supply_quota_members (supply_quota_id, supply_row_target_id)
                SELECT quota.id, cell.id FROM quota JOIN supply_rows supply_row USING (announcement_id)
                JOIN supply_row_targets cell ON cell.supply_row_id = supply_row.id""", announcement);
        fromExtraction(announcement, SHA, null, 0).andExpect(status().isConflict());
    }

    @Test
    void 매입임대_공고는_금액_구분을_순위로_가려_잇고_모집권역에_사는_사람만_지원_가능으로_비교한다() throws Exception {
        long announcement = notice(true);
        jdbc.update("UPDATE announcements SET supply_type = '매입임대' WHERE id = ?", announcement);
        jdbc.update("DELETE FROM supply_quotas WHERE announcement_id = ?", announcement);
        jdbc.update("UPDATE announcement_supply_targets SET label = CASE display_order WHEN 0 THEN '청년 1순위'"
                + " ELSE '청년 2순위, 3순위' END WHERE announcement_id = ?", announcement);
        home(announcement);
        List<Map<String, Object>> routes = new ArrayList<>();
        for (String name : List.of("1순위", "2순위", "3순위")) {
            routes.add(Map.of("target", name, "supplyTarget", "청년", "supplyTargets", List.of(),
                    "requirements", List.of(Map.of("kind", "AGE", "scope", "APPLICANT", "minimum", 19, "maximum", 39,
                            "asWritten", "만 19세 이상 39세 이하")),
                    "qualifications", List.of(), "summary", name));
        }
        // LH 공고문의 모집권역은 시·도를 줄여 적는다.
        replaceExtraction(announcement, Map.of("targets", routes, "common", Map.of("requirements", List.of(
                Map.of("kind", "RESIDENCE", "regions", List.of("부산", "울산", "경남"), "asWritten", "거주하고 있는 모집권역")),
                "qualifications", List.of(), "summary", "모집권역 거주자")), List.of(), List.of(
                        "eligibility.common.requirements[0]", "eligibility.targets[0].requirements[0]",
                        "eligibility.targets[1].requirements[0]", "eligibility.targets[2].requirements[0]"));

        JsonNode created = response(fromExtraction(announcement, SHA, null, 0).andExpect(status().isOk()));

        assertThat(created.path("published").asBoolean()).isTrue();
        assertThat(texts(created.path("notices"))).isEmpty();
        assertThat(created.at("/ruleSet/content/options")).extracting(
                        option -> option.path("pathId").asString() + " " + option.path("recruitmentStatus").asString()
                                + " " + option.at("/supplyTargets/0/label").asString())
                .containsExactly("path-1 RECRUITING 청년 1순위", "path-2 RECRUITING 청년 2순위, 3순위",
                        "path-3 RECRUITING 청년 2순위, 3순위");
        assertThat(compared(announcement, 0, "48240")).containsExactly("ELIGIBLE", "ELIGIBLE", "ELIGIBLE");
        assertThat(compared(announcement, 1, "11140")).containsExactly("INELIGIBLE", "INELIGIBLE", "INELIGIBLE");
    }

    @Test
    void 초안이_있으면_그_초안의_버전으로만_다시_만든다() throws Exception {
        // 공개 전 공고는 초안으로 남으므로, 다시 적용할 때 그 초안의 버전을 맞춰야 한다.
        long announcement = notice(true);
        jdbc.update("UPDATE announcements SET lifecycle_state = 'UNCONFIRMED' WHERE id = ?", announcement);
        JsonNode first = response(fromExtraction(announcement, SHA, null, 0).andExpect(status().isOk())).path("ruleSet");

        fromExtraction(announcement, SHA, null, 0).andExpect(status().isConflict());
        JsonNode second = response(fromExtraction(announcement, SHA, first.path("id").asLong(),
                first.path("revision").asLong()).andExpect(status().isOk())).path("ruleSet");

        assertThat(second.path("id").asLong()).isEqualTo(first.path("id").asLong());
        assertThat(second.path("revision").asLong()).isEqualTo(first.path("revision").asLong() + 1);
    }

    @Test
    void 워커가_공급대상을_맞추지_못해도_자격_본문의_대상_이름으로_공급표_대상에_잇는다() throws Exception {
        // 공고문 공급표는 '신혼부부·한부모', 자격 본문은 '신혼부부·한부모가족'이라 워커가 supplyTargets를 비워 둔 추출(인천산곡 A1).
        long announcement = notice(true);
        jdbc.update("UPDATE announcement_supply_targets SET label = '신혼부부·한부모' WHERE announcement_id = ?"
                + " AND display_order = 0", announcement);
        List<Map<String, Object>> targets = new ArrayList<>();
        for (String route : List.of("신혼부부", "예비신혼부부", "한부모가족")) {
            targets.add(Map.of("target", route, "supplyTarget", "신혼부부·한부모가족", "supplyTargets", List.of(),
                    "requirements", List.of(Map.of("kind", "OTHER", "asWritten", "입주 전까지 청약통장 가입")),
                    "qualifications", List.of(), "summary", route));
        }
        String extraction = json.writeValueAsString(Map.of("data", Map.of(
                "announcement", Map.of("name", "인천산곡 행복주택"),
                "eligibility", Map.of("common", Map.of("requirements", List.of(Map.of("kind", "NO_HOUSE",
                                "scope", "HOUSEHOLD", "asWritten", "무주택세대구성원")), "qualifications", List.of(),
                                "summary", "무주택세대구성원"), "targets", targets, "exclusions", List.of())),
                "evidence", List.of(Map.of("path", "eligibility.common.requirements[0]", "page", 5, "quote", "무주택세대구성원"))));
        jdbc.update("UPDATE ai_jobs SET result = jsonb_set(result, '{json}', to_jsonb(?::text)) WHERE announcement_id = ?",
                extraction, announcement);

        JsonNode created = response(fromExtraction(announcement, SHA, null, 0).andExpect(status().isOk()));

        JsonNode content = created.path("ruleSet").path("content");
        assertThat(created.path("published").asBoolean()).isTrue();
        assertThat(texts(content.path("paths"), "label")).containsExactly("신혼부부", "예비신혼부부", "한부모가족");
        assertThat(texts(content.path("options"), "recruitmentStatus")).containsOnly("RECRUITING").hasSize(3);
        assertThat(texts(created.path("notices"))).noneMatch(notice -> notice.contains("잇지 못한"));
    }

    @Test
    void 이름이_맞지_않는_공급대상은_저장된_분류로_경로를_잇고_주거약자용_경로는_주거약자용_대상에만_잇는다() throws Exception {
        // 울산다운2 A-3블록: 공급표 표기 '신혼부부 예비신혼부부 한부모가족'은 경로 이름·소속 대상과 맞지 않고 워커가 대상 키도 비웠다.
        long announcement = notice(true);
        jdbc.update("""
                UPDATE announcement_supply_targets
                SET label = '신혼부부 예비신혼부부 한부모가족', target_groups = '["NEWLYWED", "PRE_NEWLYWED", "SINGLE_PARENT"]'
                WHERE announcement_id = ? AND display_order = 0
                """, announcement);
        Long vulnerable = jdbc.queryForObject("""
                INSERT INTO supply_rows (announcement_id, announcement_complex_id, display_order, housing_type_name,
                    supply_category, exclusive_area)
                SELECT ?, id, 1, '21AS', 'NEW_SUPPLY', 21.00 FROM announcement_complexes WHERE announcement_id = ?
                RETURNING id
                """, Long.class, announcement, announcement);
        cell(announcement, vulnerable, "신혼부부 예비신혼부부 한부모가족(주거약자용)", 2, 3);
        jdbc.update("""
                UPDATE announcement_supply_targets
                SET target_groups = '["NEWLYWED", "PRE_NEWLYWED", "SINGLE_PARENT", "HOUSING_VULNERABLE"]'
                WHERE announcement_id = ? AND display_order = 2
                """, announcement);
        List<Map<String, Object>> routes = new ArrayList<>();
        for (List<String> route : List.of(List.of("신혼부부", "NEWLYWED"), List.of("주거약자용 신혼부부", "NEWLYWED",
                "HOUSING_VULNERABLE"))) {
            routes.add(Map.of("target", route.getFirst(), "supplyTarget", "신혼부부·한부모가족", "supplyTargets", List.of(),
                    "groups", route.subList(1, route.size()),
                    "requirements", List.of(Map.of("kind", "OTHER", "asWritten", "입주 전까지 청약통장 가입")),
                    "qualifications", List.of(), "summary", route.getFirst()));
        }
        replaceExtraction(announcement, Map.of("targets", routes), List.of());
        long general = jdbc.queryForObject("SELECT id FROM supply_rows WHERE announcement_id = ? AND display_order = 0",
                Long.class, announcement);

        JsonNode created = response(fromExtraction(announcement, SHA, null, 0).andExpect(status().isOk()));

        JsonNode content = created.path("ruleSet").path("content");
        assertThat(texts(content.path("paths"), "label")).containsExactly("신혼부부", "주거약자용 신혼부부");
        assertThat(texts(content.path("options"), "pathId")).containsExactly("path-1", "path-2");
        assertThat(texts(content.path("options"), "supplyUnitId")).containsExactly("unit-" + general, "unit-" + vulnerable);
        assertThat(texts(created.path("notices"))).noneMatch(notice -> notice.contains("잇지 못한"));
    }

    @Test
    void 같은_표기라도_신청_조건이_다른_대상은_처음_만들_때와_다시_만들_때_모두_각기_다른_경로에_잇는다() throws Exception {
        long announcement = notice(true);
        jdbc.update("UPDATE announcement_supply_targets SET application_condition = '소득 있음'"
                + " WHERE announcement_id = ? AND label = '청년'", announcement);
        Long second = jdbc.queryForObject("""
                INSERT INTO supply_rows (announcement_id, announcement_complex_id, display_order, housing_type_name,
                    supply_category, exclusive_area)
                SELECT ?, id, 1, '36A', 'NEW_SUPPLY', 36.00 FROM announcement_complexes WHERE announcement_id = ?
                RETURNING id
                """, Long.class, announcement, announcement);
        cell(announcement, second, "청년", "소득 없음", 2, 5);
        List<Map<String, Object>> routes = List.of(
                route("청년(소득 있음)", List.of("t0"), "eligibility.targets[0]"),
                route("청년(소득 없음)", List.of("t1"), "eligibility.targets[1]"));
        replaceExtraction(announcement, Map.of("targets", routes), List.of(
                Map.of("key", "t0", "label", "청년", "applicationCondition", "소득 있음"),
                Map.of("key", "t1", "label", "청년", "applicationCondition", "소득 없음")));
        long first = jdbc.queryForObject("SELECT id FROM supply_rows WHERE announcement_id = ? AND display_order = 0",
                Long.class, announcement);

        JsonNode created = response(fromExtraction(announcement, SHA, null, 0).andExpect(status().isOk()))
                .path("ruleSet").path("content");
        JsonNode recreated = response(fromExtraction(announcement, SHA, null, 0).andExpect(status().isOk()))
                .path("ruleSet").path("content");

        for (JsonNode content : List.of(created, recreated)) {
            assertThat(texts(content.path("paths"), "label")).containsExactly("청년(소득 있음)", "청년(소득 없음)");
            assertThat(texts(content.path("options"), "supplyUnitId")).containsExactly("unit-" + first, "unit-" + second);
            assertThat(texts(content.path("options"), "pathId")).containsExactly("path-1", "path-2");
            assertThat(content.path("options").get(0).path("supplyTargets").get(0).path("applicationCondition")
                    .asString()).isEqualTo("소득 있음");
            assertThat(content.path("options").get(1).path("supplyTargets").get(0).path("applicationCondition")
                    .asString()).isEqualTo("소득 없음");
        }
    }

    @Test
    void 정본을_확정하기_전_공고는_신청_단위가_없어_초안을_만들지_않는다() throws Exception {
        long announcement = notice(true);
        // 공급행이 저장돼 있어도 공고문으로 확정하기 전에는 공급으로 읽지 않는다. 이을 공급대상이 없어 초안을 거절한다.
        jdbc.update("UPDATE announcements SET supply_confirmed_at = NULL WHERE id = ?", announcement);
        entities.clear();

        rejected(announcement, SHA, "공급대상과 이어지는 신청자격 경로가 없어");

        assertThat(jdbc.queryForObject("SELECT count(*) FROM basic_comparison_rule_sets WHERE announcement_id = ?",
                Long.class, announcement)).isZero();
    }

    @Test
    void 관리자가_신청_조건을_고쳐_워커가_이은_대상_키가_공급표에_없어도_대상_이름으로_경로를_잇는다() throws Exception {
        long announcement = notice(true);
        // 보정에서 관리자가 신청 조건을 고친 대상은, 공고문에서 읽은 조건이 붙은 워커의 키와 같을 수 없다.
        jdbc.update("UPDATE announcement_supply_targets SET application_condition = '소득 있음'"
                + " WHERE announcement_id = ? AND label = '청년'", announcement);
        replaceExtraction(announcement, Map.of("targets", List.of(route("청년", List.of("t0"), "eligibility.targets[0]"))),
                List.of(Map.of("key", "t0", "label", "청년", "applicationCondition", "무주택 미혼 청년")));
        long row = jdbc.queryForObject("SELECT id FROM supply_rows WHERE announcement_id = ? AND display_order = 0",
                Long.class, announcement);

        JsonNode created = response(fromExtraction(announcement, SHA, null, 0).andExpect(status().isOk()));

        JsonNode content = created.path("ruleSet").path("content");
        assertThat(texts(content.path("paths"), "label")).containsExactly("청년");
        assertThat(texts(content.path("options"), "pathId")).containsExactly("path-1");
        assertThat(texts(content.path("options"), "supplyUnitId")).containsExactly("unit-" + row);
        assertThat(content.path("options").get(0).path("supplyTargets")).hasSize(1);
        assertThat(content.path("options").get(0).path("supplyTargets").get(0).path("label").asString())
                .isEqualTo("청년");
        assertThat(content.path("options").get(0).path("supplyTargets").get(0).path("applicationCondition")
                .asString()).isEqualTo("소득 있음");
        assertThat(texts(created.path("notices"))).noneMatch(notice -> notice.contains("잇지 못한"));
    }

    @Test
    void 그_칸만의_모집수가_0인_행은_다른_행과_함께_쓰는_모집수가_있어도_선택지에서_뺀다() throws Exception {
        long announcement = notice(true);
        long first = jdbc.queryForObject("SELECT id FROM supply_rows WHERE announcement_id = ? AND display_order = 0",
                Long.class, announcement);
        Long second = jdbc.queryForObject("""
                INSERT INTO supply_rows (announcement_id, announcement_complex_id, display_order, housing_type_name,
                    supply_category, exclusive_area)
                SELECT ?, id, 1, '36A', 'NEW_SUPPLY', 36.00 FROM announcement_complexes WHERE announcement_id = ?
                RETURNING id
                """, Long.class, announcement, announcement);
        // 두 행의 청년 칸이 함께 쓰는 수 5와, 둘째 행 청년 칸만의 수 0. 칸이 든 가장 작은 묶음(그 칸만의 0)을 따른다.
        Long youth = jdbc.queryForObject("SELECT id FROM announcement_supply_targets WHERE announcement_id = ?"
                + " AND label = '청년'", Long.class, announcement);
        Long firstCell = jdbc.queryForObject("SELECT id FROM supply_row_targets WHERE supply_row_id = ?"
                + " AND supply_target_id = ?", Long.class, first, youth);
        Long secondCell = jdbc.queryForObject("INSERT INTO supply_row_targets (supply_row_id, supply_target_id,"
                + " display_order) VALUES (?, ?, 0) RETURNING id", Long.class, second, youth);
        quota(announcement, 0, secondCell);
        quota(announcement, 5, firstCell, secondCell);

        JsonNode content = response(fromExtraction(announcement, SHA, null, 0).andExpect(status().isOk()))
                .path("ruleSet").path("content");

        assertThat(texts(content.path("options"), "supplyUnitId")).containsExactly("unit-" + first);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void 모집수가_0이거나_없어도_예비자를_모집하는_대상은_모집_중인_선택지에_잇는다(boolean zeroWinners) throws Exception {
        // 예비입주자 모집 공고는 모집수를 0으로 적거나(다산진건) 아예 적지 않는다(구미송정). 예비자로 신청할 수 있는 대상이다.
        long announcement = notice(true);
        long row = jdbc.queryForObject("SELECT id FROM supply_rows WHERE announcement_id = ?", Long.class, announcement);
        jdbc.update("UPDATE supply_quotas SET household_count = 0 WHERE announcement_id = ? AND kind = 'WINNER'",
                announcement);
        Long youthCell = jdbc.queryForObject("""
                SELECT c.id FROM supply_row_targets c JOIN announcement_supply_targets t ON t.id = c.supply_target_id
                WHERE c.supply_row_id = ? AND t.label = '청년'
                """, Long.class, row);
        if (!zeroWinners) {
            jdbc.update("""
                    DELETE FROM supply_quotas q USING supply_quota_members m
                    WHERE m.supply_quota_id = q.id AND m.supply_row_target_id = ? AND q.kind = 'WINNER'
                    """, youthCell);
        }
        Long reserve = jdbc.queryForObject("""
                INSERT INTO supply_quotas (announcement_id, kind, household_count, admin_modified)
                VALUES (?, 'RESERVE', 50, false) RETURNING id
                """, Long.class, announcement);
        jdbc.update("INSERT INTO supply_quota_members (supply_quota_id, supply_row_target_id) VALUES (?, ?)",
                reserve, youthCell);

        JsonNode content = response(fromExtraction(announcement, SHA, null, 0).andExpect(status().isOk()))
                .path("ruleSet").path("content");

        assertThat(texts(content.path("paths"), "label")).containsExactly("청년");
        assertThat(texts(content.path("options"), "supplyUnitId")).containsExactly("unit-" + row);
        assertThat(texts(content.path("options"), "recruitmentStatus")).containsExactly("RECRUITING");
    }

    @Test
    void 자동_판정할_조건이_하나도_없어도_직접_확인으로_초안을_남긴다() throws Exception {
        // 공통 요건을 하나도 자동 판정할 수 없으면 모두 직접 확인 안내가 되고, 경로는 신청 가능으로 확정되지 않는다.
        long nothingJudgeable = notice(true);
        jdbc.update("UPDATE ai_jobs SET result = jsonb_set(result, '{json}', to_jsonb(replace(result->>'json',"
                + " '\"kind\":\"NO_HOUSE\"', '\"kind\":\"OTHER\"'))) WHERE announcement_id = ?", nothingJudgeable);

        JsonNode content = response(fromExtraction(nothingJudgeable, SHA, null, 0).andExpect(status().isOk()))
                .path("ruleSet").path("content");

        assertThat(content.path("commonChecks").isEmpty()).isTrue();
        // 경로마다 그 경로 전체에 걸리는 직접 확인이 있어야 판정이 판단 보류로 남는다.
        for (JsonNode path : content.path("paths")) {
            String id = path.path("id").asString();
            boolean direct = false;
            for (JsonNode guidance : content.path("guidances")) {
                for (JsonNode target : guidance.path("targets")) {
                    direct |= guidance.path("kind").asString().equals("REQUIRED_QUALIFICATION")
                            && (target.path("scope").asString().equals("ANNOUNCEMENT")
                            || target.path("scope").asString().equals("PATH") && target.path("pathId").asString().equals(id));
                }
            }
            assertThat(direct).as("경로 %s의 직접 확인", id).isTrue();
        }
    }

    @Test
    void 계약에_없는_종류의_요건은_초안_저장이_커밋된_뒤에만_공고와_함께_기록한다() throws Exception {
        long announcement = notice(true);
        jdbc.update("UPDATE ai_jobs SET result = jsonb_set(result, '{json}', to_jsonb(replace(result->>'json',"
                + " '\"kind\":\"NO_HOUSE\"', '\"kind\":\"PET_OWNER\"'))) WHERE announcement_id = ?", announcement);
        Logger logger = (Logger) LoggerFactory.getLogger(EligibilityExtractionDraftService.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            // 저장하지 않는 미리보기는 몇 번을 열어도 기록하지 않는다.
            mvc.perform(get(admin(announcement) + "/from-extraction/preview").param("pdfSha256", SHA)
                    .with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
            TransactionSynchronizationUtils.triggerAfterCommit();
            assertThat(logs.list).isEmpty();

            fromExtraction(announcement, SHA, null, 0).andExpect(status().isOk());

            // 저장했어도 커밋 전에는 기록하지 않는다. 바깥(공고 보정·자동 공개)이 되돌리면 저장되지 않은 것이기 때문이다.
            assertThat(logs.list).isEmpty();
            // 테스트 트랜잭션은 커밋하지 않으므로 커밋 뒤에 하기로 등록된 일을 직접 실행한다.
            TransactionSynchronizationUtils.triggerAfterCommit();
            assertThat(logs.list).singleElement().satisfies(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.WARN);
                assertThat(event.getFormattedMessage()).isEqualTo("event=eligibility.extraction.unknown_kind"
                        + " announcementId=" + announcement + " kind=PET_OWNER path=eligibility.common.requirements[0]");
            });
        } finally {
            logger.detachAppender(logs);
        }
    }

    @Test
    void 초안을_만들_수_없는_상태는_이유와_함께_거절하고_초안을_남기지_않는다() throws Exception {
        long withoutExtraction = announcement();
        rejected(withoutExtraction, SHA, "PDF 추출 결과가 없습니다");

        long otherPdf = notice(true);
        rejected(otherPdf, "b".repeat(64), "화면의 PDF와 최신 추출 결과가 다릅니다");

        long withoutAttachment = notice(true);
        jdbc.update("DELETE FROM announcement_attachments WHERE announcement_id = ?", withoutAttachment);
        rejected(withoutAttachment, SHA, "공고 첨부에 없어");

        long olderWorker = notice(false);
        rejected(olderWorker, SHA, "이 추출 결과에는 신청자격이 없습니다");

        // 공급표에 칸이 하나도 없는 공급행은 대상 구분이 없는 행이 아니다. 아무 경로도 잇지 않는다.
        long allTargetsExcluded = notice(true);
        jdbc.update("DELETE FROM supply_row_targets WHERE supply_row_id IN"
                + " (SELECT id FROM supply_rows WHERE announcement_id = ?)", allTargetsExcluded);
        rejected(allTargetsExcluded, SHA, "공급대상과 이어지는 신청자격 경로가 없어");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM basic_comparison_rule_sets WHERE announcement_id = ?",
                Long.class, allTargetsExcluded)).isZero();

        mvc.perform(post(admin(otherPdf) + "/from-extraction").with(user(Long.toString(USER)).roles("USER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body(SHA, null, 0)))
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM basic_comparison_rule_sets WHERE announcement_id IN (?, ?, ?, ?)",
                Long.class, withoutExtraction, otherPdf, withoutAttachment, olderWorker)).isZero();
    }

    @Test
    void 적용_전_미리보기는_공급행_없이_변환_결과를_보이고_저장하지_않는다() throws Exception {
        long announcement = notice(true);
        jdbc.update("DELETE FROM supply_rows WHERE announcement_id = ?", announcement);
        jdbc.update("DELETE FROM announcement_attachments WHERE announcement_id = ?", announcement);

        JsonNode content = response(mvc.perform(get(admin(announcement) + "/from-extraction/preview")
                .param("pdfSha256", SHA).with(user("admin").roles("ADMIN"))).andExpect(status().isOk()));

        assertThat(texts(content.path("paths"), "label")).containsExactly("청년", "고령자");
        assertThat(texts(content.path("commonChecks"), "label")).containsExactly("무주택세대구성원");
        // 입력으로 판정할 수 없는 청약통장 요건은 판정을 막지 않는 목록으로 근거 쪽과 함께 보인다.
        JsonNode listed = null;
        for (JsonNode guidance : content.path("guidances")) {
            if (guidance.path("title").asString().equals("신청 전에 확인할 자격")) {
                listed = guidance;
            }
        }
        assertThat(listed).isNotNull();
        assertThat(listed.path("kind").asString()).isEqualTo("REQUIRED_CHECK");
        assertThat(texts(listed.path("items"))).containsExactly("입주 전까지 청약통장 가입");
        String evidence = listed.path("evidenceIds").get(0).asString();
        List<Integer> pages = new ArrayList<>();
        content.path("evidences").forEach(item -> {
            if (item.path("id").asString().equals(evidence)) {
                pages.add(item.path("firstPage").asInt());
            }
        });
        assertThat(pages).containsExactly(5);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM basic_comparison_rule_sets WHERE announcement_id = ?",
                Long.class, announcement)).isZero();

        mvc.perform(get(admin(announcement) + "/from-extraction/preview").param("pdfSha256", "b".repeat(64))
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("화면의 PDF와 최신 추출 결과가 다릅니다")));
        mvc.perform(get(admin(announcement) + "/from-extraction/preview").param("pdfSha256", SHA)
                .with(user(Long.toString(USER)).roles("USER"))).andExpect(status().isForbidden());
    }

    private void rejected(long announcement, String sha, String message) throws Exception {
        fromExtraction(announcement, sha, null, 0).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BASIC_COMPARISON_CONFLICT"))
                .andExpect(jsonPath("$.message").value(containsString(message)));
    }

    /** 공급표 칸 하나와 그 칸만의 당첨 수. */
    private void cell(long announcement, long row, String label, int order, int winnerCount) {
        cell(announcement, row, label, "", order, winnerCount);
    }

    private void cell(long announcement, long row, String label, String condition, int order, int winnerCount) {
        Long target = jdbc.queryForObject("""
                INSERT INTO announcement_supply_targets (announcement_id, label, application_condition, display_order,
                    admin_modified) VALUES (?, ?, ?, ?, false) RETURNING id
                """, Long.class, announcement, label, condition, order);
        Long cell = jdbc.queryForObject("INSERT INTO supply_row_targets (supply_row_id, supply_target_id, display_order)"
                + " VALUES (?, ?, ?) RETURNING id", Long.class, row, target, order);
        Long quota = jdbc.queryForObject("""
                INSERT INTO supply_quotas (announcement_id, kind, household_count, admin_modified)
                VALUES (?, 'WINNER', ?, false) RETURNING id
                """, Long.class, announcement, winnerCount);
        jdbc.update("INSERT INTO supply_quota_members (supply_quota_id, supply_row_target_id) VALUES (?, ?)", quota, cell);
    }

    private void quota(long announcement, int winnerCount, Long... cells) {
        Long quota = jdbc.queryForObject("""
                INSERT INTO supply_quotas (announcement_id, kind, household_count, admin_modified)
                VALUES (?, 'WINNER', ?, false) RETURNING id
                """, Long.class, announcement, winnerCount);
        for (Long cell : cells) {
            jdbc.update("INSERT INTO supply_quota_members (supply_quota_id, supply_row_target_id) VALUES (?, ?)",
                    quota, cell);
        }
    }

    /** 공고의 공급행에 주택목록의 집 한 채를 넣는다. */
    /** 이 시군구에 사는 회원의 '내 조건과 비교' 결과를 신청 단위 순서로 읽는다. */
    private List<String> compared(long announcement, long profileVersion, String region) throws Exception {
        EligibilityProfile profile = BasicComparisonFixtures.with(BasicComparisonFixtures.b(),
                ProfileField.RESIDENCE_REGION, region);
        mvc.perform(put("/api/v2/me/eligibility-profile").with(user(Long.toString(USER)).roles("USER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new SaveProfile(profileVersion, 3, profile))))
                .andExpect(status().isOk());
        assertThat(rechecks.runOnce(PROFILE)).isTrue();
        return texts(response(mvc.perform(get("/api/v2/announcements/" + announcement + "/eligibility")
                .with(user(Long.toString(USER)).roles("USER"))).andExpect(status().isOk())).at("/result/options"), "status");
    }

    private void home(long announcement) {
        jdbc.update("""
                WITH building AS (INSERT INTO housing_complexes (source_complex_identifier, name, supply_type, provider,
                        road_address, legal_dong_code, province_code, city_county_district_code, latitude, longitude)
                    VALUES ('ADMIN:home-test', '을지로 30', 'PURCHASED_RENTAL', 'LH', '서울특별시 중구 을지로 30', '1114010300',
                        '11', '11140', 37.5665, 126.978) RETURNING id)
                INSERT INTO recruited_homes (announcement_id, supply_row_id, housing_complex_id, unit_number, display_order,
                    grouped)
                SELECT supply_row.announcement_id, supply_row.id, building.id, '101', 0, false
                FROM building, supply_rows supply_row WHERE supply_row.announcement_id = ?""", announcement);
        entities.clear();
    }

    /** 공고 하나: 공급행 1개(청년 10명, 고령자 대상), PDF 첨부, 신청자격이 든(또는 이전 워커라 없는) 성공 추출. */
    private long notice(boolean withEligibility) throws Exception {
        long announcement = announcement();
        // 공고문 보정을 적용해 정본을 확정한 공고다. 신청 단위는 정본 공급표에서 읽는다.
        jdbc.update("UPDATE announcements SET posted_date = '2026-09-30', supply_confirmed_at = now() WHERE id = ?",
                announcement);
        jdbc.update("""
                INSERT INTO announcement_attachments (announcement_id, display_order, file_name, file_type, file_url)
                VALUES (?, 0, ?, 'ANNOUNCEMENT', 'https://apply.lh.or.kr/notice.pdf')
                """, announcement, FILE);
        Long complex = jdbc.queryForObject("""
                INSERT INTO announcement_complexes (announcement_id, source_complex_name, created_at)
                VALUES (?, '인천석남', CURRENT_TIMESTAMP) RETURNING id
                """, Long.class, announcement);
        Long row = jdbc.queryForObject("""
                INSERT INTO supply_rows (announcement_id, announcement_complex_id, display_order, housing_type_name,
                    supply_category, exclusive_area)
                VALUES (?, ?, 0, '21A', 'NEW_SUPPLY', 21.00) RETURNING id
                """, Long.class, announcement, complex);
        cell(announcement, row, "청년", 0, 10);
        cell(announcement, row, "고령자(주거약자용)", 1, 0);
        Map<String, Object> data = new LinkedHashMap<>(Map.of("announcement", Map.of("name", "인천석남 행복주택")));
        if (withEligibility) {
            data.put("eligibility", Map.of(
                    "common", Map.of("requirements", List.of(Map.of("kind", "NO_HOUSE", "scope", "HOUSEHOLD",
                            "asWritten", "무주택세대구성원")), "qualifications", List.of(), "summary", "무주택세대구성원"),
                    "targets", List.of(
                            Map.of("target", "청년", "supplyTarget", "청년", "supplyTargets", List.of("청년"),
                                    "requirements", List.of(Map.of("kind", "OTHER", "asWritten", "입주 전까지 청약통장 가입")),
                                    "qualifications", List.of(), "summary", "청년"),
                            Map.of("target", "고령자", "supplyTarget", "고령자", "supplyTargets", List.of(),
                                    "requirements", List.of(), "qualifications", List.of(), "summary", "고령자")),
                    "exclusions", List.of()));
        }
        String extraction = json.writeValueAsString(Map.of("data", data, "evidence", List.of(
                Map.of("path", "eligibility.common.requirements[0]", "page", 3, "quote", "무주택세대구성원"),
                Map.of("path", "eligibility.targets[0].requirements[0]", "page", 5, "quote", "청약통장"))));
        String result = json.writeValueAsString(Map.of("json", extraction, "pages", List.of(1, 3, 5), "totalPages", 23,
                "warnings", List.of(), "usage", Map.of("promptTokens", 1, "outputTokens", 1, "thinkingTokens", 0)));
        jdbc.update("""
                INSERT INTO ai_jobs (kind, announcement_id, request_source, status, next_attempt_at, file_name, pdf_sha256,
                    result, created_at, completed_at)
                VALUES ('ANNOUNCEMENT_PDF_EXTRACTION', ?, 'ADMIN', 'SUCCEEDED', now(), ?, ?, ?::jsonb, now(), now())
                """, announcement, FILE, SHA, result);
        // SQL로 바꾼 확정 시각을 공고 엔티티가 읽게 영속성 컨텍스트를 비운다.
        entities.clear();
        return announcement;
    }

    /** 신청자격 경로 하나: 워커가 이은 공급표 대상 키와 판정을 막지 않는 요건 하나. */
    private static Map<String, Object> route(String name, List<String> keys, String path) {
        return Map.of("target", name, "supplyTarget", "청년", "supplyTargets", List.of("청년"), "supplyTargetKeys", keys,
                "requirements", List.of(Map.of("kind", "OTHER", "asWritten", "입주 전까지 청약통장 가입")),
                "qualifications", List.of(), "summary", name);
    }

    /** 공고의 성공 추출을 이 신청자격 경로(eligibility 안의 칸)와 공급표 대상으로 바꾼다. 공통 요건은 무주택세대구성원이다. */
    private void replaceExtraction(long announcement, Map<String, Object> eligibility, List<Map<String, Object>> targets)
            throws Exception {
        replaceExtraction(announcement, eligibility, targets, List.of("eligibility.common.requirements[0]"));
    }

    /** evidencePaths는 원문 근거가 있는 요건이다. 근거가 없는 요건은 판정하지 않는다. */
    private void replaceExtraction(long announcement, Map<String, Object> eligibility, List<Map<String, Object>> targets,
            List<String> evidencePaths) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>(Map.of("common", Map.of("requirements", List.of(Map.of(
                        "kind", "NO_HOUSE", "scope", "HOUSEHOLD", "asWritten", "무주택세대구성원")),
                "qualifications", List.of(), "summary", "무주택세대구성원"), "exclusions", List.of()));
        body.putAll(eligibility);
        String extraction = json.writeValueAsString(Map.of("data", Map.of(
                        "announcement", Map.of("name", "인천석남 행복주택"), "eligibility", body,
                        "supplySheet", Map.of("targets", targets)),
                "evidence", evidencePaths.stream().map(path -> Map.of("path", path, "page", 3, "quote", "무주택세대구성원"))
                        .toList()));
        jdbc.update("UPDATE ai_jobs SET result = jsonb_set(result, '{json}', to_jsonb(?::text)) WHERE announcement_id = ?",
                extraction, announcement);
        entities.clear();
    }

    private ResultActions fromExtraction(long announcement, String sha, Long draftId, long revision) throws Exception {
        return mvc.perform(post(admin(announcement) + "/from-extraction").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body(sha, draftId, revision)));
    }

    private String body(String sha, Long draftId, long revision) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>(Map.of("pdfSha256", sha, "expectedRevision", revision));
        if (draftId != null) {
            body.put("expectedDraftId", draftId);
        }
        return json.writeValueAsString(body);
    }

    private static List<String> texts(JsonNode items, String field) {
        List<String> values = new ArrayList<>();
        items.forEach(item -> values.add(item.path(field).asString()));
        return values;
    }

    private static List<String> texts(JsonNode items) {
        List<String> values = new ArrayList<>();
        items.forEach(item -> values.add(item.asString()));
        return values;
    }
}
