package com.toadzip.backend.announcement.complex.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.complex.domain.AnnouncementComplex;
import com.toadzip.backend.announcement.complex.domain.ComplexLinkMethod;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.fixture.SupplySheetInputs;
import com.toadzip.backend.announcement.supply.domain.SupplyCategory;
import com.toadzip.backend.announcement.supply.domain.SupplyRow;
import com.toadzip.backend.announcement.supply.domain.SupplyRowSeed;
import com.toadzip.backend.announcement.supply.domain.SupplySheetSeed;
import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.domain.HousingTypeFixtures;
import com.toadzip.backend.notification.NotificationFixtures;
import com.toadzip.backend.writeownership.service.WriteOwnershipService;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** PDF·공급 보정에서 단지를 정하면 공고 단지가 관리자 연결이 되고, 정제를 기다리지 않고 그 공고 단지의 주택형에 반영된다. */
@IntegrationTest
@Transactional
@Sql("/db/migration/V20261016_01__quality_comparison_workflow.sql")
class AnnouncementComplexAdminLinkIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private EntityManager entities;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private WriteOwnershipService ownership;

    private static final Instant AUTO_LINKED_AT = Instant.parse("2026-01-01T00:00:00Z");

    private Announcement announcement;
    private HousingComplex autoComplex;
    private HousingComplex chosen;
    private HousingType chosenType;
    private AnnouncementComplex announcementComplex;
    private SupplyRow linkedRow;
    private SupplyRow emptyRow;

    @BeforeEach
    void setUp() {
        doAnswer(call ->
                mock(WriteOwnershipService.Execution.class)).when(ownership).acquire();
        var fixtures = new NotificationFixtures(entities, jdbc);
        announcement = fixtures.announcement();
        autoComplex = fixtures.complex("11140", "1114010100");
        chosen = fixtures.complex("11140", "1114010200");
        var autoType = type(autoComplex, "26", "26.4673");
        chosenType = type(chosen, "26A", "26.4673");
        type(chosen, "36", "36.9100");
        announcementComplex = linkedAnnouncementComplex(announcement, "화성 리츠", "경기도 화성시 리츠로 1", autoComplex,
                ComplexLinkMethod.AUTO, "refinement", AUTO_LINKED_AT);
        entities.persist(announcementComplex);
        linkedRow = row(autoType, 0);
        emptyRow = row(null, 1);
        entities.flush();
        jdbc.update("UPDATE supply_rows SET exclusive_area = 36.91 WHERE id = ?", emptyRow.getId());
        entities.clear();
    }

    @Test
    void 단지를_바꾸면_공고_단지가_관리자_연결이_되고_단지_없던_같은_공고_단지_행도_같은_면적_주택형으로_붙는다() throws Exception {
        long id = announcement.getId();
        var request = request(id);
        select(typeOf(request, linkedRow), chosen.getId(), chosenType.getId());

        apply(id, request, preview(id, request)).andExpect(status().isOk());
        entities.flush(); entities.clear();

        assertThat(jdbc.queryForMap("SELECT housing_complex_id, link_method, linked_by FROM announcement_complexes WHERE id = ?",
                announcementComplex.getId()))
                .containsEntry("housing_complex_id", chosen.getId()).containsEntry("link_method", "ADMIN")
                .containsEntry("linked_by", "admin");
        var empty = entities.find(SupplyRow.class, emptyRow.getId());
        assertThat(empty.getAnnouncementComplex().soleComplex()).extracting(HousingComplex::getId)
                .isEqualTo(chosen.getId());
        assertThat(empty.getHousingType()).extracting(HousingType::getName).isEqualTo("36");
    }

    @Test
    void 면적이_없던_행은_연결을_따라_붙은_주택타입의_면적을_갖는다() throws Exception {
        jdbc.update("UPDATE supply_rows SET exclusive_area = NULL, supply_area = NULL WHERE id = ?", emptyRow.getId());
        long id = announcement.getId();
        var request = request(id);
        select(typeOf(request, linkedRow), chosen.getId(), chosenType.getId());

        apply(id, request, preview(id, request)).andExpect(status().isOk());

        var stored = jdbc.queryForMap("""
                SELECT t.name, trim_scale(r.exclusive_area) AS exclusive_area
                FROM supply_rows r JOIN housing_types t ON t.id = r.housing_type_id WHERE r.id = ?
                """, emptyRow.getId());
        assertThat(stored).containsEntry("name", "36").containsEntry("exclusive_area", new BigDecimal("36.91"));
    }

    @Test
    void 연결이_그대로면_주택타입을_고르지_않은_행을_다시_채우지_않는다() throws Exception {
        long id = announcement.getId();
        var first = request(id);
        select(typeOf(first, linkedRow), chosen.getId(), chosenType.getId());
        apply(id, first, preview(id, first)).andExpect(status().isOk());
        // 관리자가 주택타입 연결을 비워 둔 같은 공고 단지 행을 흉내 낸다. 연결 단지(chosen)에는 같은 이름·면적 주택타입이 있다.
        jdbc.update("UPDATE supply_rows SET housing_type_id = NULL WHERE id = ?", emptyRow.getId());
        entities.clear();

        var second = request(id);
        winner(second, linkedRow, 7);
        apply(id, second, preview(id, second)).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT housing_type_id FROM supply_rows WHERE id = ?", Long.class,
                emptyRow.getId())).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_data_changes WHERE resource_type = "
                + "'ANNOUNCEMENT_COMPLEX' AND resource_id = ?", Long.class, announcementComplex.getId())).isEqualTo(1L);
    }

    @Test
    void 자동_연결과_같은_단지로_저장해도_관리자가_확인한_연결이_된다() throws Exception {
        long id = announcement.getId();
        var request = request(id);
        winner(request, linkedRow, 7);

        apply(id, request, preview(id, request)).andExpect(status().isOk());

        assertThat(jdbc.queryForMap("SELECT housing_complex_id, link_method FROM announcement_complexes WHERE id = ?",
                announcementComplex.getId()))
                .containsEntry("housing_complex_id", autoComplex.getId()).containsEntry("link_method", "ADMIN");
    }

    @Test
    void 공고문의_한_단지에_속한_행을_서로_다른_단지로_고르면_거절한다() throws Exception {
        long id = announcement.getId();
        var request = request(id);
        select(typeOf(request, emptyRow), chosen.getId(), null);

        mvc.perform(post(root(id) + "/preview").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType("application/json").content(json.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("같은 단지로 연결")));
        assertThat(jdbc.queryForObject("SELECT link_method FROM announcement_complexes WHERE id = ?", String.class,
                announcementComplex.getId())).isEqualTo("AUTO");
    }

    @Test
    void 단지를_정해_새로_추가한_주택형은_그_단지에_연결된_공고_단지를_가리킨다() throws Exception {
        long id = announcement.getId();
        var request = request(id);
        addHousingType(request, "26B", autoComplex.getId());

        apply(id, request, preview(id, request)).andExpect(status().isOk());

        assertThat(newTypeComplexes(id)).containsExactly(announcementComplex.getId());
    }

    @Test
    void 연결을_바꾸면_이전_연결과_결정_시각을_이력으로_남긴다() throws Exception {
        long id = announcement.getId();
        var request = request(id);
        select(typeOf(request, linkedRow), chosen.getId(), chosenType.getId());

        var preview = preview(id, request);
        assertThat(preview.get("warnings").toString()).contains("화성 리츠: 공고 단지를", "주택형 1개도");
        apply(id, request, preview).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT linked_at FROM announcement_complexes WHERE id = ?", Instant.class,
                announcementComplex.getId())).isAfter(AUTO_LINKED_AT);
        var history = jdbc.queryForList("SELECT action, before_value, after_value FROM admin_data_changes "
                + "WHERE resource_type = 'ANNOUNCEMENT_COMPLEX' AND resource_id = ?", announcementComplex.getId());
        assertThat(history).hasSize(1);
        var change = history.getFirst();
        assertThat(change.get("action")).isEqualTo("LINK_BY_ADMIN");
        assertThat(json.readTree(change.get("before_value").toString()).get("linkMethod").asText()).isEqualTo("AUTO");
        assertThat(json.readTree(change.get("before_value").toString()).get("housingComplexId").asLong())
                .isEqualTo(autoComplex.getId());
        assertThat(json.readTree(change.get("after_value").toString()).get("housingComplexId").asLong())
                .isEqualTo(chosen.getId());
    }

    @Test
    void 손대지_않은_다른_공고_단지와_제외한_행은_연결_판정에_넣지_않는다() throws Exception {
        var other = linkedAnnouncementComplex(entities.find(Announcement.class, announcement.getId()), "다른 단지", null,
                entities.find(HousingComplex.class, autoComplex.getId()), ComplexLinkMethod.MIGRATED, "migration",
                Instant.now());
        entities.persist(other);
        var otherRow = row(null, 2, other);
        var staleRow = row(null, 3, announcementComplex());
        entities.flush(); entities.clear();
        long id = announcement.getId();
        var request = request(id);
        remove(request, staleRow);
        select(typeOf(request, linkedRow), chosen.getId(), chosenType.getId());

        apply(id, request, preview(id, request)).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT link_method FROM announcement_complexes WHERE id = ?", String.class,
                other.getId())).isEqualTo("MIGRATED");
        assertThat(jdbc.queryForObject("SELECT link_method FROM announcement_complexes WHERE id = ?", String.class,
                announcementComplex.getId())).isEqualTo("ADMIN");
        assertThat(jdbc.queryForObject("SELECT housing_complex_id FROM announcement_complexes WHERE id = ?", Long.class,
                other.getId())).isEqualTo(autoComplex.getId());
        assertThat(jdbc.queryForObject("SELECT housing_type_id FROM supply_rows WHERE id = ?", Long.class,
                otherRow.getId())).isNull();
    }

    @Test
    void 이번에_단지와_주택타입을_비운_행은_주택타입을_다시_채우지_않는다() throws Exception {
        long id = announcement.getId();
        var request = request(id);
        select(typeOf(request, linkedRow), chosen.getId(), chosenType.getId());
        apply(id, request, preview(id, request)).andExpect(status().isOk());
        entities.flush(); entities.clear();

        var clear = request(id);
        typeOf(clear, emptyRow).putNull("housingComplexId").putNull("housingTypeId");
        winner(clear, emptyRow, 3);
        apply(id, clear, preview(id, clear)).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT housing_type_id FROM supply_rows WHERE id = ?", Long.class,
                emptyRow.getId())).isNull();
        // 같은 단지로 다시 확인한 관리자 연결은 바뀌지 않아 이력이 더 쌓이지 않는다.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_data_changes WHERE resource_type = "
                + "'ANNOUNCEMENT_COMPLEX' AND resource_id = ?", Long.class, announcementComplex.getId())).isEqualTo(1L);
    }

    @Test
    void 같은_전용면적_주택형이_둘이면_이름이_다를_때_먼저_만든_주택형에_붙인다() throws Exception {
        // 마이홈 단지에는 같은 면적 주택형이 여럿인 경우가 있다. 관리자가 고르지 않아도 되도록 하나를 정한다.
        type(entities.find(HousingComplex.class, chosen.getId()), "36B", "36.9100");
        entities.flush();
        long id = announcement.getId();
        var request = request(id);
        select(typeOf(request, linkedRow), chosen.getId(), chosenType.getId());

        apply(id, request, preview(id, request)).andExpect(status().isOk());

        var stored = jdbc.queryForMap("""
                SELECT ac.housing_complex_id, r.housing_type_id
                FROM supply_rows r JOIN announcement_complexes ac ON ac.id = r.announcement_complex_id WHERE r.id = ?
                """, emptyRow.getId());
        assertThat(stored.get("housing_complex_id")).isEqualTo(chosen.getId());
        assertThat(stored.get("housing_type_id")).isEqualTo(jdbc.queryForObject(
                "SELECT id FROM housing_types WHERE housing_complex_id = ? AND name = '36'", Long.class, chosen.getId()));
    }

    @Test
    void 새_주택형은_그_단지에_연결된_공고_단지가_둘이어도_같은_이름의_공고_단지에_든다() throws Exception {
        var other = linkedAnnouncementComplex(entities.find(Announcement.class, announcement.getId()), "다른 단지", null,
                entities.find(HousingComplex.class, autoComplex.getId()), ComplexLinkMethod.AUTO, "refinement",
                Instant.now());
        entities.persist(other);
        entities.flush(); entities.clear();
        long id = announcement.getId();
        var request = request(id);
        addHousingType(request, "26B", autoComplex.getId());

        apply(id, request, preview(id, request)).andExpect(status().isOk());

        assertThat(newTypeComplexes(id)).containsExactly(announcementComplex.getId());
    }

    @Test
    void 새_단지명의_주택형은_새_공고_단지를_만들어_고른_단지에_관리자_연결한다() throws Exception {
        long id = announcement.getId();
        var request = request(id);
        addHousingType(request, " 새 공고문 단지 ", "26B", chosen.getId());

        apply(id, request, preview(id, request)).andExpect(status().isOk());

        assertThat(jdbc.queryForList("""
                SELECT ac.source_complex_name || ':' || ac.housing_complex_id || ':' || ac.link_method || ':'
                    || ac.linked_by
                FROM supply_rows r JOIN announcement_complexes ac ON ac.id = r.announcement_complex_id
                WHERE r.announcement_id = ? AND r.housing_type_name
                    = '26B'
                """, String.class, id)).containsExactly("새 공고문 단지:" + chosen.getId() + ":ADMIN:admin");
    }

    @Test
    void 저장_요청의_PDF_단지_값은_새로_만드는_공고_단지에만_주소와_세대수로_들어가고_이미_있는_공고_단지는_바꾸지_않는다() throws Exception {
        long id = announcement.getId();
        var existingBefore = jdbc.queryForMap(
                "SELECT road_address, total_household_count FROM announcement_complexes WHERE id = ?",
                announcementComplex.getId());
        var request = request(id);
        addHousingType(request, "새 공고문 단지", "26B", chosen.getId());
        var complexes = ((ObjectNode) request.get("sheet")).putArray("complexes");
        complexes.addObject().put("name", " 새 공고문 단지").put("roadAddress", "서울특별시 중구 세종대로 110")
                .put("totalHouseholdCount", 240);
        complexes.addObject().put("name", announcementComplex().getSourceComplexName()).put("roadAddress", "바뀌면 안 되는 주소")
                .put("totalHouseholdCount", 1);

        apply(id, request, preview(id, request)).andExpect(status().isOk());

        assertThat(jdbc.queryForList("""
                SELECT road_address || ':' || total_household_count FROM announcement_complexes
                WHERE announcement_id = ? AND source_complex_name = '새 공고문 단지'
                """, String.class, id)).containsExactly("서울특별시 중구 세종대로 110:240");
        assertThat(jdbc.queryForMap(
                "SELECT road_address, total_household_count FROM announcement_complexes WHERE id = ?",
                announcementComplex.getId())).isEqualTo(existingBefore);
    }

    @Test
    void 저장_요청의_PDF_단지_이름이_겹치면_거절한다() throws Exception {
        long id = announcement.getId();
        var request = request(id);
        var complexes = ((ObjectNode) request.get("sheet")).putArray("complexes");
        complexes.addObject().put("name", "단지").put("totalHouseholdCount", 1);
        complexes.addObject().put("name", " 단지 ").put("totalHouseholdCount", 2);

        mvc.perform(post(root(id) + "/preview").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType("application/json").content(json.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("PDF 단지 작업 키가 중복되었습니다")));
    }

    @Test
    void 같은_새_단지명의_주택형을_서로_다른_단지로_고르면_거절하고_공고_단지를_만들지_않는다() throws Exception {
        long id = announcement.getId();
        // 두 단지 모두 이 공고의 어느 공고 단지에도 이어지지 않아 두 주택형은 단지명으로 같은 새 공고 단지에 든다.
        var other = new NotificationFixtures(entities, jdbc).complex("11140", "1114010300");
        entities.flush();
        var request = request(id);
        addHousingType(request, "새 공고문 단지", "26B", chosen.getId());
        addHousingType(request, "새 공고문 단지", "36B", other.getId());

        mvc.perform(post(root(id) + "/preview").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType("application/json").content(json.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("새 공고문 단지 · 36B: 공고문의 한 단지에 속한 주택형은")));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM announcement_complexes WHERE announcement_id = ?",
                Long.class, id)).isOne();
    }

    @Test
    void 이름_하나가_단지_여러_곳을_부르면_모두_잇고_그_공고_단지의_주택형은_단지_주택형에서_뗀다() throws Exception {
        long id = announcement.getId();
        var request = severalRequest(id);

        var preview = preview(id, request);
        assertThat(preview.get("severalComplexLinks")).hasSize(1);
        assertThat(preview.get("severalComplexLinks").get(0).asString()).startsWith("화성 리츠: 공고 단지를 단지 2곳(");
        assertThat(preview.get("warnings").toString()).contains(preview.get("severalComplexLinks").get(0).asString());
        apply(id, request, preview).andExpect(status().isOk());
        entities.flush(); entities.clear();

        assertThat(linkedComplexIds()).containsExactly(autoComplex.getId(), chosen.getId());
        assertThat(jdbc.queryForMap("SELECT housing_complex_id, link_method FROM announcement_complexes WHERE id = ?",
                announcementComplex.getId())).containsEntry("housing_complex_id", null).containsEntry("link_method", "ADMIN");
        assertThat(jdbc.queryForList("SELECT housing_type_id FROM supply_rows WHERE announcement_id = ?", Long.class, id))
                .containsOnlyNulls();
        var history = jdbc.queryForMap("SELECT before_value, after_value FROM admin_data_changes "
                + "WHERE resource_type = 'ANNOUNCEMENT_COMPLEX' AND resource_id = ?", announcementComplex.getId());
        assertThat(json.readTree(history.get("before_value").toString()).get("housingComplexId").asLong())
                .isEqualTo(autoComplex.getId());
        assertThat(json.readTree(history.get("after_value").toString()).get("housingComplexIds").toString())
                .isEqualTo("[" + autoComplex.getId() + "," + chosen.getId() + "]");
    }

    @Test
    void 여러_곳에_이은_공고_단지의_주택형은_공개_상세에_한_번씩만_나오고_단지_대신_부른_단지들을_싣는다() throws Exception {
        long id = announcement.getId();
        var request = severalRequest(id);
        apply(id, request, preview(id, request)).andExpect(status().isOk());
        entities.flush(); entities.clear();

        mvc.perform(get("/api/v1/announcements/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.supplyRows.length()").value(2))
                .andExpect(jsonPath("$.data.supplyRows[*].complex", everyItem(nullValue())))
                .andExpect(jsonPath("$.data.supplyRows[*].housingType", everyItem(nullValue())))
                .andExpect(jsonPath("$.data.supplyRows[0].complexes[*].complexId")
                        .value(containsInAnyOrder(autoComplex.getId().intValue(), chosen.getId().intValue())))
                .andExpect(jsonPath("$.data.supplyRows[1].complexes.length()").value(2))
                .andExpect(jsonPath("$.data.supplyRows[*].totalSupplyHouseholdCount", contains(10, 10)));
    }

    @Test
    void 여러_곳에_이은_단지는_한_곳만_휴지통에_있어도_공고를_복구하지_않는다() throws Exception {
        long id = announcement.getId();
        // 준비한 두 단지는 주소·유형·이름이 같아 휴지통에서 되돌릴 수 없다. 이름을 갈라 연결 규칙만 본다.
        jdbc.update("UPDATE housing_complexes SET name = '마곡2단지' WHERE id = ?", chosen.getId());
        relink(id, body -> body.putArray("housingComplexIds").add(chosen.getId()).add(autoComplex.getId()))
                .andExpect(status().isOk());
        trash("/api/admin/housing-complexes/" + chosen.getId()).andExpect(status().isConflict());

        trash("/api/admin/announcements/" + id).andExpect(status().isNoContent());
        trash("/api/admin/housing-complexes/" + chosen.getId()).andExpect(status().isNoContent());

        restore("/api/admin/announcements/" + id).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADMIN_DATA_TRASHED"));
        restore("/api/admin/housing-complexes/" + chosen.getId()).andExpect(status().isNoContent());
        restore("/api/admin/announcements/" + id).andExpect(status().isNoContent());
        assertThat(linkedComplexIds()).containsExactly(autoComplex.getId(), chosen.getId());
    }

    @Test
    void 여러_곳에_이은_뒤_다른_값만_고쳐_저장해도_연결은_그대로다() throws Exception {
        long id = announcement.getId();
        var first = severalRequest(id);
        apply(id, first, preview(id, first)).andExpect(status().isOk());
        entities.flush(); entities.clear();

        var second = request(id);
        winner(second, linkedRow, 7);
        apply(id, second, preview(id, second)).andExpect(status().isOk());
        entities.flush(); entities.clear();

        assertThat(linkedComplexIds()).containsExactly(autoComplex.getId(), chosen.getId());
    }

    @Test
    void 연결_바꾸기로_여러_곳을_고르면_주택형을_떼고_한_곳을_고르면_같은_면적_주택형에_다시_잇는다() throws Exception {
        long id = announcement.getId();

        relink(id, body -> body.putArray("housingComplexIds").add(chosen.getId()).add(autoComplex.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.announcementComplexes[0].housingComplexId").value(nullValue()))
                .andExpect(jsonPath("$.data.announcementComplexes[0].housingComplexes.length()").value(2));
        assertThat(entities.find(SupplyRow.class, linkedRow.getId()).getHousingType()).isNull();

        relink(id, body -> body.put("housingComplexId", chosen.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.announcementComplexes[0].housingComplexId").value(chosen.getId()));
        assertThat(entities.find(SupplyRow.class, linkedRow.getId()).getHousingType().getId()).isEqualTo(chosenType.getId());
        assertThat(linkedComplexIds()).containsExactly(chosen.getId());
    }

    @Test
    void 여러_곳에_이은_공고_단지의_주택형이_모두_한_단지를_고르면_그_단지의_주택형에_잇는다() throws Exception {
        long id = announcement.getId();
        relink(id, body -> body.putArray("housingComplexIds").add(chosen.getId()).add(autoComplex.getId()))
                .andExpect(status().isOk());
        var request = request(id);
        select(typeOf(request, linkedRow), chosen.getId(), chosenType.getId());
        select(typeOf(request, emptyRow), chosen.getId(), null);

        apply(id, request, preview(id, request)).andExpect(status().isOk());
        entities.flush(); entities.clear();

        assertThat(linkedComplexIds()).containsExactly(chosen.getId());
        assertThat(entities.find(SupplyRow.class, linkedRow.getId()).getHousingType().getId()).isEqualTo(chosenType.getId());
    }

    /** '화성 리츠'가 두 단지를 함께 부른다고 고른 요청. 그 이름의 주택형은 단지를 비운다. */
    private ObjectNode severalRequest(long id) throws Exception {
        var request = request(id);
        for (var row : List.of(linkedRow, emptyRow)) {
            typeOf(request, row).putNull("housingComplexId").putNull("housingTypeId");
        }
        ((ObjectNode) request.get("sheet")).putArray("complexes").addObject().put("name", "화성 리츠")
                .putArray("housingComplexIds").add(autoComplex.getId()).add(chosen.getId());
        return request;
    }

    private ResultActions relink(long id, Consumer<ObjectNode> choice) throws Exception {
        var body = json.createObjectNode().put("snapshotToken", request(id).get("snapshotToken").asString());
        choice.accept(body);
        var result = mvc.perform(post(root(id) + "/announcement-complexes/" + announcementComplex.getId() + "/link")
                .with(user("admin").roles("ADMIN")).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(body)));
        entities.flush(); entities.clear();
        return result;
    }

    private ResultActions trash(String path) throws Exception {
        return changeTrash(delete(path), path);
    }

    private ResultActions restore(String path) throws Exception {
        return changeTrash(post(path + "/restore"), path);
    }

    private ResultActions changeTrash(MockHttpServletRequestBuilder request, String path) throws Exception {
        var detail = mvc.perform(get(path).with(user("admin").roles("ADMIN"))).andReturn().getResponse().getContentAsString();
        var version = json.readTree(detail).at("/data/data/version").asString();
        var result = mvc.perform(request.param("version", version).with(user("admin").roles("ADMIN")).with(csrf()));
        entities.flush(); entities.clear();
        return result;
    }

    private List<Long> linkedComplexIds() {
        return jdbc.queryForList("SELECT housing_complex_id FROM announcement_complex_links "
                + "WHERE announcement_complex_id = ? ORDER BY housing_complex_id", Long.class, announcementComplex.getId());
    }

    /** 예전 자동·이관 연결이 남아 있는 정본 공고 단지. 지금은 관리자 연결만 새로 생기므로 저장된 상태를 직접 만든다. */
    private static AnnouncementComplex linkedAnnouncementComplex(Announcement announcement, String name, String address,
            HousingComplex linked, ComplexLinkMethod method, String actor, Instant at) {
        var complex = AnnouncementComplex.declare(announcement, name, address, null);
        complex.linkByAdmin(List.of(linked), actor, at);
        ReflectionTestUtils.setField(complex, "linkMethod", method);
        return complex;
    }

    private HousingType type(HousingComplex complex, String name, String area) {
        var type = HousingTypeFixtures.createFromAnnouncement(complex, UUID.randomUUID().toString(), name, new BigDecimal(area), null, null);
        entities.persist(type);
        return type;
    }

    private SupplyRow row(HousingType type, int order) {
        return row(type, order, announcementComplex);
    }

    private AnnouncementComplex announcementComplex() {
        return entities.find(AnnouncementComplex.class, announcementComplex.getId());
    }

    private SupplyRow row(HousingType type, int order, AnnouncementComplex target) {
        String name = "36";
        if (order == 0) {
            name = "26";
        }
        var row = SupplyRowSeed.create(target, type, order, name, null, null, SupplyCategory.NEW_SUPPLY);
        entities.persist(row);
        new SupplySheetSeed(entities).row(row, 10);
        return row;
    }

    /** 요청 공급표에서 이 공급행의 주택형 줄. */
    private ObjectNode typeOf(ObjectNode request, SupplyRow row) {
        for (var item : request.get("sheet").get("housingTypes")) {
            if (item.path("id").asLong() == row.getId()) { return (ObjectNode) item; }
        }
        throw new IllegalStateException("housing type not found");
    }

    private void select(ObjectNode type, long complexId, Long typeId) {
        type.put("housingComplexId", complexId);
        if (typeId == null) { type.putNull("housingTypeId"); } else { type.put("housingTypeId", typeId); }
    }

    /** 이 주택형 칸들만의 당첨 수를 바꾼다. */
    private void winner(ObjectNode request, SupplyRow row, int count) {
        var cells = cellKeys(request, row);
        for (var quota : request.get("sheet").get("quotas")) {
            var members = new ArrayList<String>();
            quota.get("members").forEach(member -> members.add(member.asString()));
            if ("WINNER".equals(quota.get("kind").asString()) && members.equals(cells)) {
                ((ObjectNode) quota).put("count", count);
                return;
            }
        }
        throw new IllegalStateException("winner quota not found");
    }

    /** 주택형과 그 칸을 공급표에서 뺀다. 그 칸만 멤버였던 묶음도 뺀다. */
    private void remove(ObjectNode request, SupplyRow row) {
        var cells = cellKeys(request, row);
        var sheet = (ObjectNode) request.get("sheet");
        removeIf(sheet.withArray("housingTypes"), type -> type.path("id").asLong() == row.getId());
        removeIf(sheet.withArray("cells"), cell -> cells.contains(cell.get("key").asString()));
        for (var name : List.of("quotas", "leaseTerms")) {
            for (var item : sheet.withArray(name)) {
                removeIf((ArrayNode) item.get("members"), member -> cells.contains(member.asString()));
            }
            removeIf(sheet.withArray(name), item -> item.get("members").isEmpty());
        }
    }

    /** 단지만 정한 새 주택형을 공급표의 첫 공급대상 칸과 당첨 수 4로 더한다. */
    private void addHousingType(ObjectNode request, String name, long complexId) {
        addHousingType(request, "화성 리츠", name, complexId);
    }

    private void addHousingType(ObjectNode request, String complexName, String name, long complexId) {
        var sheet = (ObjectNode) request.get("sheet");
        String key = "new:" + name;
        sheet.withArray("housingTypes").addObject().put("key", key).putNull("id").putNull("announcementComplexId")
                .put("complexName", complexName).put("housingComplexId", complexId).putNull("housingTypeId")
                .putNull("newHousingType").put("name", name).putNull("exclusiveArea").putNull("supplyArea")
                .putNull("expectedMoveInMonth").putNull("supplyPnu").put("category", "NEW_SUPPLY").put("displayOrder", 9);
        sheet.withArray("cells").addObject().put("key", key + ":cell").putNull("id").put("housingType", key)
                .put("target", sheet.get("targets").get(0).get("key").asString()).put("displayOrder", 0);
        var quota = sheet.withArray("quotas").addObject().put("kind", "WINNER").put("count", 4);
        quota.putArray("members").add(key + ":cell");
    }

    private List<String> cellKeys(ObjectNode request, SupplyRow row) {
        var keys = new ArrayList<String>();
        for (var cell : request.get("sheet").get("cells")) {
            if (cell.get("housingType").asString().equals("row:" + row.getId())) { keys.add(cell.get("key").asString()); }
        }
        return keys;
    }

    private static void removeIf(ArrayNode array, Predicate<JsonNode> test) {
        for (int index = array.size() - 1; index >= 0; index--) {
            if (test.test(array.get(index))) { array.remove(index); }
        }
    }

    /** 새로 더한 26B 주택형의 공고 단지. */
    private List<Long> newTypeComplexes(long id) {
        return jdbc.queryForList("SELECT announcement_complex_id FROM supply_rows WHERE announcement_id = ? "
                + "AND housing_type_name = '26B'", Long.class, id);
    }

    private ObjectNode request(long id) throws Exception {
        var workspace = json.readTree(mvc.perform(get(root(id)).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("data");
        var request = json.createObjectNode();
        request.put("operationId", UUID.randomUUID().toString());
        request.put("snapshotToken", workspace.get("snapshotToken").asText());
        request.put("reason", "공식 공고문에서 단지를 확인함");
        request.put("sourceUrl", "https://example.com/notice.pdf"); request.put("sourcePage", "3");
        request.set("sheet", SupplySheetInputs.json(workspace.get("sheet")));
        return request;
    }

    private JsonNode preview(long id, ObjectNode request) throws Exception {
        return json.readTree(mvc.perform(post(root(id) + "/preview").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(request)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("data");
    }

    private ResultActions apply(long id, ObjectNode request, JsonNode preview) throws Exception {
        var body = json.createObjectNode().set("correction", request);
        body.put("confirmationToken", preview.get("confirmationToken").asText());
        return mvc.perform(post(root(id)).with(user("admin").roles("ADMIN")).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(body)));
    }

    private String root(long id) { return "/api/admin/announcements/" + id + "/supply-corrections"; }
}
