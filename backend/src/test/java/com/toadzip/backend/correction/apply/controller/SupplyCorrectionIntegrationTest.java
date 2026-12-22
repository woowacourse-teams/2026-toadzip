package com.toadzip.backend.correction.apply.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.complex.domain.AgencyComplex;
import com.toadzip.backend.announcement.complex.domain.AnnouncementComplex;
import com.toadzip.backend.announcement.complex.domain.ComplexLinkMethod;
import com.toadzip.backend.announcement.fixture.SupplySheetInputs;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementApplicationSchedule;
import com.toadzip.backend.announcement.schedule.domain.ApplicationScheduleState;
import com.toadzip.backend.announcement.supply.domain.SupplyCategory;
import com.toadzip.backend.announcement.supply.domain.SupplyRow;
import com.toadzip.backend.announcement.supply.domain.SupplyRowSeed;
import com.toadzip.backend.announcement.supply.domain.SupplySheetSeed;
import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.ComplexHousingTypes;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.domain.HousingTypeFixtures;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.location.domain.JusoAddress;
import com.toadzip.backend.location.exception.AddressLookupException;
import com.toadzip.backend.location.repository.external.JusoAddressClient;
import com.toadzip.backend.notification.NotificationFixtures;
import com.toadzip.backend.quality.domain.QualityResource;
import com.toadzip.backend.quality.service.QualityComparisonService;
import com.toadzip.backend.writeownership.exception.WriteOwnershipUnavailableException;
import com.toadzip.backend.writeownership.service.WriteOwnershipService;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * 공급 보정 작업대(/supply-corrections). 작업실은 공고 공급표 보기를 주고, 보정 요청은 공급표 전체를 보내며 요청에 없는 개체는 지운다.
 * 픽스처는 옛 공급행·공급대상을 만들고 DB 동기화가 공급표를 만든다.
 */
@IntegrationTest
@Transactional
@Sql("/db/migration/V20261016_01__quality_comparison_workflow.sql")
class SupplyCorrectionIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private EntityManager entities;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private QualityComparisonService comparisons;
    @Autowired private WriteOwnershipService ownership;
    @Autowired private JusoAddressClient juso;

    @BeforeEach
    void setUp() {
        // 공용 컨텍스트에서는 다른 테스트가 커밋한 행이 남아 결과에 섞이므로, 테스트 트랜잭션 안에서 비우고 끝나면 롤백한다.
        jdbc.update("TRUNCATE announcements, admin_data_changes CASCADE");
        doAnswer(call ->
                mock(WriteOwnershipService.Execution.class)).when(ownership).acquire();
    }

    @Test
    void 작업실은_저장된_개체를_보기_key로_가리키는_공급표를_준다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();

        var sheet = workspace(id).get("sheet");

        var type = sheet.get("housingTypes").get(0);
        assertThat(type.get("key").asText()).isEqualTo("row:" + row.getId());
        assertThat(type.get("name").asText()).isEqualTo("26");
        assertThat(type.get("housingTypeId").asLong()).isEqualTo(row.getHousingType().getId());
        assertThat(type.has("newHousingType")).isFalse();
        var target = sheet.get("targets").get(0);
        assertThat(target.get("key").asText()).isEqualTo("target:" + target.get("id").asLong());
        assertThat(target.get("label").asText()).isEqualTo("일반");
        var cell = sheet.get("cells").get(0);
        String cellKey = cell.get("key").asText();
        assertThat(cellKey).isEqualTo("cell:" + cell.get("id").asLong());
        assertThat(cell.get("housingType").asText()).isEqualTo(type.get("key").asText());
        assertThat(cell.get("target").asText()).isEqualTo(target.get("key").asText());
        assertThat(sheet.get("quotas")).singleElement().satisfies(quota -> {
            assertThat(quota.get("kind").asText()).isEqualTo("WINNER");
            assertThat(quota.get("count").asInt()).isEqualTo(10);
            assertThat(quota.get("members").toString()).isEqualTo("[\"" + cellKey + "\"]");
        });
        // 금액은 원 단위 정수 문자열이다.
        assertThat(sheet.get("leaseTerms").get(0).get("rentalDeposit").asText()).isEqualTo("100000000");
        assertThat(sheet.get("leaseTerms").get(0).get("monthlyRent").asText()).isEqualTo("200000");
    }

    @Test
    void 미리보기는_저장하지_않고_적용하면_같은_개체를_고쳐_관리자_수정으로_표시하고_공개_응답에_보인다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        var before = workspace(id).get("sheet");
        var request = request(id);
        type(request, 0).put("name", "26A").put("exclusiveArea", new BigDecimal("26.5195"));
        ((ObjectNode) sheet(request).get("quotas").get(0)).put("count", 9);
        ((ObjectNode) sheet(request).get("leaseTerms").get(0)).put("monthlyRent", "0");

        var preview = preview(id, request);

        assertThat(preview.at("/after/housingTypes/0/key").asText()).isEqualTo("row:" + row.getId());
        assertThat(preview.at("/after/housingTypes/0/adminModified").asBoolean()).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_data_changes", Long.class)).isZero();
        assertThat(workspace(id).get("sheet")).isEqualTo(before);

        apply(id, request, preview).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.alreadyApplied").value(false))
                .andExpect(jsonPath("$.data.workspace.sheet.housingTypes[0].name").value("26A"));
        entities.flush(); entities.clear();

        // 관리자가 저장한 공급표는 정본으로 확정되어 정제가 다시 만들지 않는다.
        assertThat(supplyConfirmed(id)).isTrue();
        var after = workspace(id).get("sheet");
        // 주택형·공급대상·칸은 같은 ID로 남는다. 신청자격 단위(unit-{공급행 ID})와 공개 응답의 행 ID가 그대로다.
        for (var list : List.of("housingTypes", "targets", "cells")) {
            assertThat(keys(after.get(list))).isEqualTo(keys(before.get(list)));
        }
        assertThat(after.at("/housingTypes/0/adminModified").asBoolean()).isTrue();
        assertThat(after.at("/housingTypes/0/exclusiveArea").decimalValue()).isEqualByComparingTo("26.5195");
        assertThat(after.at("/quotas/0/count").asInt()).isEqualTo(9);
        assertThat(after.at("/quotas/0/adminModified").asBoolean()).isTrue();
        // 공통 주택형 면적은 그대로 두고 공고 면적만 바꾼다.
        assertThat(entities.find(HousingType.class, row.getHousingType().getId()).getExclusiveArea()).isEqualByComparingTo("26.4673");
        mvc.perform(get("/api/v1/announcements/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.supplyRows[0].supplyRowId").value(row.getId()))
                .andExpect(jsonPath("$.data.supplyRows[0].displayHousingTypeName").value("26A"))
                .andExpect(jsonPath("$.data.supplyRows[0].exclusiveArea").value(26.5195))
                .andExpect(jsonPath("$.data.supplyRows[0].targets[0].supplyHouseholdCount").value(9))
                .andExpect(jsonPath("$.data.supplyRows[0].targets[0].monthlyRent").value(0));
        String history = jdbc.queryForObject("SELECT after_value FROM admin_data_changes WHERE action = 'CORRECT_SUPPLY'",
                String.class);
        assertThat(json.readTree(history).propertyNames()).containsExactlyInAnyOrder("sheet", "reason", "sourceUrl",
                "sourcePage", "operationId");
    }

    @Test
    void 공급대상_분류만_바꿔도_저장하고_대상을_관리자_수정으로_표시하며_같은_분류_두_번은_거절한다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        var before = workspace(id).get("sheet");
        assertThat(before.at("/targets/0/groups").toString()).isEqualTo("[]");

        var duplicated = request(id);
        ((ObjectNode) sheet(duplicated).get("targets").get(0)).putArray("groups").add("GENERAL").add("GENERAL");
        rejects(id, duplicated, "같은 공급대상 분류가 두 번");
        // 빈 값과 서버가 모르는 분류(목록에 없는 상수)는 요청을 읽을 때 거절한다.
        for (String invalid : List.of("[null]", "[\"DISABLED\"]")) {
            var wrong = request(id);
            ((ObjectNode) sheet(wrong).get("targets").get(0)).set("groups", json.readTree(invalid));
            mvc.perform(post(root(id) + "/preview").with(user("admin").roles("ADMIN")).with(csrf())
                    .contentType("application/json").content(json.writeValueAsString(wrong)))
                    .andExpect(status().isBadRequest());
        }

        var request = request(id);
        ((ObjectNode) sheet(request).get("targets").get(0)).putArray("groups").add("HOUSING_VULNERABLE").add("GENERAL");
        var preview = preview(id, request);
        assertThat(preview.at("/after/targets/0/groups").toString()).isEqualTo("[\"GENERAL\",\"HOUSING_VULNERABLE\"]");
        apply(id, request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();

        var after = workspace(id).get("sheet");
        assertThat(keys(after.get("targets"))).isEqualTo(keys(before.get("targets")));
        assertThat(after.at("/targets/0/groups").toString()).isEqualTo("[\"GENERAL\",\"HOUSING_VULNERABLE\"]");
        assertThat(jdbc.queryForObject("SELECT admin_modified FROM announcement_supply_targets WHERE announcement_id = ?",
                Boolean.class, id)).isTrue();
    }

    @Test
    void 공급대상_분류가_빠진_요청은_저장된_분류를_그대로_두고_빈_목록이어야_분류를_지운다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        jdbc.update("UPDATE announcement_supply_targets SET target_groups = '[\"YOUTH\"]'::jsonb WHERE announcement_id = ?", id);

        var omitted = request(id);
        ((ObjectNode) sheet(omitted).get("targets").get(0)).remove("groups");
        type(omitted, 0).put("name", "26A");
        var preview = preview(id, omitted);
        assertThat(preview.at("/after/targets/0/groups").toString()).isEqualTo("[\"YOUTH\"]");
        apply(id, omitted, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();
        assertThat(workspace(id).at("/sheet/targets/0/groups").toString()).isEqualTo("[\"YOUTH\"]");
        assertThat(jdbc.queryForObject("SELECT admin_modified FROM announcement_supply_targets WHERE announcement_id = ?",
                Boolean.class, id)).isFalse();

        // 이 칸만 쓰는 대상의 이름을 같은 ID로 고치면 새 대상이 되고, 분류가 빠졌으면 고치기 전 대상의 분류를 이어받는다.
        var renamed = request(id);
        var target = (ObjectNode) sheet(renamed).get("targets").get(0);
        target.remove("groups");
        target.put("label", "청년(고침)");
        assertThat(preview(id, renamed).at("/after/targets/0/groups").toString()).isEqualTo("[\"YOUTH\"]");

        var cleared = request(id);
        ((ObjectNode) sheet(cleared).get("targets").get(0)).putArray("groups");
        assertThat(preview(id, cleared).at("/after/targets/0/groups").toString()).isEqualTo("[]");
    }

    @Test
    void 공통_모집수는_두_칸을_멤버로_가진_묶음_하나로_저장하고_읽는다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        second(row);
        var request = request(id);
        var cells = sheet(request).get("cells");
        var quotas = sheet(request).withArray("quotas");
        quotas.removeAll();
        quotas.addObject().put("kind", "WINNER").put("count", 15).putArray("members")
                .add(cells.get(0).get("key").asText()).add(cells.get(1).get("key").asText());

        apply(id, request, preview(id, request)).andExpect(status().isOk());
        entities.flush(); entities.clear();

        var saved = workspace(id).get("sheet").get("quotas");
        assertThat(saved).singleElement().satisfies(quota -> {
            assertThat(quota.get("kind").asText()).isEqualTo("WINNER");
            assertThat(quota.get("count").asInt()).isEqualTo(15);
            assertThat(keys(quota.get("members"), null)).containsExactly(cells.get(0).get("key").asText(),
                    cells.get(1).get("key").asText());
        });
    }

    @Test
    void 작업대에서_고친_주택형만_관리자_수정으로_표시하고_요청에서_뺀_주택형은_칸과_함께_지운다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        var other = second(row);
        var request = request(id);
        type(request, 0).put("name", "26A");

        apply(id, request, preview(id, request)).andExpect(status().isOk());
        entities.flush(); entities.clear();

        var types = workspace(id).get("sheet").get("housingTypes");
        assertThat(types.get(0).get("adminModified").asBoolean()).isTrue();
        assertThat(types.get(1).get("key").asText()).isEqualTo("row:" + other.getId());
        assertThat(types.get(1).get("adminModified").asBoolean()).isFalse();

        var remove = request(id);
        removeType(remove, "row:" + other.getId());
        apply(id, remove, preview(id, remove)).andExpect(status().isOk());
        entities.flush(); entities.clear();

        assertThat(workspace(id).get("sheet").get("housingTypes")).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM supply_rows WHERE id = ?", Long.class, other.getId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM supply_row_targets WHERE supply_row_id = ?", Long.class,
                other.getId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM supply_rows WHERE id = ?", Long.class, row.getId())).isOne();
    }

    @Test
    void 관리자가_제외한_옛_공급행은_작업실에_보이지_않고_다음_저장에서_지운다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        var excluded = second(row);
        jdbc.update("UPDATE supply_rows SET admin_excluded = true WHERE id = ?", excluded.getId());
        entities.clear();
        assertThat(keys(workspace(id).get("sheet").get("housingTypes"))).containsExactly("row:" + row.getId());

        var request = request(id);
        type(request, 0).put("name", "26A");
        apply(id, request, preview(id, request)).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM supply_rows WHERE id = ?", Long.class, excluded.getId())).isZero();
    }

    @Test
    void 새_주택형을_만들어_연결하고_만든_주택형은_보호하지_않으며_큰_금액을_보존한다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        long originalTypeId = row.getHousingType().getId();
        var request = request(id);
        type(request, 0).putNull("housingTypeId").putObject("newHousingType").put("name", "30")
                .put("exclusiveArea", new BigDecimal("30.1200"));
        ((ObjectNode) sheet(request).get("leaseTerms").get(0)).put("rentalDeposit", "999999999999999999");
        long events = jdbc.queryForObject("SELECT count(*) FROM notification_outbox_events", Long.class);

        var preview = preview(id, request);
        assertThat(preview.at("/after/housingTypes/0/newHousingType/name").asText()).isEqualTo("30");
        apply(id, request, preview).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.workspace.sheet.leaseTerms[0].rentalDeposit").value("999999999999999999"));
        entities.flush(); entities.clear();

        var saved = entities.find(SupplyRow.class, row.getId()).getHousingType();
        assertThat(saved.getId()).isNotEqualTo(originalTypeId);
        assertThat(saved.getName()).isEqualTo("30");
        assertThat(saved.getExclusiveArea()).isEqualByComparingTo("30.12");
        // 보정으로 만든 주택형은 공고 값이라 보호하지 않는다. 다음 공고가 갱신한다.
        assertThat(saved.isNameAdminModified()).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_outbox_events", Long.class)).isEqualTo(events);
    }

    @Test
    void 지번을_모르는_단지의_주택형은_소재지_PNU를_비워_저장한다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        jdbc.update("UPDATE housing_complexes SET pnu = NULL WHERE id = ?", row.getAnnouncementComplex().soleComplex().getId());
        jdbc.update("UPDATE supply_rows SET supply_pnu = NULL WHERE id = ?", row.getId());
        entities.clear();
        var request = request(id);
        type(request, 0).put("supplyPnu", "").put("name", "26A");

        apply(id, request, preview(id, request)).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT supply_pnu IS NULL FROM supply_rows WHERE id = ?", Boolean.class,
                row.getId())).isTrue();
    }

    @Test
    void 공급_구분을_비워_보낸_새_주택형은_공고명으로_공급_구분을_정한다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        jdbc.update("UPDATE announcements SET name = '다산 행복주택 예비입주자 모집' WHERE id = ?", id);
        entities.clear();
        var request = request(id);
        // PDF 보정이 단지에 새로 더하는 주택형: 공급 구분·소재지 PNU를 관리자에게 묻지 않고 비워 보낸다.
        sheet(request).withArray("housingTypes").addObject().put("key", "new:26b").put("complexName",
                type(request, 0).get("complexName").asText()).put("name", "26B").putNull("category")
                .put("displayOrder", 1);

        apply(id, request, preview(id, request)).andExpect(status().isOk());

        assertThat(jdbc.queryForList("SELECT housing_type_name || ':' || supply_category FROM supply_rows"
                + " WHERE announcement_id = ? ORDER BY display_order", String.class, id))
                .containsExactly("26:NEW_SUPPLY", "26B:RESUPPLY");
    }

    @Test
    void 같은_작업_재전송은_새_주택형과_이력을_중복생성하지_않는다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        var request = request(id);
        // 아직 단지 주택형을 정하지 않은 새 주택형.
        sheet(request).withArray("housingTypes").addObject().put("key", "new:26b").put("complexName",
                type(request, 0).get("complexName").asText()).put("name", "26B").put("category", "NEW_SUPPLY")
                .put("displayOrder", 1);
        var preview = preview(id, request);

        apply(id, request, preview).andExpect(status().isOk()).andExpect(jsonPath("$.data.alreadyApplied").value(false));
        var again = apply(id, request, preview).andExpect(status().isOk()).andExpect(jsonPath("$.data.alreadyApplied").value(true));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM supply_rows WHERE announcement_id = ?", Long.class, id)).isEqualTo(2L);
        // 첫 적용은 공급 보정 이력 한 건만 남긴다. 재전송은 아무것도 더 쓰지 않는다.
        assertThat(jdbc.queryForList("SELECT resource_type || ':' || action FROM admin_data_changes ORDER BY id",
                String.class))
                .containsExactly("ANNOUNCEMENT:CORRECT_SUPPLY");
        again.andExpect(jsonPath("$.data.workspace.sheet.housingTypes.length()").value(2));
    }

    @Test
    void 바꾼_것이_없는_요청과_다른_단지의_주택형과_같은_신청형_두_줄은_거절하고_아무것도_저장하지_않는다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        var other = fixture();
        rejects(id, request(id), "변경한 공급정보가 없습니다");

        var foreign = request(id);
        type(foreign, 0).put("housingTypeId", other.getHousingType().getId()).put("name", "저장되면 안 됨");
        rejects(id, foreign, "선택한 단지에 속한 주택형");

        var duplicated = request(id);
        sheet(duplicated).withArray("housingTypes").add(type(duplicated, 0).deepCopy().putNull("id").put("key", "new:dup")
                .put("displayOrder", 1));
        rejects(id, duplicated, "한 단지에서 주택형(신청형)은 하나입니다");

        var dangling = request(id);
        sheet(dangling).withArray("housingTypes").removeAll();
        rejects(id, dangling, "칸이 가리키는 주택형이나 공급대상이 공급표에 없습니다");

        assertThat(jdbc.queryForObject("SELECT housing_type_name FROM supply_rows WHERE id = ?", String.class,
                row.getId())).isEqualTo("26");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM supply_rows WHERE announcement_id = ?", Long.class, id)).isOne();
    }

    /** 휴지통 주택형은 휴지통 오류로 고를 수 없고, 면적으로 주택형을 정할 때도 고르지 않는다. 새로 만들려 하면 복구하라고 거절한다. */
    @Test
    void 휴지통_주택형은_고르거나_면적으로_자동_연결하지_않는다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        var trashed = HousingTypeFixtures.createFromAnnouncement(row.getAnnouncementComplex().soleComplex(),
                UUID.randomUUID().toString(), "40", new BigDecimal("40.5000"), null, null);
        entities.persist(trashed);
        trashed.moveToTrash();
        entities.flush(); entities.clear();

        var chosen = request(id);
        type(chosen, 0).put("housingTypeId", trashed.getId());
        mvc.perform(post(root(id) + "/preview").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType("application/json").content(json.writeValueAsString(chosen)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADMIN_DATA_TRASHED"))
                .andExpect(jsonPath("$.message").value("40: 휴지통의 주택형입니다. 복구한 뒤 다시 시도해 주세요."));

        var byArea = request(id);
        sheet(byArea).withArray("housingTypes").add(type(byArea, 0).deepCopy().putNull("id").putNull("housingTypeId")
                .put("key", "new:40").put("name", "40").put("exclusiveArea", "40.5000").put("displayOrder", 1));
        rejects(id, byArea, "'40' 주택형이 휴지통에 있습니다. 단지 상세에서 복구한 뒤 연결하세요.");
    }

    @Test
    void 옛_공급행_모양의_요청과_서버가_정하는_필드는_받지_않는다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        var legacy = request(id);
        legacy.putArray("rows");
        rejects(id, legacy, "rows");

        var flagged = request(id);
        type(flagged, 0).put("adminModified", true);
        rejects(id, flagged, "adminModified");
    }

    @Test
    void 미리보기_후_연결후보가_바뀌면_적용을_거절한다() throws Exception {
        var row = fixture(); var other = fixture(); long id = row.getAnnouncement().getId(); var request = request(id);
        type(request, 0).put("housingComplexId", other.getAnnouncementComplex().soleComplex().getId())
                .put("housingTypeId", other.getHousingType().getId());
        var preview = preview(id, request);
        var otherType = other.getHousingType();
        ComplexHousingTypes.ofIncludingTrash(List.of(otherType))
                .revise(otherType, "바뀐 공통형명", new BigDecimal("29.1234"), null);
        entities.flush();

        apply(id, request, preview).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ADMIN_DATA_STALE"));
        assertThat(jdbc.queryForObject("SELECT housing_type_id FROM supply_rows WHERE id = ?", Long.class, row.getId()))
                .isEqualTo(row.getHousingType().getId());
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void 화면을_연_뒤_저장값이_바뀌면_409로_거절하고_어느_확인에서_막혔는지_로그에_남긴다(CapturedOutput output) throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId(); var request = request(id);
        type(request, 0).put("name", "26A");
        jdbc.update("UPDATE supply_rows SET housing_type_name = '다른 관리자 형명' WHERE id = ?", row.getId());
        entities.clear();

        mvc.perform(post(root(id) + "/preview").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(request)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ADMIN_DATA_STALE"));
        assertThat(output).contains("event=announcement.supply_correction.conflict_detected announcementId=" + id
                + " check=snapshot").contains("requestToken=" + request.get("snapshotToken").asText().substring(0, 12));
    }

    @Test
    void DB가_공급행을_돌려주는_순서가_달라도_작업실과_PDF보정_토큰은_같다() throws Exception {
        var first = fixture(); long id = first.getAnnouncement().getId();
        second(first);
        String supplyBefore = workspace(id).get("snapshotToken").asText(); String pdfBefore = jsonCorrectionToken(id);
        // 값은 그대로 두고 행의 저장 위치만 옮긴다. 정렬 없이 읽으면 두 공급행이 돌아오는 순서가 바뀐다.
        jdbc.update("UPDATE supply_rows SET display_order = display_order WHERE id = ?", first.getId());
        entities.clear();
        assertThat(workspace(id).get("snapshotToken").asText()).isEqualTo(supplyBefore);
        assertThat(jsonCorrectionToken(id)).isEqualTo(pdfBefore);
    }

    @Test
    void 보정쓰기에는_CSRF가_필요하다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        mvc.perform(post(root(id)).with(user("admin").roles("ADMIN"))
                .contentType("application/json").content("{}")).andExpect(status().isForbidden());
    }

    @Test
    void 확인한_일정이_참조하는_마지막_단지연결을_지울_수_없다() throws Exception {
        var row = fixture();
        entities.persist(AnnouncementApplicationSchedule.verified(row.getAnnouncement(), row.getAnnouncementComplex().soleComplex(), null,
                ApplicationScheduleState.CONFIRMED, null, LocalDate.of(2026, 10, 19), LocalDate.of(2026, 10, 20), null, null,
                "https://example.com/notice.pdf", 3));
        entities.flush();
        long id = row.getAnnouncement().getId(); var request = request(id);
        removeType(request, "row:" + row.getId());

        mvc.perform(post(root(id) + "/preview").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(request)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ADMIN_DATA_CONFLICT"))
                .andExpect(jsonPath("$.message").value(containsString("접수 일정이 있습니다")));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM supply_rows WHERE id = ?", Long.class, row.getId())).isOne();
    }

    @Test
    void 주택형_검토는_고른_항목만_변경을_감지하고_보류와_이력을_남긴다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        var review = reviewRequest(id, "row:" + row.getId(), "householdCount");
        record(id, review).andExpect(jsonPath("$.data.records[0].status").value("VERIFIED"))
                .andExpect(jsonPath("$.data.records[0].actor").value("reviewer"))
                .andExpect(jsonPath("$.data.records[0].checkedValues.householdCount").value(10));
        jdbc.update("UPDATE supply_rows SET supply_pnu = '1114010100100020000' WHERE id = ?", row.getId());
        reviews(id).andExpect(jsonPath("$.data.records[0].status").value("VERIFIED"));
        jdbc.update("UPDATE supply_quotas SET household_count = 12 WHERE announcement_id = ?", id);
        reviews(id).andExpect(jsonPath("$.data.records[0].status").value("STALE"))
                .andExpect(jsonPath("$.data.records[0].currentValues.householdCount").value(12));
        entities.clear();
        review.put("snapshotToken", workspace(id).get("snapshotToken").asText()).put("outcome", "ON_HOLD");
        record(id, review).andExpect(jsonPath("$.data.records[0].status").value("ON_HOLD"))
                .andExpect(jsonPath("$.data.records[1].latest").value(false));
    }

    @Test
    void 칸_검토는_공급대상과_모집수와_임대조건_값을_검토한다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        var cell = workspace(id).at("/sheet/cells/0");
        var review = reviewRequest(id, cell.get("key").asText(), "label");
        review.withArray("fields").add("winnerCount").add("monthlyRent");
        record(id, review).andExpect(jsonPath("$.data.records[0].status").value("VERIFIED"))
                .andExpect(jsonPath("$.data.records[0].checkedValues.label").value("일반"))
                .andExpect(jsonPath("$.data.records[0].checkedValues.winnerCount").value(10));
        jdbc.update("UPDATE lease_terms SET monthly_rent = 210000 WHERE announcement_id = ?", id);
        reviews(id).andExpect(jsonPath("$.data.records[0].status").value("STALE"));
    }

    @Test
    void 검토에_고른_원천_항목의_변경과_소실만_재검토로_판정한다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        String sourceId = row.getAnnouncement().getSourceAnnouncementIdentifier();
        var collectionId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO source_collection_records(id, version, source, started_at, finished_at, status, stored_row_count)
                VALUES (?, 0, 'MYHOME_ANNOUNCEMENT', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 'SUCCESS', 1)
                """, collectionId);
        jdbc.update("INSERT INTO myhome_announcement_source_bundles(version, pblanc_id, last_collection_record_id) VALUES (0, ?, ?)", sourceId, collectionId);
        jdbc.update("""
                INSERT INTO myhome_announcement_source_rows(source_id, collection_record_id, source_order,
                  pblanc_id, house_sn, pblanc_nm, sum_suply_co, active, consecutive_miss_count)
                SELECT id, ?, 0, pblanc_id, 1, '원문 공고명', 10, true, 0
                FROM myhome_announcement_source_bundles WHERE pblanc_id = ?
                """, collectionId, sourceId);
        String sourceKey = comparisons.detail(QualityResource.ANNOUNCEMENT, id, "basic").sources().getFirst().sourceKey();
        var review = reviewRequest(id, "row:" + row.getId(), "householdCount");
        var source = review.withArray("sources").addObject().put("category", "MYHOME_ANNOUNCEMENT").put("sourceKey", sourceKey);
        // 수집이 원천 행에 함께 담는 관리 열(collected_at)은 원천 값이 아니라 확인 항목으로 고를 수 없다.
        source.putArray("fields").add("collected_at");
        mvc.perform(post(root(id) + "/reviews").with(user("reviewer").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(review)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("수집 메타정보를 제외한 실제 원천 항목을 선택하세요."));
        source.putArray("fields").add("sum_suply_co");
        record(id, review).andExpect(jsonPath("$.data.records[0].status").value("VERIFIED"));
        jdbc.update("UPDATE myhome_announcement_source_rows SET pblanc_nm = '범위 밖 이름', collected_at = CURRENT_TIMESTAMP WHERE pblanc_id = ?", sourceId);
        reviews(id).andExpect(jsonPath("$.data.records[0].status").value("VERIFIED"));
        jdbc.update("UPDATE myhome_announcement_source_rows SET sum_suply_co = 12 WHERE pblanc_id = ?", sourceId);
        reviews(id).andExpect(jsonPath("$.data.records[0].status").value("STALE"));
        jdbc.update("DELETE FROM myhome_announcement_source_rows WHERE pblanc_id = ?", sourceId);
        reviews(id).andExpect(jsonPath("$.data.records[0].status").value("STALE"));
    }

    @Test
    void 수집_정제가_실행_중이면_공급_검토_기록을_INGEST_ALREADY_RUNNING_충돌로_거부하고_저장하지_않는다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        var review = reviewRequest(id, "row:" + row.getId(), "householdCount");
        doThrow(new WriteOwnershipUnavailableException("다른 데이터 수집·정제 작업이 이미 실행 중입니다.")).when(ownership).acquire();

        mvc.perform(post(root(id) + "/reviews").with(user("reviewer").roles("ADMIN")).with(csrf())
                        .contentType("application/json").content(json.writeValueAsString(review)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INGEST_ALREADY_RUNNING"));

        reviews(id).andExpect(jsonPath("$.data.records").isEmpty());
    }

    @Test
    void 검토_기록도_권한과_CSRF_대상_버전_항목을_검증한다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        var review = reviewRequest(id, "row:" + row.getId(), "householdCount");
        mvc.perform(post(root(id) + "/reviews").with(user("admin").roles("ADMIN"))
                .contentType("application/json").content(json.writeValueAsString(review))).andExpect(status().isForbidden());
        review.put("snapshotToken", "old");
        mvc.perform(post(root(id) + "/reviews").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(review))).andExpect(status().isConflict());
        review.put("snapshotToken", workspace(id).get("snapshotToken").asText());
        review.putArray("fields").add("unknown");
        mvc.perform(post(root(id) + "/reviews").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(review))).andExpect(status().isBadRequest());
        // 옛 공급대상 key(target:{id})는 검토 대상이 아니다.
        var cell = workspace(id).at("/sheet/cells/0");
        var legacy = reviewRequest(id, cell.get("target").asText(), "label");
        mvc.perform(post(root(id) + "/reviews").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(legacy))).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_supply_reviews", Long.class)).isZero();
    }

    @Test
    void 공급행이_연결된_주택형은_공고별_면적을_보호해도_공통_면적을_바꿀_수_없고_이름은_바꿀_수_있다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        String path = "/api/admin/housing-complexes/" + row.getAnnouncementComplex().soleComplex().getId()
                + "/housing-types/" + row.getHousingType().getId();
        var update = json.createObjectNode().put("version", row.getAnnouncementComplex().soleComplex().getVersion())
                .put("name", "26 공통").put("exclusiveArea", 27).put("impactToken", impactToken(path));
        mvc.perform(MockMvcRequestBuilders.put(path)
                .with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(update))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("전용면적을 바꿀 수 없습니다")));
        // 공고가 면적을 따로 정해도(공고별 면적) 공통 주택형 면적은 바꿀 수 없다.
        var correction = request(id);
        type(correction, 0).put("exclusiveArea", new BigDecimal("26.5195"));
        apply(id, correction, preview(id, correction)).andExpect(status().isOk());
        update.put("impactToken", impactToken(path));
        mvc.perform(MockMvcRequestBuilders.put(path)
                .with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(update))).andExpect(status().isConflict());
        update.put("exclusiveArea", row.getHousingType().getExclusiveArea());
        mvc.perform(MockMvcRequestBuilders.put(path)
                .with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(update))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT name FROM housing_types WHERE id = ?", String.class,
                row.getHousingType().getId())).isEqualTo("26 공통");
        assertThat(jdbc.queryForObject("SELECT exclusive_area FROM housing_types WHERE id = ?", BigDecimal.class,
                row.getHousingType().getId())).isEqualByComparingTo(row.getHousingType().getExclusiveArea());
    }

    @Test
    void 공급행이_가리키는_주택형은_전용면적을_바꿀_수_없다() throws Exception {
        var row = fixture();
        String path = "/api/admin/housing-complexes/" + row.getAnnouncementComplex().soleComplex().getId()
                + "/housing-types/" + row.getHousingType().getId();
        var update = json.createObjectNode().put("version", row.getAnnouncementComplex().soleComplex().getVersion())
                .put("name", "26").put("exclusiveArea", 27).put("impactToken", impactToken(path));
        mvc.perform(MockMvcRequestBuilders.put(path)
                .with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(update))).andExpect(status().isConflict());
    }

    @Test
    void 확정_전_공고의_작업실은_공급표가_비어_있고_준비_단지를_참고로_보인다() throws Exception {
        long id = unconfirmedAnnouncement();

        var workspace = workspace(id);

        assertThat(workspace.get("supplyConfirmed").asBoolean()).isFalse();
        assertThat(workspace.at("/sheet/housingTypes")).isEmpty();
        // 준비 단지는 참고용으로만 보이고 정본 공고 단지는 아직 없다.
        assertThat(workspace.at("/announcementComplexes")).isEmpty();
        assertThat(workspace.at("/agencyComplexes")).singleElement().satisfies(agency -> {
            assertThat(agency.get("linkMethod").asText()).isEqualTo("AUTO");
            assertThat(agency.get("presentInSource").asBoolean()).isTrue();
        });
    }

    @Test
    void 공고_단지의_모든_주택형을_단지_없이_저장하면_그_공고_단지의_단지_연결을_푼다() throws Exception {
        var row = fixture(); long id = row.getAnnouncement().getId();
        long announcementComplexId = row.getAnnouncementComplex().getId();
        var request = request(id);
        type(request, 0).putNull("housingComplexId").putNull("housingTypeId");

        apply(id, request, preview(id, request)).andExpect(status().isOk());
        entities.flush(); entities.clear();

        assertThat(jdbc.queryForMap("SELECT housing_complex_id, link_method FROM announcement_complexes WHERE id = ?",
                announcementComplexId)).containsEntry("housing_complex_id", null).containsEntry("link_method", "ADMIN");
        assertThat(jdbc.queryForList("SELECT action FROM admin_data_changes WHERE resource_type = 'ANNOUNCEMENT_COMPLEX'"
                + " AND resource_id = ?", String.class, announcementComplexId)).containsExactly("UNLINK_BY_ADMIN");
    }

    private String impactToken(String path) throws Exception {
        return json.readTree(mvc.perform(get(path + "/impact").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.rows[0].supplyRowId").isNumber())
                .andReturn().getResponse().getContentAsString()).get("data").get("token").asText();
    }

    private SupplyRow fixture() {
        var fixtures = new NotificationFixtures(entities, jdbc);
        var announcement = fixtures.announcement(); var complex = fixtures.complex("11140", "1114010100");
        var type = HousingTypeFixtures.createFromAnnouncement(complex, UUID.randomUUID().toString(), "26", new BigDecimal("26.4673"), null, null);
        entities.persist(type);
        var row = SupplyRowSeed.create(entities, announcement, complex, type, 0, complex.getName(),
                "26", "1114010100100010000", null, SupplyCategory.NEW_SUPPLY);
        entities.persist(row);
        new SupplySheetSeed(entities).target(row, "일반", "공고문 확인", 10, null, new BigDecimal("100000000"),
                new BigDecimal("200000"), null, 0);
        entities.flush();
        return row;
    }

    /** 같은 공고·단지의 둘째 주택형(36). */
    private SupplyRow second(SupplyRow first) {
        var type = HousingTypeFixtures.createFromAnnouncement(first.getAnnouncementComplex().soleComplex(), UUID.randomUUID().toString(), "36",
                new BigDecimal("36.9100"), null, null);
        entities.persist(type);
        var row = SupplyRowSeed.create(entities, first.getAnnouncement(), first.getAnnouncementComplex().soleComplex(), type, 1,
                first.getAnnouncementComplex().getSourceComplexName(), "36", "1114010100100010000", null, SupplyCategory.NEW_SUPPLY);
        entities.persist(row);
        new SupplySheetSeed(entities).target(row, "일반", "공고문 확인", 5, null, new BigDecimal("150000000"),
                new BigDecimal("250000"), null, 0);
        entities.flush(); entities.clear();
        return row;
    }

    private JsonNode workspace(long id) throws Exception {
        return json.readTree(mvc.perform(get(root(id)).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("data");
    }

    /** 작업실 공급표를 그대로 보내는 요청. 테스트가 필요한 곳만 고친다. */
    private ObjectNode request(long id) throws Exception {
        var workspace = workspace(id);
        var request = json.createObjectNode();
        request.put("operationId", UUID.randomUUID().toString());
        request.put("snapshotToken", workspace.get("snapshotToken").asText());
        request.put("reason", "공식 공고문과 공급 범위를 대조함");
        request.put("sourceUrl", "https://example.com/notice.pdf"); request.put("sourcePage", "3");
        request.set("sheet", SupplySheetInputs.json(workspace.get("sheet")));
        return request;
    }

    private static ObjectNode sheet(ObjectNode request) {
        return (ObjectNode) request.get("sheet");
    }

    private static ObjectNode type(ObjectNode request, int index) {
        return (ObjectNode) sheet(request).get("housingTypes").get(index);
    }

    /** 주택형과 그 칸, 그 칸만 가진 수량 묶음·임대조건을 요청에서 뺀다. */
    private static void removeType(ObjectNode request, String key) {
        var sheet = sheet(request);
        List<String> cells = new ArrayList<>();
        sheet.get("cells").forEach(cell -> { if (cell.get("housingType").asText().equals(key)) { cells.add(cell.get("key").asText()); } });
        removeIf(sheet.withArray("housingTypes"), node -> node.get("key").asText().equals(key));
        removeIf(sheet.withArray("cells"), node -> cells.contains(node.get("key").asText()));
        for (var name : List.of("quotas", "leaseTerms")) {
            removeIf(sheet.withArray(name), node -> cells.containsAll(keys(node.get("members"), null)));
        }
    }

    private static void removeIf(ArrayNode array, Predicate<JsonNode> remove) {
        for (int index = array.size() - 1; index >= 0; index--) {
            if (remove.test(array.get(index))) { array.remove(index); }
        }
    }

    private static List<String> keys(JsonNode items) {
        return keys(items, "key");
    }

    private static List<String> keys(JsonNode items, String field) {
        List<String> result = new ArrayList<>();
        items.forEach(item -> result.add(field == null ? item.asText() : item.get(field).asText()));
        return result;
    }

    private JsonNode preview(long id, ObjectNode request) throws Exception {
        return json.readTree(mvc.perform(post(root(id) + "/preview").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(request)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("data");
    }

    private void rejects(long id, ObjectNode request, String message) throws Exception {
        mvc.perform(post(root(id) + "/preview").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType("application/json").content(json.writeValueAsString(request)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(containsString(message)));
    }

    private ResultActions apply(long id, ObjectNode request, JsonNode preview) throws Exception {
        var body = json.createObjectNode().set("correction", request);
        body.put("confirmationToken", preview.get("confirmationToken").asText());
        return mvc.perform(post(root(id)).with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(body)));
    }

    /** 화면처럼 원천 근거 없이(sources: []) 보내는 검토 기록 요청. */
    private ObjectNode reviewRequest(long id, String target, String field) throws Exception {
        var request = json.createObjectNode().put("target", target).put("outcome", "VERIFIED")
                .put("snapshotToken", workspace(id).get("snapshotToken").asText())
                .put("note", "공식 원문의 동일 범위를 확인함").put("sourceUrl", "https://example.com/notice.pdf");
        request.putArray("fields").add(field); request.putArray("sources");
        return request;
    }

    private ResultActions record(long id, ObjectNode review) throws Exception {
        return mvc.perform(post(root(id) + "/reviews").with(user("reviewer").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(review))).andExpect(status().isOk());
    }

    @Test
    void 단지_찾기는_PDF_개요_주소와_도로명_건물번호와_공급유형이_같은_휴지통_밖_단지를_후보로_주고_동_단위_주소로는_찾지_않는다() throws Exception {
        long id = new NotificationFixtures(entities, jdbc).announcement().getId(); // 국민임대 공고
        String road = "검증" + UUID.randomUUID().toString().replaceAll("[^0-9]", "").substring(0, 8) + "로";
        var same = complexAt("같은 곳 국민임대", "서울특별시 중구 " + road + " 7", "NATIONAL_RENTAL");
        var modified = complexAt("관리자가 고친 단지", "서울 중구 " + road + " 7", "NATIONAL_RENTAL");
        complexAt("같은 곳 행복주택", "서울특별시 중구 " + road + " 7", "HAPPY_HOUSING");
        complexAt("옆 건물", "서울특별시 중구 " + road + " 9", "NATIONAL_RENTAL");
        var trashed = complexAt("휴지통 단지", "서울특별시 중구 " + road + " 7", "NATIONAL_RENTAL");
        jdbc.update("UPDATE housing_complexes SET admin_modified = true WHERE id = ?", modified);
        jdbc.update("UPDATE housing_complexes SET admin_deleted = true WHERE id = ?", trashed);
        entities.clear();

        // 같은 곳 단지가 둘이고 이름으로도 하나를 고를 수 없으면 관리자가 고른다.
        resolution(id, null, "서울 중구 " + road + " 7(태평로1가)")
                .andExpect(jsonPath("$.data.complexes[0].outcome").value("CHOOSE"))
                .andExpect(jsonPath("$.data.complexes[0].housingComplexId").doesNotExist())
                .andExpect(jsonPath("$.data.complexes[0].candidates.length()").value(2))
                .andExpect(jsonPath("$.data.complexes[0].candidates[0].housingComplexId").value(same))
                .andExpect(jsonPath("$.data.complexes[0].candidates[0].renamable").value(true))
                .andExpect(jsonPath("$.data.complexes[0].candidates[0].supplyType").value("NATIONAL_RENTAL"))
                .andExpect(jsonPath("$.data.complexes[0].candidates[0].totalHouseholdCount").value(10))
                .andExpect(jsonPath("$.data.complexes[0].candidates[1].housingComplexId").value(modified))
                .andExpect(jsonPath("$.data.complexes[0].candidates[1].renamable").value(false));
        // 화면이 정한 공급유형이 저장된 공고 값보다 먼저다. 후보가 하나면 정해진다.
        resolution(id, "HAPPY_HOUSING", "서울특별시 중구 " + road + " 7")
                .andExpect(jsonPath("$.data.complexes[0].outcome").value("LINKED"))
                .andExpect(jsonPath("$.data.complexes[0].housingComplexName").value("같은 곳 행복주택"))
                .andExpect(jsonPath("$.data.complexes[0].candidates.length()").value(1));
        // 동 단위 주소로는 한 곳을 정할 수 없어 찾지 않으므로, 새 단지라고 하지 않고 이름으로 찾게 한다.
        resolution(id, null, "서울특별시 중구 태평로1가")
                .andExpect(jsonPath("$.data.complexes[0].outcome").value("CHOOSE"))
                .andExpect(jsonPath("$.data.complexes[0].reason").value(startsWith("단지 주소로 찾아보지 못했습니다")))
                .andExpect(jsonPath("$.data.complexes[0].candidates.length()").value(0));
        // 도로명 건물번호로 찾아봤는데 같은 곳 단지가 없으면 새 단지가 필요하다.
        resolution(id, null, "서울특별시 중구 " + road + " 11")
                .andExpect(jsonPath("$.data.complexes[0].outcome").value("NEW"))
                .andExpect(jsonPath("$.data.complexes[0].candidates.length()").value(0));
    }

    @Test
    void 재개발임대_공고의_단지는_같은_곳의_50년_공공임대_단지로_찾고_다른_유형은_후보로_주지_않는다() throws Exception {
        long id = new NotificationFixtures(entities, jdbc).announcement().getId();
        String road = "검증" + UUID.randomUUID().toString().replaceAll("[^0-9]", "").substring(0, 8) + "로";
        var fiftyYears = complexAt("답십리동아(답십리8)", "서울특별시 중구 " + road + " 7", "PUBLIC_RENTAL_50Y");
        complexAt("답십리동아 장기전세", "서울특별시 중구 " + road + " 7", "LONG_TERM_JEONSE");
        entities.clear();

        resolution(id, "REDEVELOPMENT_RENTAL", "서울특별시 중구 " + road + " 7")
                .andExpect(jsonPath("$.data.complexes[0].outcome").value("LINKED"))
                .andExpect(jsonPath("$.data.complexes[0].housingComplexId").value(fiftyYears))
                .andExpect(jsonPath("$.data.complexes[0].candidates.length()").value(1));
        // 거꾸로는 아니다. 50년 공공임대 공고가 재개발임대로 등록한 단지를 모집하지는 않는다.
        String other = "서울특별시 중구 " + road + " 9";
        complexAt("재개발임대로 등록한 단지", other, "REDEVELOPMENT_RENTAL");
        entities.clear();
        resolution(id, "PUBLIC_RENTAL_50Y", other).andExpect(jsonPath("$.data.complexes[0].candidates.length()").value(0));
    }

    @Test
    void 공고문에_단지_주소가_없으면_이름과_유형이_같은_단지를_후보로만_주고_저절로_잇지_않는다() throws Exception {
        long id = new NotificationFixtures(entities, jdbc).announcement().getId();
        String mark = UUID.randomUUID().toString().substring(0, 8);
        var named = complexAt("답십리 동아" + mark, "서울특별시 중구 검증로 7", "PUBLIC_RENTAL_50Y");
        complexAt("답십리동아" + mark, "서울특별시 중구 검증로 9", "LONG_TERM_JEONSE");
        entities.clear();

        // 공급표 이름의 띄어쓰기와 각주 별표는 비교에서 뺀다.
        resolution(id, "REDEVELOPMENT_RENTAL", null, "답십리동아" + mark + "*")
                .andExpect(jsonPath("$.data.complexes[0].outcome").value("CHOOSE"))
                .andExpect(jsonPath("$.data.complexes[0].housingComplexId").doesNotExist())
                .andExpect(jsonPath("$.data.complexes[0].candidates.length()").value(1))
                .andExpect(jsonPath("$.data.complexes[0].candidates[0].housingComplexId").value(named));
        // 이름이 조금이라도 다르면 후보가 없다.
        resolution(id, "REDEVELOPMENT_RENTAL", null, "답십리동아 2차" + mark)
                .andExpect(jsonPath("$.data.complexes[0].candidates.length()").value(0));
        // 주소로 찾아봤는데 그곳에 단지가 없으면 이름이 같아도 다른 곳이므로 새 단지다.
        resolution(id, "REDEVELOPMENT_RENTAL", "서울특별시 중구 검증로 99999", "답십리동아" + mark)
                .andExpect(jsonPath("$.data.complexes[0].outcome").value("NEW"));
    }

    @Test
    void 단지_찾기는_도로명과_번길_사이를_띄어_쓴_저장_주소와_붙여_쓴_공고문_주소를_같은_곳으로_찾는다() throws Exception {
        long id = new NotificationFixtures(entities, jdbc).announcement().getId(); // 국민임대 공고
        String road = "검증" + UUID.randomUUID().toString().replaceAll("[^0-9]", "").substring(0, 8) + "로";
        var spaced = complexAt("띄어 쓴 단지", "서울특별시 중구 " + road + " 145번길 38", "NATIONAL_RENTAL");
        complexAt("옆 건물 단지", "서울특별시 중구 " + road + " 145번길 36", "NATIONAL_RENTAL");
        entities.clear();

        resolution(id, null, "서울 중구 " + road + "145번길 38")
                .andExpect(jsonPath("$.data.complexes[0].outcome").value("LINKED"))
                .andExpect(jsonPath("$.data.complexes[0].housingComplexId").value(spaced));
    }

    @Test
    void 단지_찾기_요청은_PDF_단지마다_이름_주소_짝_준비_단지와_공급표에_없는_개요를_응답한다() throws Exception {
        var announcement = new NotificationFixtures(entities, jdbc).announcement();
        long id = announcement.getId();
        String road = "검증" + UUID.randomUUID().toString().replaceAll("[^0-9]", "").substring(0, 8) + "로";
        var registered = complexAt("등록 단지", "서울특별시 중구 " + road + " 7", "NATIONAL_RENTAL");
        var agency = AgencyComplex.observe(announcement, "기관 단지명", "서울특별시 중구 " + road + " 7", null);
        entities.persist(agency);
        agency.linkBySource(entities.find(HousingComplex.class, registered),
                ComplexLinkMethod.AUTO, "refiner", Instant.now());
        entities.flush();
        entities.clear();
        var request = json.createObjectNode();
        var overviews = request.putArray("overviews");
        overviews.addObject().put("name", "공고문 단지").put("address", "서울 중구 " + road + " 7").put("totalHouseholdCount", 120);
        overviews.addObject().put("name", "공급표에 없는 단지").put("address", "서울 중구 다른" + road + " 1");
        overviews.addObject().put("name", "주소 없는 단지");
        request.putArray("sheetComplexNames").add("공고문 단지").add("공고문 단지").add("");

        mvc.perform(post(root(id) + "/complex-resolutions").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType("application/json").content(json.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.complexes.length()").value(2))
                .andExpect(jsonPath("$.data.complexes[0].sheetName").value("공고문 단지"))
                .andExpect(jsonPath("$.data.complexes[0].name").value("공고문 단지"))
                .andExpect(jsonPath("$.data.complexes[0].address").value("서울 중구 " + road + " 7"))
                .andExpect(jsonPath("$.data.complexes[0].totalHouseholdCount").value(120))
                .andExpect(jsonPath("$.data.complexes[0].agencyComplex.id").value(agency.getId()))
                .andExpect(jsonPath("$.data.complexes[0].agencyComplex.name").value("기관 단지명"))
                .andExpect(jsonPath("$.data.complexes[0].agencyComplex.housingComplexId").value(registered))
                .andExpect(jsonPath("$.data.complexes[0].agencyComplex.housingComplexName").value("등록 단지"))
                .andExpect(jsonPath("$.data.complexes[0].outcome").value("LINKED"))
                .andExpect(jsonPath("$.data.complexes[0].housingComplexId").value(registered))
                .andExpect(jsonPath("$.data.complexes[0].reason").doesNotExist())
                .andExpect(jsonPath("$.data.complexes[1].sheetName").value(""))
                .andExpect(jsonPath("$.data.complexes[1].name").doesNotExist())
                .andExpect(jsonPath("$.data.complexes[1].agencyComplex").doesNotExist())
                // 찾을 주소가 없으니 새 단지라고 하지 않고 이름으로 찾게 한다.
                .andExpect(jsonPath("$.data.complexes[1].outcome").value("CHOOSE"))
                .andExpect(jsonPath("$.data.complexes[1].candidates").isEmpty())
                .andExpect(jsonPath("$.data.missingFromSheet.length()").value(1))
                .andExpect(jsonPath("$.data.missingFromSheet[0]").value("공급표에 없는 단지"));
        for (String bad : List.of("{\"overviews\":[],\"sheetComplexNames\":[],\"rentalType\":\"없는유형\"}",
                "{\"overviews\":[],\"sheetComplexNames\":[],\"unknown\":1}", "{\"overviews\":[]}")) {
            mvc.perform(post(root(id) + "/complex-resolutions").with(user("admin").roles("ADMIN")).with(csrf())
                    .contentType("application/json").content(bad)).andExpect(status().isBadRequest());
        }
        mvc.perform(post(root(id) + "/complex-resolutions").with(user("admin").roles("ADMIN"))
                .contentType("application/json").content("{\"overviews\":[],\"sheetComplexNames\":[]}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void 지번_주소는_주소_검색이_같은_번지의_필지_하나를_찾을_때만_그_필지와_도로명주소로_같은_주소_단지를_찾는다() throws Exception {
        // 학익 SK VIEW 공고문은 건설위치를 지번(학익동 757)으로만 적고, 등록된 단지는 도로명주소(매소홀로 385)로 저장돼 있다.
        long id = new NotificationFixtures(entities, jdbc).announcement().getId(); // 국민임대 공고
        String road = "검증" + UUID.randomUUID().toString().replaceAll("[^0-9]", "").substring(0, 8) + "로";
        String parcel = "1114010100107570000";
        var byRoad = complexAt("도로명으로 저장한 단지", "서울특별시 중구 " + road + " 385", "NATIONAL_RENTAL");
        var byParcel = complexAt("필지만 같은 단지", "서울특별시 중구 다른" + road + " 1", "NATIONAL_RENTAL", parcel);
        complexAt("같은 필지 행복주택", "서울특별시 중구 " + road + " 385", "HAPPY_HOUSING", parcel);
        entities.clear();
        var exact = new JusoAddress("서울특별시 중구 " + road + " 385",
                "서울특별시 중구 태평로1가 757", "1114010100", "111403100001", false, 385, 0, false, 757, 0);
        var nextLot = new JusoAddress("서울특별시 중구 " + road + " 387",
                "서울특별시 중구 태평로1가 757-1", "1114010100", "111403100001", false, 387, 0, false, 757, 1);
        doReturn(List.of(nextLot, exact)).when(juso).search("서울특별시 중구 태평로1가 757", 5);

        resolution(id, null, "서울특별시 중구 태평로1가 757")
                .andExpect(jsonPath("$.data.complexes[0].candidates.length()").value(2))
                .andExpect(jsonPath("$.data.complexes[0].candidates[0].housingComplexId").value(byRoad))
                .andExpect(jsonPath("$.data.complexes[0].candidates[1].housingComplexId").value(byParcel));

        // 필지 하나를 찾았는데 그곳에 등록된 단지가 없으면 새 단지가 필요하다.
        var emptyParcel = new JusoAddress("서울특별시 중구 빈" + road + " 3",
                "서울특별시 중구 태평로1가 763", "1114010100", "111403100002", false, 3, 0, false, 763, 0);
        doReturn(List.of(emptyParcel)).when(juso).search("서울특별시 중구 태평로1가 763", 5);
        resolution(id, null, "서울특별시 중구 태평로1가 763")
                .andExpect(jsonPath("$.data.complexes[0].outcome").value("NEW"));
        // 적은 번지와 같은 필지가 없으면(757-1만 나옴) 찾지 않는다. 번지 없는 동 단위 주소는 검색하지 않는다.
        // 한 곳을 정해 찾아보지 못했으니 새 단지라고 하지 않고 이름으로 찾게 한다(아래 모든 경우가 같다).
        doReturn(List.of(nextLot)).when(juso).search("서울특별시 중구 태평로1가 758", 5);
        resolution(id, null, "서울특별시 중구 태평로1가 758")
                .andExpect(jsonPath("$.data.complexes[0].candidates.length()").value(0))
                .andExpect(jsonPath("$.data.complexes[0].outcome").value("CHOOSE"));
        // 주소 검색을 쓸 수 없으면 찾지 않고 관리자가 고르게 둔다.
        doThrow(
                new AddressLookupException("주소 검색을 사용할 수 없습니다.", true)).when(juso).search("서울특별시 중구 태평로1가 759", 5);
        resolution(id, null, "서울특별시 중구 태평로1가 759")
                .andExpect(jsonPath("$.data.complexes[0].candidates.length()").value(0))
                .andExpect(jsonPath("$.data.complexes[0].outcome").value("CHOOSE"))
                .andExpect(jsonPath("$.data.complexes[0].reason").value(startsWith("단지 주소로 찾아보지 못했습니다")));
        // 같은 번지가 다른 동에도 있거나(필지 둘), 산 번지만 나오거나, 다른 동의 번지만 나오면 어느 곳인지 몰라 찾지 않는다.
        var otherDong = new JusoAddress("서울특별시 중구 " + road + " 9",
                "서울특별시 중구 태평로2가 760", "1114010200", "111403100001", false, 9, 0, false, 760, 0);
        var mountain = new JusoAddress("서울특별시 중구 " + road + " 385",
                "서울특별시 중구 태평로1가 산 760", "1114010100", "111403100001", false, 385, 0, true, 760, 0);
        var sameLotOtherDong = new JusoAddress("서울특별시 중구 " + road + " 385",
                "서울특별시 중구 태평로1가 761", "1114010100", "111403100001", false, 385, 0, false, 761, 0);
        var sameLotOtherDong2 = new JusoAddress("서울특별시 중구 " + road + " 1",
                "서울특별시 중구 태평로1가 761", "1114010300", "111403100001", false, 1, 0, false, 761, 0);
        doReturn(List.of(otherDong, mountain)).when(juso).search("서울특별시 중구 태평로1가 760", 5);
        doReturn(List.of(sameLotOtherDong, sameLotOtherDong2)).when(juso).search("서울특별시 중구 태평로1가 761", 5);
        // 점검 중 응답처럼 클라이언트가 감싸지 않는 실패도 찾지 않음으로 끝난다.
        doThrow(new RestClientException("응답 형식 오류")).when(juso).search("서울특별시 중구 태평로1가 762", 5);
        for (String address : List.of("서울특별시 중구 태평로1가 760", "서울특별시 중구 태평로1가 761", "서울특별시 중구 태평로1가 762",
                "서울특별시 중구 태평로1가")) {
            resolution(id, null, address).andExpect(jsonPath("$.data.complexes[0].candidates.length()").value(0))
                    .andExpect(jsonPath("$.data.complexes[0].outcome").value("CHOOSE"));
        }
        // 번지가 없거나(동 단위), 시도가 없거나, 블록 표기거나, 번지로 맞을 수 없는 숫자면 검색하지 않는다.
        for (String address : List.of("중구 태평로1가 757", "서울특별시 중구 태평로1가 3 블록", "서울특별시 중구 태평로1가 12345678901")) {
            resolution(id, null, address).andExpect(jsonPath("$.data.complexes[0].candidates.length()").value(0))
                    .andExpect(jsonPath("$.data.complexes[0].outcome").value("CHOOSE"));
        }
        verify(juso, times(7)).search(anyString(),
                anyInt());
    }

    /** 공고문 개요 하나(주소만 있음)의 단지 찾기. rentalType이 null이면 저장된 공고 값이다. */
    private ResultActions resolution(long id, String rentalType, String address) throws Exception {
        return resolution(id, rentalType, address, "단지");
    }

    private ResultActions resolution(long id, String rentalType, String address, String name) throws Exception {
        var request = json.createObjectNode();
        if (rentalType != null) { request.put("rentalType", rentalType); }
        request.putArray("overviews").addObject().put("name", name).put("address", address);
        request.putArray("sheetComplexNames").add(name);
        return mvc.perform(post(root(id) + "/complex-resolutions").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(request))).andExpect(status().isOk());
    }

    private long complexAt(String name, String roadAddress, String supplyType) {
        return complexAt(name, roadAddress, supplyType, null);
    }

    private long complexAt(String name, String roadAddress, String supplyType, String pnu) {
        var complex = HousingComplex.create(name, UUID.randomUUID().toString(),
                RentalType.fromStoredValue(supplyType), Address.create(roadAddress, pnu, "1114010100", "11",
                        "11140", new BigDecimal("37.5"), new BigDecimal("126.9")),
                10, AgencyCode.LH, LocalDate.of(2020, 1, 1), "INDIVIDUAL", "APARTMENT", "STAIR", true, 10, null, 0);
        entities.persist(complex);
        entities.flush();
        return complex.getId();
    }

    private ResultActions reviews(long id) throws Exception {
        return mvc.perform(get(root(id) + "/reviews").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
    }

    private String jsonCorrectionToken(long id) throws Exception {
        return json.readTree(mvc.perform(get("/api/admin/announcements/" + id + "/json-corrections")
                .with(user("admin").roles("ADMIN"))).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString()).get("data").get("snapshotToken").asText();
    }

    private String root(long id) { return "/api/admin/announcements/" + id + "/supply-corrections"; }

    private boolean supplyConfirmed(long id) {
        return jdbc.queryForObject("SELECT supply_confirmed_at IS NOT NULL FROM announcements WHERE id = ?",
                Boolean.class, id);
    }

    /** 정본이 없는 공고와 단지에 이어진 준비 단지 하나. */
    private long unconfirmedAnnouncement() {
        var fixtures = new NotificationFixtures(entities, jdbc);
        var announcement = fixtures.announcement(); var complex = fixtures.complex("11140", "1114010100");
        var agencyComplex = AgencyComplex.observe(announcement, complex.getName(), null, null);
        entities.persist(agencyComplex);
        agencyComplex.linkBySource(complex, ComplexLinkMethod.AUTO, "refiner", Instant.now());
        entities.flush();
        return announcement.getId();
    }
}
