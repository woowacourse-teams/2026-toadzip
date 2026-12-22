package com.toadzip.backend.announcement.home.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.fixture.SupplySheetInputs;
import com.toadzip.backend.announcement.home.XlsxFixture;
import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.writeownership.service.WriteOwnershipService;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** 집마다 면적과 금액이 다른 공고(매입임대)를 기본정보 등록부터 공개까지 관리자 API로 다룬다. */
@IntegrationTest
@Transactional
class RecruitedHomeIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager entities;
    @Autowired private WriteOwnershipService ownership;

    private static final String DUKKEOBI = "$.data.items[?(@.name == '두꺼비빌')]";

    private long announcementId;

    @BeforeEach
    void 매입임대_공고의_기본정보만_등록한다() throws Exception {
        doAnswer(call -> mock(WriteOwnershipService.Execution.class)).when(ownership).acquire();
        announcementId = data(mvc.perform(post("/api/admin/announcements").with(user("admin").roles("ADMIN")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"name":"청년 매입임대 예비입주자 모집","rentalType":"PURCHASED_RENTAL","recruitmentType":"WAITLIST",
                         "agencyCode":"LH","postedDate":"2026-12-01","applicationStartDate":"2026-12-10",
                         "applicationEndDate":"2026-12-12","originalUrl":"https://example.com/purchase",
                         "receptionPlaces":[{"name":"LH 청약플러스","method":"ONLINE"}]}
                        """)).andExpect(status().isCreated())).get("announcementId").asLong();
        flushAndClear();
    }

    @Test
    void 기본정보만_등록한_공고는_주택목록을_올려_공개할_때까지_보이지_않는다() throws Exception {
        mvc.perform(get("/api/v1/announcements/{id}", announcementId)).andExpect(status().isNotFound());

        ObjectNode request = request(groupedList());
        request.put("publish", true);
        save(request).andExpect(status().isOk()).andExpect(jsonPath("$.data.published").value(true))
                .andExpect(jsonPath("$.data.homeCount").value(3)).andExpect(jsonPath("$.data.buildingCount").value(2))
                .andExpect(jsonPath("$.data.supplyRowCount").value(1));
        flushAndClear();

        mvc.perform(get("/api/v1/announcements/{id}", announcementId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.supplyRows", hasSize(1)))
                .andExpect(jsonPath("$.data.supplyRows[0].sourceComplexName").value("서울 중구"))
                .andExpect(jsonPath("$.data.supplyRows[0].housingType").isEmpty())
                .andExpect(jsonPath("$.data.supplyRows[0].totalSupplyHouseholdCount").isEmpty())
                .andExpect(jsonPath("$.data.supplyRows[0].complexes", hasSize(2)))
                .andExpect(jsonPath("$.data.supplyRows[0].targets[*].target",
                        contains("1순위", "2순위")))
                .andExpect(jsonPath("$.data.supplyRows[0].homes", hasSize(3)))
                .andExpect(jsonPath("$.data.supplyRows[0].homes[0].unitNumber").value("201"))
                .andExpect(jsonPath("$.data.supplyRows[0].homes[0].exclusiveArea").value(19.8))
                .andExpect(jsonPath("$.data.supplyRows[0].homes[0].leases[0].target").value("1순위"))
                .andExpect(jsonPath("$.data.supplyRows[0].homes[0].leases[0].deposit").value(1000000))
                .andExpect(jsonPath("$.data.supplyRows[0].homes[0].leases[1].monthlyRent").value(180000));
        assertThat(jdbc.queryForList("SELECT supply_type || ':' || name FROM housing_complexes ORDER BY id", String.class))
                .contains("PURCHASED_RENTAL:두꺼비빌", "PURCHASED_RENTAL:을지로 30");
    }

    @Test
    void 집마다_신청하는_목록은_호마다_모집단위를_만들고_건물마다_한_단지에_잇는다() throws Exception {
        save(request(XlsxFixture.sheet().row("주소", "호", "전용면적", "임대보증금", "월임대료")
                .row("서울특별시 중구 세종대로 110 (태평로1가, 두꺼비빌)", 201, 19.8, 2507000, 48530)
                .row("서울특별시 중구 세종대로 110 (태평로1가, 두꺼비빌)", 302, 29.8, 3507000, 58530)
                .row("서울특별시 중구 을지로 30", 101, 39.8, 4507000, 68530).bytes())).andExpect(status().isOk());

        assertThat(jdbc.queryForList("""
                SELECT complex.source_complex_name || '|' || supply_row.housing_type_name || '|' || building.name || '|'
                    || lease.rental_deposit
                FROM recruited_homes home JOIN supply_rows supply_row ON supply_row.id = home.supply_row_id
                JOIN announcement_complexes complex ON complex.id = supply_row.announcement_complex_id
                JOIN announcement_complex_links link ON link.announcement_complex_id = complex.id
                JOIN housing_complexes building ON building.id = link.housing_complex_id
                JOIN recruited_home_leases lease ON lease.recruited_home_id = home.id
                WHERE home.announcement_id = ? ORDER BY home.display_order""", String.class, announcementId))
                .containsExactly("두꺼비빌|201호|두꺼비빌|2507000", "두꺼비빌|302호|두꺼비빌|3507000",
                        "을지로 30|101호|을지로 30|4507000");
    }

    @Test
    void 다시_올리면_집을_바꾸고_이미_만든_건물과_모집단위를_다시_쓴다() throws Exception {
        save(request(groupedList())).andExpect(status().isOk());
        flushAndClear();
        List<Long> rows = rowIds();

        ObjectNode again = request(groupedList());
        assertThat(again.path("buildings").findValuesAsString("housingComplexId")).as("등록된 건물을 미리보기가 찾는다").hasSize(2);
        save(again).andExpect(status().isOk()).andExpect(jsonPath("$.data.homeCount").value(3));
        flushAndClear();

        assertThat(rowIds()).isEqualTo(rows);
        assertThat(count("SELECT count(*) FROM housing_complexes WHERE supply_type = 'PURCHASED_RENTAL'")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM admin_data_changes WHERE action = 'REPLACE_HOMES'")).isEqualTo(2);
    }

    @Test
    void 다시_올린_목록에서_빠진_건물은_공고에서_떨어져_휴지통으로_옮길_수_있다() throws Exception {
        XlsxFixture both = XlsxFixture.sheet().row("주소", "호").row("서울특별시 중구 세종대로 110 (태평로1가, 두꺼비빌)", 201)
                .row("서울특별시 중구 을지로 30", 101);
        save(request(both.bytes())).andExpect(status().isOk());
        flushAndClear();
        long dropped = jdbc.queryForObject("SELECT id FROM housing_complexes WHERE name = '을지로 30'", Long.class);
        trashBuilding(dropped).andExpect(status().isConflict());

        save(request(XlsxFixture.sheet().row("주소", "호").row("서울특별시 중구 세종대로 110 (태평로1가, 두꺼비빌)", 201).bytes()))
                .andExpect(status().isOk());
        flushAndClear();

        assertThat(jdbc.queryForList("SELECT source_complex_name FROM announcement_complexes WHERE announcement_id = ?",
                String.class, announcementId)).containsExactly("두꺼비빌");
        assertThat(jdbc.queryForList("SELECT before_value::jsonb ->> 'housingComplexId' FROM admin_data_changes WHERE action = 'REMOVE_UNUSED'",
                String.class)).containsExactly(String.valueOf(dropped));
        trashBuilding(dropped).andExpect(status().isNoContent());
    }

    @Test
    void 휴지통에서_되살린_공고는_주택목록을_그대로_보인다() throws Exception {
        ObjectNode request = request(groupedList());
        request.put("publish", true);
        save(request).andExpect(status().isOk());
        flushAndClear();
        String announcement = "/api/admin/announcements/" + announcementId;

        mvc.perform(delete(announcement + "?version=" + version()).with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(status().isNoContent());
        flushAndClear();
        mvc.perform(get("/api/v1/announcements/{id}", announcementId)).andExpect(status().isNotFound());
        request.put("version", version());
        save(request).andExpect(status().is4xxClientError());

        mvc.perform(post(announcement + "/restore?version=" + version()).with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(status().isNoContent());
        flushAndClear();
        mvc.perform(get("/api/v1/announcements/{id}", announcementId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.supplyRows[0].homes[*].unitNumber", contains("201", "302", "101")));
    }

    @Test
    void 지금_공급표에_붙이면_모집수를_지키고_금액은_고른_공급대상에_들어간다() throws Exception {
        save(request(groupedList())).andExpect(status().isOk());
        flushAndClear();
        long rowId = rowIds().getFirst();
        correct(sheet -> quota(sheet, 12)).andExpect(status().isOk());
        flushAndClear();

        ObjectNode request = request(groupedList());
        attach(request, rowId, "2순위", "1순위");
        save(request).andExpect(status().isOk());
        flushAndClear();

        assertThat(jdbc.queryForList("SELECT household_count FROM supply_quotas WHERE announcement_id = ?", Integer.class,
                announcementId)).containsExactly(12);
        assertThat(jdbc.queryForObject("""
                SELECT target.label FROM recruited_home_leases lease
                JOIN recruited_homes home ON home.id = lease.recruited_home_id
                JOIN supply_row_targets cell ON cell.id = lease.supply_row_target_id
                JOIN announcement_supply_targets target ON target.id = cell.supply_target_id
                WHERE home.announcement_id = ? AND home.unit_number = '201' AND lease.rental_deposit = 1000000""",
                String.class, announcementId)).isEqualTo("2순위");

        attach(request, rowId, "1순위", "없는 대상");
        request.put("version", version());
        save(request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message", containsString("공급대상")));
    }

    @Test
    void 주택타입에_이은_주택형에_집을_붙이면_그_연결을_떼고_이력에_남긴다() throws Exception {
        save(request(groupedList())).andExpect(status().isOk());
        flushAndClear();
        long rowId = rowIds().getFirst();
        long typeId = jdbc.queryForObject("""
                INSERT INTO housing_types (name, exclusive_area, housing_complex_id)
                SELECT '19', 19.8, min(housing_complex_id) FROM recruited_homes WHERE announcement_id = ? RETURNING id""",
                Long.class, announcementId);
        jdbc.update("UPDATE supply_rows SET housing_type_id = ? WHERE id = ?", typeId, rowId);
        flushAndClear();

        ObjectNode request = request(groupedList());
        attach(request, rowId, "1순위", "2순위");
        save(request).andExpect(status().isOk());
        flushAndClear();

        assertThat(count("SELECT count(*) FROM supply_rows WHERE housing_type_id IS NOT NULL AND id = " + rowId)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT before_value::jsonb -> 'rows' -> 0 ->> 'housingTypeId' FROM admin_data_changes
                WHERE action = 'LINK_BY_ADMIN' ORDER BY id DESC LIMIT 1""", Long.class)).isEqualTo(typeId);
    }

    @Test
    void 주택목록이_있는_동안_공급표와_단지_연결은_집과_어긋나게_바꿀_수_없다() throws Exception {
        save(request(groupedList())).andExpect(status().isOk());
        flushAndClear();
        long complexId = jdbc.queryForObject("SELECT id FROM announcement_complexes WHERE announcement_id = ?", Long.class,
                announcementId);
        long oneBuilding = jdbc.queryForObject("SELECT min(id) FROM housing_complexes WHERE supply_type = 'PURCHASED_RENTAL'",
                Long.class);

        correct(sheet -> List.of("housingTypes", "targets", "cells").forEach(name -> sheet.withArray(name).removeAll()))
                .andExpect(status().is4xxClientError()).andExpect(jsonPath("$.message", containsString("주택목록의 집이 있는")));
        correct(sheet -> List.of("targets", "cells").forEach(name -> sheet.withArray(name).remove(1)))
                .andExpect(status().is4xxClientError()).andExpect(jsonPath("$.message", containsString("주택목록의 집이 있는")));
        correct(RecruitedHomeIntegrationTest::lease).andExpect(status().is4xxClientError())
                .andExpect(jsonPath("$.message", containsString("주택목록이 있는 주택형")));
        relink(complexId, oneBuilding).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("주택목록의 건물")));

        mvc.perform(delete("/api/admin/announcements/{id}/homes", announcementId).param("version", String.valueOf(version()))
                .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.homeCount").value(0));
        flushAndClear();
        relink(complexId, oneBuilding).andExpect(status().isOk());
    }

    @Test
    void 모집_중인_집의_면적과_금액이_건물의_목록과_필터와_상세에_같게_나오고_접수가_끝나면_빠진다() throws Exception {
        ObjectNode request = request(groupedList());
        request.put("publish", true);
        save(request).andExpect(status().isOk());
        flushAndClear();
        applicationPeriod("2020-01-01", "2099-12-31");

        buildings("", "두꺼비빌", "을지로 30").andExpect(jsonPath(DUKKEOBI + ".exclusiveAreaMin").value(19.8))
                .andExpect(jsonPath(DUKKEOBI + ".exclusiveAreaMax").value(29.8))
                .andExpect(jsonPath(DUKKEOBI + ".depositMin").value(1000000))
                .andExpect(jsonPath(DUKKEOBI + ".depositMax").value(2100000))
                .andExpect(jsonPath(DUKKEOBI + ".monthlyRentMin").value(150000))
                .andExpect(jsonPath(DUKKEOBI + ".monthlyRentMax").value(190000));
        buildings("maxExclusiveArea=20", "두꺼비빌");
        buildings("maxDeposit=1000000&maxMonthlyRent=150000", "두꺼비빌");
        // 201호의 1순위 보증금(100만)과 2순위 월 임대료(18만)는 서로 다른 조건이라 함께 맞는 집이 없다.
        buildings("maxDeposit=1000000&minMonthlyRent=180000");

        long building = jdbc.queryForObject("SELECT id FROM housing_complexes WHERE name = '두꺼비빌'", Long.class);
        mvc.perform(get("/api/v1/complexes/{id}", building)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.depositMin").value(1000000))
                .andExpect(jsonPath("$.data.monthlyRentMax").value(190000))
                .andExpect(jsonPath("$.data.currentAnnouncements[0].targets", contains("1순위", "2순위")))
                .andExpect(jsonPath("$.data.currentHomes", hasSize(1)))
                .andExpect(jsonPath("$.data.currentHomes[0].announcementId").value(announcementId))
                .andExpect(jsonPath("$.data.currentHomes[0].homes[*].unitNumber", contains("201", "302")));

        applicationPeriod("2020-01-01", "2020-01-02");
        buildings("", "두꺼비빌", "을지로 30").andExpect(jsonPath(DUKKEOBI + ".depositMin").value(contains(nullValue())));
        mvc.perform(get("/api/v1/complexes/{id}", building)).andExpect(jsonPath("$.data.depositMin").isEmpty())
                .andExpect(jsonPath("$.data.currentHomes").doesNotExist());
    }

    @Test
    void 금액이_정해지지_않은_집은_면적으로만_찾고_관리자가_뺀_모집단위의_집은_목록과_상세에서_함께_빠진다() throws Exception {
        ObjectNode request = request(XlsxFixture.sheet().row("주소", "호", "전용면적", "임대보증금", "월임대료")
                .row("서울특별시 중구 세종대로 110 (태평로1가, 두꺼비빌)", 201, 19.8, "임대조건 산정중", null).bytes());
        request.put("publish", true);
        save(request).andExpect(status().isOk());
        flushAndClear();
        applicationPeriod("2020-01-01", "2099-12-31");

        buildings("maxExclusiveArea=20", "두꺼비빌").andExpect(jsonPath(DUKKEOBI + ".depositMin").value(contains(nullValue())));
        buildings("maxExclusiveArea=20&maxDeposit=99999999");

        jdbc.update("UPDATE supply_rows SET admin_excluded = true WHERE announcement_id = ?", announcementId);
        flushAndClear();
        buildings("maxExclusiveArea=20");
        long building = jdbc.queryForObject("SELECT id FROM housing_complexes WHERE name = '두꺼비빌'", Long.class);
        mvc.perform(get("/api/v1/complexes/{id}", building)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentHomes").doesNotExist());
    }

    @Test
    void 낡은_화면과_같은_주소의_새_건물은_거절한다() throws Exception {
        ObjectNode request = request(groupedList());
        save(request).andExpect(status().isOk());
        flushAndClear();

        save(request).andExpect(status().isConflict());
        request.put("version", version());
        save(request).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("이미 등록된 건물")));
    }

    private static byte[] groupedList() {
        return XlsxFixture.sheet().row(null, null, null, null, "1순위", null, "2순위", null)
                .row("주택군", "주소", "호", "전용면적", "임대보증금", "월임대료", "임대보증금", "월임대료")
                .row("서울 중구", "서울특별시 중구 세종대로 110 (태평로1가, 두꺼비빌)", 201, 19.8, 1000000, 150000, 2000000, 180000)
                .row("서울 중구", "서울특별시 중구 세종대로 110 (태평로1가, 두꺼비빌)", 302, 29.8, 1100000, 160000, 2100000, 190000)
                .row("서울 중구", "서울특별시 중구 을지로 30", 101, 39.8, 1200000, 170000, 2200000, 200000)
                .merge("E1:F1").merge("G1:H1").bytes();
    }

    /** 미리보기 결과로 저장 요청을 만든다. 등록된 건물이 있으면 그 단지를, 없으면 새 건물을 고른다. */
    private ObjectNode request(byte[] file) throws Exception {
        JsonNode preview = data(mvc.perform(multipart("/api/admin/announcements/{id}/homes/preview", announcementId)
                .file(new MockMultipartFile("file", "목록.xlsx", null, file)).with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(status().isOk()));
        ObjectNode request = json.createObjectNode();
        request.put("version", preview.get("version").asLong());
        request.put("publish", false);
        request.set("list", preview.get("list"));
        var buildings = request.putArray("buildings");
        for (int index = 0; index < preview.get("list").get("buildings").size(); index++) {
            JsonNode read = preview.get("list").get("buildings").get(index);
            ObjectNode building = buildings.addObject();
            JsonNode registered = preview.get("registered").get(index);
            if (!registered.isEmpty()) {
                building.put("housingComplexId", registered.get(0).get("housingComplexId").asLong());
                continue;
            }
            building.put("name", read.get("name").asString());
            building.putObject("address").put("roadAddress", read.get("address").asString()).put("legalDongCode", "1114010300")
                    .put("provinceCode", "11").put("cityCountyDistrictCode", "11140")
                    .put("latitude", 37.5665).put("longitude", 126.978);
        }
        return request;
    }

    private ResultActions save(ObjectNode request) throws Exception {
        return mvc.perform(put("/api/admin/announcements/{id}/homes", announcementId).with(user("admin").roles("ADMIN"))
                .with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)));
    }

    private static void attach(ObjectNode request, long rowId, String... targets) {
        request.putArray("supplyRowIds").add(rowId);
        var columns = request.putArray("leaseTargets");
        for (String target : targets) {
            columns.addArray().addObject().put("label", target).put("applicationCondition", "");
        }
    }

    /** 공급표 화면처럼 지금 공급표를 읽어 고친 뒤 미리보기와 적용을 차례로 보낸다. 미리보기가 거절하면 그 응답이다. */
    private ResultActions correct(Consumer<ObjectNode> change) throws Exception {
        String root = "/api/admin/announcements/" + announcementId + "/supply-corrections";
        JsonNode workspace = workspace();
        ObjectNode request = json.createObjectNode().put("operationId", UUID.randomUUID().toString())
                .put("snapshotToken", workspace.get("snapshotToken").asString()).put("reason", "공고문 확인")
                .put("sourceUrl", "https://example.com/notice.pdf").put("sourcePage", "1");
        ObjectNode sheet = SupplySheetInputs.json(workspace.get("sheet"));
        change.accept(sheet);
        request.set("sheet", sheet);
        ResultActions preview = send(root + "/preview", request);
        if (preview.andReturn().getResponse().getStatus() != 200) {
            return preview;
        }
        ObjectNode apply = json.createObjectNode();
        apply.set("correction", request);
        return send(root, apply.put("confirmationToken", data(preview).get("confirmationToken").asString()));
    }

    private ResultActions relink(long announcementComplexId, long housingComplexId) throws Exception {
        return send("/api/admin/announcements/" + announcementId + "/supply-corrections/announcement-complexes/"
                + announcementComplexId + "/link", json.createObjectNode()
                .put("snapshotToken", workspace().get("snapshotToken").asString()).put("housingComplexId", housingComplexId));
    }

    private JsonNode workspace() throws Exception {
        return data(mvc.perform(get("/api/admin/announcements/{id}/supply-corrections", announcementId)
                .with(user("admin").roles("ADMIN"))).andExpect(status().isOk()));
    }

    private ResultActions send(String path, JsonNode body) throws Exception {
        return mvc.perform(post(path).with(user("admin").roles("ADMIN")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private static void quota(ObjectNode sheet, int count) {
        var quota = sheet.withArray("quotas").addObject().put("kind", "WINNER").put("count", count);
        var members = quota.putArray("members");
        sheet.get("cells").forEach(cell -> members.add(cell.get("key").asString()));
    }

    private static void lease(ObjectNode sheet) {
        sheet.withArray("leaseTerms").addObject().put("rentalDeposit", 1000000)
                .putArray("members").add(sheet.get("cells").get(0).get("key").asString());
    }

    private void applicationPeriod(String start, String end) {
        jdbc.update("UPDATE announcements SET application_start_date = ?::date, application_end_date = ?::date WHERE id = ?",
                start, end, announcementId);
        flushAndClear();
    }

    /** 매입임대 건물 목록을 조건으로 찾아 이름이 맞는지 본다. */
    private ResultActions buildings(String filters, String... names) throws Exception {
        return mvc.perform(get("/api/v1/complexes?southWestLat=37&southWestLng=126&northEastLat=38&northEastLng=128&rentalTypes=PURCHASED_RENTAL&"
                + filters)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[*].name", containsInAnyOrder(names)));
    }

    private ResultActions trashBuilding(long id) throws Exception {
        long version = jdbc.queryForObject("SELECT version FROM housing_complexes WHERE id = ?", Long.class, id);
        ResultActions response = mvc.perform(delete("/api/admin/housing-complexes/" + id + "?version=" + version)
                .with(user("admin").roles("ADMIN")).with(csrf()));
        flushAndClear();
        return response;
    }

    private List<Long> rowIds() {
        return jdbc.queryForList("SELECT id FROM supply_rows WHERE announcement_id = ? ORDER BY id", Long.class, announcementId);
    }

    private long version() {
        return jdbc.queryForObject("SELECT version FROM announcements WHERE id = ?", Long.class, announcementId);
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    private JsonNode data(ResultActions response) throws Exception {
        return json.readTree(response.andReturn().getResponse().getContentAsByteArray()).get("data");
    }

    private void flushAndClear() {
        entities.flush();
        entities.clear();
    }
}
