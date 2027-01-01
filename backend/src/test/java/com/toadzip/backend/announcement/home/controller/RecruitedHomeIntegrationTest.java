package com.toadzip.backend.announcement.home.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.attachment.domain.AnnouncementAttachment;
import com.toadzip.backend.announcement.attachment.domain.AttachmentType;
import com.toadzip.backend.announcement.attachment.domain.TemporaryAttachment;
import com.toadzip.backend.announcement.attachment.repository.external.AnnouncementAttachmentClient;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.announcement.domain.RecruitmentType;
import com.toadzip.backend.announcement.fixture.SupplySheetInputs;
import com.toadzip.backend.announcement.home.XlsxFixture;
import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.ingest.collection.history.domain.CollectionSource;
import com.toadzip.backend.ingest.collection.history.domain.SourceCollectionRecord;
import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import com.toadzip.backend.ingest.lh.collection.domain.LhAnnouncementQuery;
import com.toadzip.backend.ingest.lh.collection.domain.LhAnnouncementQuerySource;
import com.toadzip.backend.ingest.lh.collection.repository.LhAnnouncementQueryApiRepository;
import com.toadzip.backend.writeownership.service.WriteOwnershipService;
import jakarta.persistence.EntityManager;
import java.nio.ByteBuffer;
import java.time.Instant;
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

/** 수집한 매입임대 공고의 주택목록을 읽어 저장하고 공개하는 관리자 API. LH와 첨부 서버의 응답만 대역이다. */
@IntegrationTest
@Transactional
class RecruitedHomeIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager entities;
    @Autowired private WriteOwnershipService ownership;

    @Autowired private AnnouncementAttachmentClient files;
    @Autowired private LhAnnouncementQueryApiRepository lh;

    private static final String PAN_ID = "2015122300020821";
    private static final String LIST_URL = "https://apply.lh.or.kr/lhapply/lhFile.do?fileid=1";
    private static final LhAnnouncementQuery QUERY = new LhAnnouncementQuery(PAN_ID, "03", "13", "26", "131");

    /** 단지 목록 응답에서 이름이 '두꺼비빌'인 건물. */
    private static final String DUKKEOBI = "$.data.items[?(@.name == '두꺼비빌')]";

    private long announcementId;
    private long attachmentId;

    @BeforeEach
    void 수집한_매입임대_공고는_확정_전이고_주택목록_엑셀이_첨부돼_있다() {
        doAnswer(call -> mock(WriteOwnershipService.Execution.class)).when(ownership).acquire();
        Announcement announcement = AnnouncementFixture.announcement().sourceAnnouncementIdentifier("LH:" + PAN_ID)
                .name("청년 매입임대 예비입주자 모집").supplyType(RentalType.PURCHASED_RENTAL)
                .recruitmentType(RecruitmentType.WAITLIST).unconfirmed().build();
        entities.persist(announcement);
        AnnouncementAttachment list = AnnouncementAttachment.create(announcement, "1. 공급주택목록.xlsx",
                AttachmentType.ETC, LIST_URL, 0);
        entities.persist(list);
        entities.flush();
        announcementId = announcement.getId();
        attachmentId = list.getId();
        entities.clear();
    }

    @Test
    void 수집한_첨부를_읽어_저장하고_공개하면_주택군이_건물_여러_곳의_모집단위로_보인다() throws Exception {
        attached(groupedList());
        agencySupply("서울중구", 3, 6);
        mvc.perform(get("/api/v1/announcements/{id}", announcementId)).andExpect(status().isNotFound());

        JsonNode preview = data(collected(attachmentId).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.agencyHomeCount").value(3))
                .andExpect(jsonPath("$.data.groups[0].homeCount").value(3))
                .andExpect(jsonPath("$.data.groups[0].agencyHomeCount").value(3))
                .andExpect(jsonPath("$.data.groups[0].reserveCount").value(6)));
        ObjectNode request = request(preview);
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
                .andExpect(jsonPath("$.data.supplyRows[0].targets[*].target", contains("1순위", "2순위")))
                .andExpect(jsonPath("$.data.supplyRows[0].homes[*].unitNumber", contains("201", "302", "101")))
                .andExpect(jsonPath("$.data.supplyRows[0].homes[0].exclusiveArea").value(19.8))
                .andExpect(jsonPath("$.data.supplyRows[0].homes[0].leases[0].target").value("1순위"))
                .andExpect(jsonPath("$.data.supplyRows[0].homes[0].leases[0].deposit").value(1000000))
                .andExpect(jsonPath("$.data.supplyRows[0].homes[0].leases[1].monthlyRent").value(180000));
        assertThat(jdbc.queryForList("SELECT supply_type || ':' || name FROM housing_complexes ORDER BY id", String.class))
                .contains("PURCHASED_RENTAL:두꺼비빌", "PURCHASED_RENTAL:을지로 30");
        assertThat(jdbc.queryForList("""
                SELECT home.unit_number || '|' || home.exclusive_area || '|' || target.label || '|' || lease.rental_deposit
                    || '|' || lease.monthly_rent
                FROM recruited_homes home JOIN recruited_home_leases lease ON lease.recruited_home_id = home.id
                JOIN supply_row_targets cell ON cell.id = lease.supply_row_target_id
                JOIN announcement_supply_targets target ON target.id = cell.supply_target_id
                WHERE home.announcement_id = ? ORDER BY home.display_order, target.display_order LIMIT 3""",
                String.class, announcementId)).containsExactly("201|19.8000|1순위|1000000|150000",
                        "201|19.8000|2순위|2000000|180000", "302|29.8000|1순위|1100000|160000");
        assertThat(jdbc.queryForList("""
                SELECT quota.kind || ':' || quota.household_count || ':' || count(member.supply_row_target_id)
                FROM supply_quotas quota JOIN supply_quota_members member ON member.supply_quota_id = quota.id
                WHERE quota.announcement_id = ? GROUP BY quota.id""", String.class, announcementId))
                .as("예비입주자 모집인원 하나를 두 순위가 함께 쓴다").containsExactly("RESERVE:6:2");
        JsonNode complex = workspace().at("/announcementComplexes/0");
        assertThat(complex.at("/buildingCount").asInt()).isEqualTo(2);
        assertThat(complex.at("/homeCount").asInt()).isEqualTo(3);
    }

    @Test
    void 엑셀의_집_수가_기관이_알려_준_호수와_다르면_예비_모집인원을_채우지_않는다() throws Exception {
        attached(groupedList());
        agencySupply("서울 중구", 4, 8);

        collected(attachmentId).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.groups[0].homeCount").value(3))
                .andExpect(jsonPath("$.data.groups[0].agencyHomeCount").value(4))
                .andExpect(jsonPath("$.data.groups[0].reserveCount").isEmpty());
    }

    @Test
    void 기관에_물어보지_못해도_목록은_읽고_기관_값만_비운다() throws Exception {
        attached(groupedList());
        querySource();
        doThrow(new ExternalDataRequestException("응답 없음")).when(lh).supply(any());

        collected(attachmentId).andExpect(status().isOk()).andExpect(jsonPath("$.data.list.homes", hasSize(3)))
                .andExpect(jsonPath("$.data.agencyHomeCount").isEmpty())
                .andExpect(jsonPath("$.data.groups[0].agencyHomeCount").isEmpty());
    }

    @Test
    void 주택목록이_아닌_첨부와_다른_공고의_첨부는_읽지_않는다() throws Exception {
        AnnouncementAttachment notice = AnnouncementAttachment.create(entities.find(Announcement.class, announcementId),
                "공고문.pdf", AttachmentType.ANNOUNCEMENT, "https://apply.lh.or.kr/lhapply/lhFile.do?fileid=2", 1);
        entities.persist(notice);
        flushAndClear();

        collected(notice.getId()).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/announcements/{id}/homes/attachments/{attachment}/preview", Long.MAX_VALUE, attachmentId)
                .with(user("admin").roles("ADMIN"))).andExpect(status().isNotFound());
        verifyNoInteractions(files);
    }

    @Test
    void 매입임대가_아닌_공고에는_주택목록을_저장하지_않는다() throws Exception {
        ObjectNode request = request(groupedList());
        jdbc.update("UPDATE announcements SET supply_type = 'NATIONAL_RENTAL' WHERE id = ?", announcementId);
        flushAndClear();

        save(request).andExpect(status().isConflict()).andExpect(jsonPath("$.message", containsString("매입임대")));
        assertThat(count("SELECT count(*) FROM recruited_homes")).isZero();
    }

    @Test
    void 집마다_신청하는_목록은_호마다_모집단위를_만들고_건물마다_한_단지에_잇는다() throws Exception {
        ObjectNode request = request(XlsxFixture.sheet().row("주소", "동", "호", "전용면적", "임대보증금", "월임대료")
                .row("서울특별시 중구 세종대로 110 (태평로1가, 두꺼비빌)", 101, 201, 19.8, 2507000, 48530)
                .row("서울특별시 중구 세종대로 110 (태평로1가, 두꺼비빌)", 101, 302, 29.8, 3507000, 58530)
                .row("서울특별시 중구 을지로 30", null, 101, 39.8, 4507000, 68530).bytes());
        request.put("publish", true);
        save(request).andExpect(status().isOk());
        flushAndClear();

        assertThat(jdbc.queryForList("""
                SELECT complex.source_complex_name || '|' || supply_row.housing_type_name || '|' || building.name || '|'
                    || lease.rental_deposit
                FROM recruited_homes home JOIN supply_rows supply_row ON supply_row.id = home.supply_row_id
                JOIN announcement_complexes complex ON complex.id = supply_row.announcement_complex_id
                JOIN announcement_complex_links link ON link.announcement_complex_id = complex.id
                JOIN housing_complexes building ON building.id = link.housing_complex_id
                JOIN recruited_home_leases lease ON lease.recruited_home_id = home.id
                WHERE home.announcement_id = ? ORDER BY home.display_order""", String.class, announcementId))
                .containsExactly("두꺼비빌|101동 201호|두꺼비빌|2507000", "두꺼비빌|101동 302호|두꺼비빌|3507000",
                        "을지로 30|101호|을지로 30|4507000");
        // 신청 대상을 나누지 않은 목록이어도 화면이 집의 금액을 이 칸으로 찾는다.
        JsonNode row = data(mvc.perform(get("/api/v1/announcements/{id}", announcementId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.targets", hasSize(0)))
                .andExpect(jsonPath("$.data.supplyRows[*].homesGrouped", contains(false, false, false)))
                .andExpect(jsonPath("$.data.supplyRows[0].homes[0].leases[0].deposit").value(2507000))).at("/supplyRows/0");
        assertThat(row.at("/targets")).hasSize(1);
        assertThat(row.at("/targets/0/supplyTargetId")).isEqualTo(row.at("/homes/0/leases/0/supplyTargetId"));
        applicationPeriod("2020-01-01", "2099-12-31");
        detail(building("두꺼비빌")).andExpect(jsonPath("$.data.currentHomes[0].homes", hasSize(2)))
                .andExpect(jsonPath("$.data.currentHomes[0].groups", hasSize(0)));
    }

    @Test
    void 공급표에서_집_이름을_고쳐도_집마다_따로_신청하는_공고로_보인다() throws Exception {
        ObjectNode request = request(XlsxFixture.sheet().row("주소", "호").row("서울특별시 중구 을지로 30", 101).bytes());
        request.put("publish", true);
        save(request).andExpect(status().isOk());
        flushAndClear();

        correct(sheet -> ((ObjectNode) sheet.get("housingTypes").get(0)).put("name", "101호(1형)"))
                .andExpect(status().isOk());
        flushAndClear();

        mvc.perform(get("/api/v1/announcements/{id}", announcementId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.supplyRows[0].sourceHousingTypeName").value("101호(1형)"))
                .andExpect(jsonPath("$.data.supplyRows[0].homesGrouped").value(false));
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
    void 주택목록을_저장하며_공개하면_공개한_것이_수정_이력에_남는다() throws Exception {
        ObjectNode request = request(groupedList());
        request.put("publish", true);

        save(request).andExpect(status().isOk());

        assertThat(jdbc.queryForMap("""
                SELECT before_value::jsonb ->> 'published' AS before, after_value::jsonb ->> 'published' AS after
                FROM admin_data_changes WHERE action = 'REPLACE_HOMES'
                """)).containsEntry("before", "false").containsEntry("after", "true");
    }

    @Test
    void 주택군_하나라도_예비_모집인원을_비우면_아는_수만_더해_전체로_보이지_않고_다시_읽을_때_저장한_수를_알려_준다() throws Exception {
        byte[] twoGroups = XlsxFixture.sheet().row("주택군", "주소", "호", "임대보증금")
                .row("서울 중구", "서울특별시 중구 세종대로 110 (태평로1가, 두꺼비빌)", 201, 1000000)
                .row("서울 중구(여성)", "서울특별시 중구 을지로 30", 101, 1200000).bytes();
        ObjectNode partial = request(twoGroups);
        partial.putArray("reserveCounts").add(6).addNull();
        partial.put("publish", true);
        save(partial).andExpect(status().isOk());
        flushAndClear();
        mvc.perform(get("/api/v1/announcements/{id}", announcementId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.supplyRows[*].homesGrouped", contains(true, true)))
                .andExpect(jsonPath("$.data.supplyHouseholdCount").isEmpty());

        JsonNode again = data(preview(twoGroups));
        assertThat(again.at("/groups/0/reserveCount").isNull()).as("기관이 알려 준 수는 없다").isTrue();
        assertThat(again.at("/groups/0/savedReserveCount").asInt()).isEqualTo(6);
        assertThat(again.at("/groups/1/savedReserveCount").isNull()).isTrue();

        ObjectNode every = request(again);
        every.putArray("reserveCounts").add(6).add(3);
        save(every).andExpect(status().isOk());
        flushAndClear();
        mvc.perform(get("/api/v1/announcements/{id}", announcementId)).andExpect(jsonPath("$.data.supplyHouseholdCount").value(9));
    }

    @Test
    void 다시_올린_목록에서_빠진_건물은_공고에서_떨어져_휴지통으로_옮길_수_있다() throws Exception {
        XlsxFixture both = XlsxFixture.sheet().row(null, null, "1순위", "2순위").row("주소", "호", "임대보증금", "임대보증금")
                .row("서울특별시 중구 세종대로 110 (태평로1가, 두꺼비빌)", 201, 1000000, 2000000)
                .row("서울특별시 중구 을지로 30", 101, 1100000, 2100000);
        save(request(both.bytes())).andExpect(status().isOk());
        flushAndClear();
        long dropped = jdbc.queryForObject("SELECT id FROM housing_complexes WHERE name = '을지로 30'", Long.class);
        trashBuilding(dropped).andExpect(status().isConflict());

        save(request(XlsxFixture.sheet().row(null, null, "1순위").row("주소", "호", "임대보증금")
                .row("서울특별시 중구 세종대로 110 (태평로1가, 두꺼비빌)", 201, 1200000).bytes())).andExpect(status().isOk());
        flushAndClear();

        assertThat(jdbc.queryForList("""
                SELECT target.label || '|' || lease.rental_deposit FROM recruited_home_leases lease
                JOIN supply_row_targets cell ON cell.id = lease.supply_row_target_id
                JOIN announcement_supply_targets target ON target.id = cell.supply_target_id""", String.class))
                .containsExactly("1순위|1200000");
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
        mvc.perform(get("/api/v1/announcements/{id}", announcementId)).andExpect(status().isOk());
        mvc.perform(get(announcement + "/homes").with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.homeCount").value(3)).andExpect(jsonPath("$.data.published").value(true));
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
        request.putArray("reserveCounts").add(6);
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

        long building = building("두꺼비빌");
        detail(building).andExpect(jsonPath("$.data.depositMin").value(1000000))
                .andExpect(jsonPath("$.data.monthlyRentMax").value(190000))
                .andExpect(jsonPath("$.data.currentAnnouncements[0].targets", contains("1순위", "2순위")))
                .andExpect(jsonPath("$.data.currentHomes", hasSize(1)))
                .andExpect(jsonPath("$.data.currentHomes[0].announcementId").value(announcementId))
                .andExpect(jsonPath("$.data.currentHomes[0].groups[*].name", contains("서울 중구")))
                .andExpect(jsonPath("$.data.currentHomes[0].groups[0].waitlistCount").value(6))
                .andExpect(jsonPath("$.data.currentHomes[0].homes[*].unitNumber", contains("201", "302")));

        applicationPeriod("2020-01-01", "2020-01-02");
        buildings("", "두꺼비빌", "을지로 30").andExpect(jsonPath(DUKKEOBI + ".depositMin").value(contains(nullValue())));
        detail(building).andExpect(jsonPath("$.data.depositMin").isEmpty()).andExpect(jsonPath("$.data.currentHomes").doesNotExist());
    }

    @Test
    void 집을_모집하는_동안_건물의_주택형_기본_금액과_면적은_섞지_않고_접수가_끝나면_돌아온다() throws Exception {
        ObjectNode request = request(groupedList());
        request.put("publish", true);
        save(request).andExpect(status().isOk());
        flushAndClear();
        long building = building("두꺼비빌");
        jdbc.update("""
                INSERT INTO housing_types (housing_complex_id, name, exclusive_area, basic_deposit, basic_monthly_rent,
                    rental_condition_collected_at, rental_condition_source)
                VALUES (?, '59', 59.9, 9000000, 990000, CURRENT_TIMESTAMP, 'MYHOME')""", building);
        applicationPeriod("2020-01-01", "2099-12-31");

        buildings("", "두꺼비빌", "을지로 30").andExpect(jsonPath(DUKKEOBI + ".exclusiveAreaMax").value(29.8))
                .andExpect(jsonPath(DUKKEOBI + ".depositMax").value(2100000));
        buildings("minDeposit=9000000");
        detail(building).andExpect(jsonPath("$.data.depositMax").value(2100000));

        applicationPeriod("2020-01-01", "2020-01-02");
        buildings("minDeposit=9000000", "두꺼비빌").andExpect(jsonPath(DUKKEOBI + ".exclusiveAreaMax").value(59.9));
        detail(building).andExpect(jsonPath("$.data.depositMax").value(9000000));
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
        detail(building("두꺼비빌")).andExpect(jsonPath("$.data.currentHomes").doesNotExist());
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

    @Test
    void 이미_등록된_건물은_주소에_구를_빼고_적었어도_찾고_새_건물로_저장하지_않는다() throws Exception {
        byte[] list = XlsxFixture.sheet().row("주소", "호", "임대보증금").row("경기도 화성시 동탄대로 10", 201, 1000000).bytes();
        ObjectNode request = request(list);
        save(request).andExpect(status().isOk());
        flushAndClear();
        request.put("version", version());
        ((ObjectNode) request.at("/buildings/0/address")).put("roadAddress", "경기도 화성시 동탄구 동탄대로 10")
                .put("cityCountyDistrictCode", "41597");
        save(request).andExpect(status().isConflict()).andExpect(jsonPath("$.message", containsString("이미 등록된 건물")));

        JsonNode found = data(preview(XlsxFixture.sheet().row("주소", "호", "임대보증금")
                .row("경기도 화성시 동탄구 동탄대로 10", 201, 1000000).row("경기도 수원시 동탄대로 10", 201, 1000000).bytes()));
        assertThat(found.at("/buildings/0/registered")).hasSize(1);
        assertThat(found.at("/buildings/1/registered")).as("도로명이 같아도 다른 시의 건물이다").isEmpty();
    }

    private static byte[] groupedList() {
        return XlsxFixture.sheet().row(null, null, null, null, "1순위", null, "2순위", null)
                .row("주택군", "주소", "호", "전용면적", "임대보증금", "월임대료", "임대보증금", "월임대료")
                .row("서울 중구", "서울특별시 중구 세종대로 110 (태평로1가, 두꺼비빌)", 201, 19.8, 1000000, 150000, 2000000, 180000)
                .row("서울 중구", "서울특별시 중구 세종대로 110 (태평로1가, 두꺼비빌)", 302, 29.8, 1100000, 160000, 2100000, 190000)
                .row("서울 중구", "서울특별시 중구 을지로 30", 101, 39.8, 1200000, 170000, 2200000, 200000)
                .merge("E1:F1").merge("G1:H1").bytes();
    }

    /** 관리자가 올린 파일을 읽어 저장 요청을 만든다. */
    private ObjectNode request(byte[] file) throws Exception {
        return request(data(preview(file)));
    }

    private ResultActions preview(byte[] file) throws Exception {
        return mvc.perform(multipart("/api/admin/announcements/{id}/homes/preview", announcementId)
                .file(new MockMultipartFile("file", "목록.xlsx", null, file)).with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(status().isOk());
    }

    /** 미리보기 결과로 저장 요청을 만든다. 등록된 건물이 있으면 그 단지를, 없으면 새 건물을 고른다. */
    private ObjectNode request(JsonNode preview) {
        ObjectNode request = json.createObjectNode();
        request.put("version", preview.get("version").asLong());
        request.put("publish", false);
        request.set("list", preview.get("list"));
        var reserves = request.putArray("reserveCounts");
        preview.get("groups").forEach(group -> reserves.add(group.get("reserveCount")));
        var buildings = request.putArray("buildings");
        for (int index = 0; index < preview.get("list").get("buildings").size(); index++) {
            JsonNode read = preview.get("list").get("buildings").get(index);
            ObjectNode building = buildings.addObject();
            JsonNode registered = preview.get("buildings").get(index).get("registered");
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

    private void attached(byte[] file) {
        doAnswer(call -> {
            TemporaryAttachment content = new TemporaryAttachment(() -> { });
            content.append(ByteBuffer.wrap(file));
            return content;
        }).when(files).read(LIST_URL);
    }

    private ResultActions collected(long attachment) throws Exception {
        return mvc.perform(get("/api/admin/announcements/{id}/homes/attachments/{attachment}/preview", announcementId,
                attachment).with(user("admin").roles("ADMIN")));
    }

    /** LH 공급정보가 이 공고의 주택군 하나를 이렇게 답한다. */
    private void agencySupply(String group, int homes, int recruits) {
        querySource();
        doReturn(json.readTree("""
                [{"dsSch":[{"PAN_ID":"%s"}]},{"dsList01":[{"DNG_HS_ADR":"%s","LTR_SPL_RMNO":"%d","QUP_CNT":"%d"}]}]"""
                .formatted(PAN_ID, group, homes, recruits))).when(lh).supply(QUERY);
    }

    /** 상세를 수집해 조회 조건이 남아 있다. */
    private void querySource() {
        Instant at = Instant.parse("2026-12-01T00:00:00Z");
        SourceCollectionRecord record = SourceCollectionRecord.start(UUID.randomUUID(), null,
                CollectionSource.LH_ANNOUNCEMENT_DETAIL, QUERY.parameters(), at);
        record.complete(at, 1);
        entities.persist(record);
        LhAnnouncementQuerySource source = LhAnnouncementQuerySource.create(CollectionSource.LH_ANNOUNCEMENT_DETAIL, QUERY);
        source.replace(CollectionSource.LH_ANNOUNCEMENT_DETAIL, QUERY, "hash", QUERY.description(), QUERY.parameters(3), at,
                false, record);
        entities.persist(source);
        flushAndClear();
    }

    private ResultActions save(ObjectNode request) throws Exception {
        return mvc.perform(put("/api/admin/announcements/{id}/homes", announcementId).with(user("admin").roles("ADMIN"))
                .with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)));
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

    private static void lease(ObjectNode sheet) {
        sheet.withArray("leaseTerms").addObject().put("rentalDeposit", 1000000)
                .putArray("members").add(sheet.get("cells").get(0).get("key").asString());
    }

    private ResultActions trashBuilding(long id) throws Exception {
        long version = jdbc.queryForObject("SELECT version FROM housing_complexes WHERE id = ?", Long.class, id);
        ResultActions response = mvc.perform(delete("/api/admin/housing-complexes/" + id + "?version=" + version)
                .with(user("admin").roles("ADMIN")).with(csrf()));
        flushAndClear();
        return response;
    }

    private void applicationPeriod(String start, String end) {
        jdbc.update("UPDATE announcements SET application_start_date = ?::date, application_end_date = ?::date WHERE id = ?",
                start, end, announcementId);
        flushAndClear();
    }

    /** 매입임대 건물을 조건으로 찾아 목록과 지도가 같은 건물을 내는지 보고 목록 응답을 돌려준다. */
    private ResultActions buildings(String filters, String... names) throws Exception {
        String query = "?southWestLat=37.56&southWestLng=126.97&northEastLat=37.57&northEastLng=126.98&rentalTypes=PURCHASED_RENTAL&" + filters;
        mvc.perform(get("/api/v2/complexes/map" + query + "&zoom=18")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nodes[*].name", containsInAnyOrder(names)));
        return mvc.perform(get("/api/v1/complexes" + query)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[*].name", containsInAnyOrder(names)));
    }

    private ResultActions detail(long housingComplexId) throws Exception {
        return mvc.perform(get("/api/v1/complexes/{id}", housingComplexId)).andExpect(status().isOk());
    }

    private long building(String name) {
        return jdbc.queryForObject("SELECT id FROM housing_complexes WHERE name = ?", Long.class, name);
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
