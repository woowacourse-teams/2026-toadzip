package com.toadzip.backend.admin.controller;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.attachment.domain.AnnouncementAttachment;
import com.toadzip.backend.announcement.attachment.domain.AttachmentType;
import com.toadzip.backend.announcement.domain.AgencyAnnouncementSnapshot;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.supply.domain.SupplyRow;
import com.toadzip.backend.global.config.IntegrationTest;
import com.toadzip.backend.housing.domain.HousingTypeFixtures;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.user.domain.User;
import com.toadzip.backend.user.repository.UserRepository;
import com.toadzip.backend.writeownership.service.WriteOwnershipService;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@IntegrationTest
@Transactional
class AdminManagementIntegrationTest {

    @Autowired
    private UserRepository memberRepository;

    private String memberId() {
        var member = User.create(
                "google:permission-" + UUID.randomUUID(), LocalDateTime.now());
        return memberRepository.saveAndFlush(member).getId().toString();
    }

    @Autowired
    private WriteOwnershipService ownership;

    @BeforeEach
    void isolateOwnershipFromTestTransaction() {
        Mockito.doAnswer(invocation -> Mockito.mock(
                WriteOwnershipService.Execution.class)).when(ownership).acquire();
    }

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private HousingComplexRepository complexes;
    @Autowired private EntityManager entityManager;

    @Test
    void 단지_목록은_정제된_기본항목과_원천식별자를_반환한다() throws Exception {
        long id = createComplex();
        String identifier = getData("/api/admin/housing-complexes/" + id).get("sourceIdentifier").asText();

        mvc.perform(get("/api/admin/housing-complexes").param("keyword", identifier)
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].complex.sourceIdentifier").value(identifier))
                .andExpect(jsonPath("$.data.items[0].complex.completionDate").value("2020-06-30"))
                .andExpect(jsonPath("$.data.items[0].complex.totalHouseholdCount").value(0))
                .andExpect(jsonPath("$.data.items[0].complex.totalParkingCount").value(0))
                .andExpect(jsonPath("$.data.items[0].complex.heatingType").value("INDIVIDUAL"))
                .andExpect(jsonPath("$.data.items[0].complex.buildingType").value("APARTMENT"))
                .andExpect(jsonPath("$.data.items[0].complex.corridorType").value("STAIR"))
                .andExpect(jsonPath("$.data.items[0].complex.hasElevator").value(true))
                .andExpect(jsonPath("$.data.items[0].complex.moveOutCountLastYear").value(0))
                .andExpect(jsonPath("$.data.items[0].announcement").isEmpty())
                .andExpect(jsonPath("$.data.items[0].updatedAt").isEmpty());
    }

    @Test
    void 단지_목록은_미확인_기본항목을_null로_유지한다() throws Exception {
        long id = createComplex();
        entityManager.createNativeQuery("""
                UPDATE housing_complexes SET completion_date = NULL, heating_type = NULL,
                housing_type = NULL, corridor_type = NULL, elevator_installed = NULL,
                recent_one_year_move_out_count = NULL, admin_updated_at = '2026-10-03T01:00:00Z' WHERE id = :id
                """).setParameter("id", id).executeUpdate();
        entityManager.clear();

        mvc.perform(get("/api/admin/housing-complexes").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].complex.sourceIdentifier").isNotEmpty())
                .andExpect(jsonPath("$.data.items[0].complex.completionDate").isEmpty())
                .andExpect(jsonPath("$.data.items[0].complex.heatingType").isEmpty())
                .andExpect(jsonPath("$.data.items[0].complex.buildingType").isEmpty())
                .andExpect(jsonPath("$.data.items[0].complex.corridorType").isEmpty())
                .andExpect(jsonPath("$.data.items[0].complex.hasElevator").isEmpty())
                .andExpect(jsonPath("$.data.items[0].complex.moveOutCountLastYear").isEmpty())
                .andExpect(jsonPath("$.data.items[0].updatedAt").value("2026-10-03T01:00:00Z"));
    }

    @Test
    void 공고_목록은_공식원문과_정제된_모집유형_일정을_반환한다() throws Exception {
        long id = createAnnouncement(createComplex());
        String identifier = getData("/api/admin/announcements/" + id).get("sourceIdentifier").asText();

        mvc.perform(get("/api/admin/announcements").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].announcement.sourceIdentifier").value(identifier))
                .andExpect(jsonPath("$.data.items[0].announcement.originalUrl").value("https://example.com/notice"))
                .andExpect(jsonPath("$.data.items[0].announcement.recruitmentType").value("NEW"))
                .andExpect(jsonPath("$.data.items[0].announcement.publicationType").value("ORIGINAL"))
                .andExpect(jsonPath("$.data.items[0].announcement.origin").value("ADMIN_ENTRY"))
                .andExpect(jsonPath("$.data.items[0].announcement.supplyOwner").value("ANNOUNCEMENT_DOCUMENT"))
                .andExpect(jsonPath("$.data.items[0].announcement.postedDate").value("2026-09-01"))
                .andExpect(jsonPath("$.data.items[0].announcement.applicationStartDate").value("2026-09-10"))
                .andExpect(jsonPath("$.data.items[0].announcement.applicationEndDate").value("2026-09-20"))
                .andExpect(jsonPath("$.data.items[0].announcement.winnerAnnouncementDate").value("2026-10-01"))
                .andExpect(jsonPath("$.data.items[0].complex").isEmpty())
                .andExpect(jsonPath("$.data.items[0].updatedAt").isEmpty());
    }

    @Test
    void 공고_상세는_연결된_첨부파일을_표시순서로_반환한다() throws Exception {
        long id = createAnnouncement(createComplex());
        var announcement = entityManager.find(Announcement.class, id);
        entityManager.persist(AnnouncementAttachment.create(
                announcement, "참고.pdf", AttachmentType.REFERENCE,
                "https://example.com/reference.pdf", 1));
        entityManager.persist(AnnouncementAttachment.create(
                announcement, "공고문.pdf", AttachmentType.ANNOUNCEMENT,
                "https://example.com/notice.pdf", 0));
        entityManager.flush();

        mvc.perform(get("/api/admin/announcements/" + id).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attachments[0].attachmentId").isNumber())
                .andExpect(jsonPath("$.data.attachments[0].fileName").value("공고문.pdf"))
                .andExpect(jsonPath("$.data.attachments[0].fileType").value("ANNOUNCEMENT"))
                .andExpect(jsonPath("$.data.attachments[0].fileUrl").value("https://example.com/notice.pdf"))
                .andExpect(jsonPath("$.data.attachments[1].fileName").value("참고.pdf"));
        mvc.perform(get("/api/admin/announcements/" + id).with(user(memberId()).roles("USER")))
                .andExpect(status().isForbidden());
    }

    @Test
    void 단지_상세의_연결공고에도_같은_기본항목을_반환한다() throws Exception {
        long complexId = createComplex();
        long announcementId = createAnnouncement(complexId);
        String identifier = getData("/api/admin/announcements/" + announcementId).get("sourceIdentifier").asText();

        mvc.perform(get("/api/admin/housing-complexes/" + complexId).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.announcements[0].id").value(announcementId))
                .andExpect(jsonPath("$.data.announcements[0].announcement.sourceIdentifier").value(identifier))
                .andExpect(jsonPath("$.data.announcements[0].announcement.originalUrl")
                        .value("https://example.com/notice"))
                .andExpect(jsonPath("$.data.announcements[0].announcement.recruitmentType").value("NEW"))
                .andExpect(jsonPath("$.data.announcements[0].announcement.publicationType").value("ORIGINAL"))
                .andExpect(jsonPath("$.data.announcements[0].announcement.origin").value("ADMIN_ENTRY"))
                .andExpect(jsonPath("$.data.announcements[0].announcement.supplyOwner").value("ANNOUNCEMENT_DOCUMENT"))
                .andExpect(jsonPath("$.data.announcements[0].announcement.postedDate").value("2026-09-01"))
                .andExpect(jsonPath("$.data.announcements[0].announcement.applicationStartDate").value("2026-09-10"))
                .andExpect(jsonPath("$.data.announcements[0].announcement.applicationEndDate").value("2026-09-20"))
                .andExpect(jsonPath("$.data.announcements[0].announcement.winnerAnnouncementDate").value("2026-10-01"))
                .andExpect(jsonPath("$.data.announcements[0].complex").isEmpty());
    }

    @Test
    void 수정과_휴지통_복구는_이력을_남기고_기존_버전의_덮어쓰기를_거부한다() throws Exception {
        long id = createComplex();
        String path = "/api/admin/housing-complexes/" + id;
        var data = (ObjectNode) getData(path).get("data");
        data.put("name", "관리자가 수정한 단지");
        mvc.perform(put(path).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(data.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.summary.modified").value(true));
        mvc.perform(put(path).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(data.toString()))
                .andExpect(status().isConflict());
        long version = getData(path).get("data").get("version").asLong();
        mvc.perform(delete(path).param("version", String.valueOf(version))
                        .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/complexes/" + id)).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/housing-complexes").param("deleted", "true")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(jsonPath("$.data.items[0].id").value(id));
        long deletedVersion = getData(path).get("data").get("version").asLong();
        mvc.perform(post(path + "/restore").param("version", String.valueOf(deletedVersion))
                        .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(path + "/changes").with(user("admin").roles("ADMIN")))
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].action").value("RESTORE"));
    }

    @Test
    void 주소와_공급유형과_단지명이_같은_단지가_되는_수정과_복구는_거절한다() throws Exception {
        long first = createComplex();
        long second = createComplex("두꺼비 행복주택 주거복지동");
        String firstPath = "/api/admin/housing-complexes/" + first;
        String secondPath = "/api/admin/housing-complexes/" + second;

        // 다른 단지와 같은 이름(띄어쓰기만 다름)으로는 고칠 수 없고 값은 그대로다.
        var renamed = (ObjectNode) getData(secondPath).get("data");
        renamed.put("name", "두꺼비  행복주택");
        mvc.perform(put(secondPath).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(renamed.toString()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("같은 주소·공급유형에 같은 이름의 단지가 이미 있습니다."));
        assertThat(getData(secondPath).get("data").get("name").asText()).isEqualTo("두꺼비 행복주택 주거복지동");
        // 이름은 그대로 두고 공급유형만 바꿔 다른 단지와 같아지는 수정도 거절한다.
        long national = json.readTree(mvc.perform(post("/api/admin/housing-complexes")
                        .with(user("admin").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(complexRequest().replace("HAPPY_HOUSING", "NATIONAL_RENTAL")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .get("data").get("housingComplexId").asLong();
        var retyped = (ObjectNode) getData("/api/admin/housing-complexes/" + national).get("data");
        retyped.put("rentalType", "HAPPY_HOUSING");
        mvc.perform(put("/api/admin/housing-complexes/" + national).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(retyped.toString()))
                .andExpect(status().isConflict());
        // 자기 이름 그대로 다른 값만 고치는 수정은 자기 자신과 겹치지 않는다.
        var recounted = (ObjectNode) getData(firstPath).get("data");
        recounted.put("totalHouseholdCount", 77);
        mvc.perform(put(firstPath).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(recounted.toString()))
                .andExpect(status().isOk());

        // 휴지통 단지와는 겹쳐도 되지만, 그 단지를 복구하면 겹치므로 복구를 거절한다.
        mvc.perform(delete(firstPath).param("version", getData(firstPath).get("data").get("version").asText())
                .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(put(secondPath).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(renamed.toString()))
                .andExpect(status().isOk());
        mvc.perform(post(firstPath + "/restore").param("version", getData(firstPath).get("data").get("version").asText())
                        .with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("같은 주소·공급유형에 같은 이름의 단지가 이미 있습니다."));
        assertThat(getData(firstPath).get("summary").get("deleted").asBoolean()).isTrue();
    }

    @Test
    void 일반사용자와_CSRF_없는_수정은_거부한다() throws Exception {
        mvc.perform(get("/api/admin/housing-complexes")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/housing-complexes").with(user(memberId()).roles("USER")))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/admin/housing-complexes/1").param("version", "0")
                .with(user("admin").roles("ADMIN"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/housing-complexes").param("page", "-1")
                .with(user("admin").roles("ADMIN"))).andExpect(status().isBadRequest());
    }

    @Test
    void 검색은_이름_주소_필터와_페이지를_적용한다() throws Exception {
        long id = createComplex(); createComplex("두꺼비 행복주택 2단지");
        String identifier = getData("/api/admin/housing-complexes/" + id).get("sourceIdentifier").asText();
        mvc.perform(get("/api/admin/housing-complexes").param("keyword", "ADMIN_ENTRY")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items.length()").value(0));
        mvc.perform(get("/api/admin/housing-complexes").param("keyword", identifier)
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].id").value(id));
        mvc.perform(get("/api/admin/housing-complexes").param("keyword", "세종대로")
                        .param("provider", "LH").param("rental", "HAPPY_HOUSING").param("size", "1")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.hasNext").value(true));
        mvc.perform(get("/api/admin/housing-complexes").param("keyword", "%")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items.length()").value(0));
    }

    @Test
    void 단지명_검색은_공고문_블록_표기가_달라도_같은_블록을_찾는다() throws Exception {
        long id = createComplex();
        entityManager.createNativeQuery("UPDATE housing_complexes SET name = '화성동탄2 A63블록' WHERE id = :id")
                .setParameter("id", id).executeUpdate();
        for (String keyword : List.of("동탄2 A63BL", "A-63", "a63블럭")) {
            mvc.perform(get("/api/admin/housing-complexes").param("keyword", keyword).with(user("admin").roles("ADMIN")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.items.length()").value(1))
                    .andExpect(jsonPath("$.data.items[0].id").value(id));
        }
        mvc.perform(get("/api/admin/housing-complexes").param("keyword", "동탄2 A64BL").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items.length()").value(0));
    }


    @Test
    void 공고_수정은_재정제에도_유지되고_상세는_공급표를_보이며_공급표가_가리키는_단지_삭제를_막는다() throws Exception {
        long complexId = createComplex();
        long announcementId = createAnnouncement(complexId);
        String path = "/api/admin/announcements/" + announcementId;
        var values = (ObjectNode) getData(path).get("data");
        values.put("name", "검토한 모집 공고");
        mvc.perform(put(path).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(values.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.summary.name").value("검토한 모집 공고"));
        // 관리자 상세의 공급정보는 공고 공급표다. 옛 공급행·공급대상 목록은 없다.
        var detail = getData(path);
        assertThat(detail.has("supplyRows")).isFalse();
        assertThat(detail.has("supplyTargets")).isFalse();
        var type = detail.get("supplySheet").get("housingTypes").get(0);
        long rowId = type.get("id").asLong();
        assertThat(type.get("key").asText()).isEqualTo("row:" + rowId);
        assertThat(type.get("name").asText()).isEqualTo("36A");
        assertThat(type.get("housingComplexId").asLong()).isEqualTo(complexId);
        var cell = detail.get("supplySheet").get("cells").get(0);
        assertThat(cell.get("key").asText()).isEqualTo("cell:" + cell.get("id").asLong());
        assertThat(cell.get("housingType").asText()).isEqualTo("row:" + rowId);
        assertThat(detail.get("supplySheet").get("quotas").get(0).get("count").asInt()).isEqualTo(5);
        mvc.perform(delete("/api/admin/housing-complexes/" + complexId).param("version", "0")
                        .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isConflict());
        var announcement = entityManager.find(SupplyRow.class, rowId).getAnnouncement();
        assertThat(announcement.observeSource(new AgencyAnnouncementSnapshot("수집 공고명", null, null, null, null,
                null, "수집 이유", List.of()), false)).isFalse();
    }

    @Test
    void 원천_변경_확인을_마치면_표시를_내리고_그때_본_원천_지문을_남기며_다시_확인하면_거절한다() throws Exception {
        long id = createAnnouncement(createComplex());
        String path = "/api/admin/announcements/" + id;
        entityManager.createNativeQuery("""
                UPDATE announcements SET source_review_required = true, source_fingerprint = 'observed' WHERE id = :id
                """).setParameter("id", id).executeUpdate();
        entityManager.clear();
        long version = getData(path).get("data").get("version").asLong();

        mvc.perform(post(path + "/source-review/acknowledge").param("version", String.valueOf(version + 1))
                        .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isConflict());
        mvc.perform(post(path + "/source-review/acknowledge").param("version", String.valueOf(version))
                        .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isNoContent());

        assertThat(getData(path).get("summary").get("reviewRequired").asBoolean()).isFalse();
        assertThat(entityManager.createNativeQuery(
                "SELECT source_review_acknowledged_fingerprint FROM announcements WHERE id = :id")
                .setParameter("id", id).getSingleResult()).isEqualTo("observed");
        mvc.perform(get(path + "/changes").with(user("admin").roles("ADMIN")))
                .andExpect(jsonPath("$.data[0].action").value("SOURCE_REVIEW_ACKNOWLEDGE"));
        long acknowledged = getData(path).get("data").get("version").asLong();
        mvc.perform(post(path + "/source-review/acknowledge").param("version", String.valueOf(acknowledged))
                        .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADMIN_DATA_CONFLICT"))
                .andExpect(jsonPath("$.message").value("확인할 원천 변경이 없습니다."));
    }

    @Test
    void 공고_휴지통은_공개_조회에서_제외하고_단지_복구_순서를_보호한다() throws Exception {
        long complexId = createComplex();
        long id = createAnnouncement(complexId);
        String path = "/api/admin/announcements/" + id;
        mvc.perform(delete(path).param("version", "0").with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/announcements/" + id)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/admin/housing-complexes/" + complexId).param("version", "0")
                .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(post(path + "/restore").param("version", "1")
                .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADMIN_DATA_TRASHED"));
        mvc.perform(post("/api/admin/housing-complexes/" + complexId + "/restore").param("version", "1")
                .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(post(path + "/restore").param("version", "1")
                .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/announcements/" + id)).andExpect(status().isOk());
    }

    @Test
    void 이전_공고가_휴지통에_있으면_정정공고를_복구하지_않는다() throws Exception {
        long complexId = createComplex();
        long previousId = createAnnouncement(complexId);
        long correctionId = createAnnouncement(complexId);
        entityManager.flush();
        entityManager.createNativeQuery("UPDATE announcements SET previous_announcement_id = :previous WHERE id = :id")
                .setParameter("previous", previousId).setParameter("id", correctionId).executeUpdate();
        entityManager.clear();
        String correction = "/api/admin/announcements/" + correctionId;
        mvc.perform(delete(correction).param("version", "0").with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/admin/announcements/" + previousId).param("version", "0")
                .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isNoContent());
        // 이전 공고를 지연 로딩 프록시로 읽는 실제 요청과 같게, 영속성 컨텍스트를 비운 뒤 복구한다.
        entityManager.flush();
        entityManager.clear();

        mvc.perform(post(correction + "/restore").param("version", "1")
                        .with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADMIN_DATA_TRASHED"));
        assertThat(getData(correction).get("summary").get("deleted").asBoolean()).isTrue();
    }

    @Test
    void 공급행을_모두_제외해_공개_연결에서_빠진_단지도_휴지통과_복구_순서를_보호한다() throws Exception {
        long complexId = createComplex();
        long id = createAnnouncement(complexId);
        entityManager.flush();
        entityManager.createNativeQuery(
                "UPDATE supply_rows SET admin_excluded = true WHERE announcement_id = :id")
                .setParameter("id", id).executeUpdate();
        // 공고 단지가 이 단지를 가리키는 한 공개 화면에 안 보여도 단지를 휴지통에 넣을 수 없다.
        mvc.perform(delete("/api/admin/housing-complexes/" + complexId).param("version", "0")
                .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isConflict());

        String path = "/api/admin/announcements/" + id;
        mvc.perform(delete(path).param("version", "0").with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/admin/housing-complexes/" + complexId).param("version", "0")
                .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(post(path + "/restore").param("version", "1")
                .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isConflict());
    }

    @Test
    void 접수일정_변경도_버전과_공식_근거를_검증하고_이력을_남긴다() throws Exception {
        long id = createAnnouncement(createComplex());
        String path = "/api/admin/announcements/" + id;
        String request = """
                {"schedules":[{"state":"CONFIRMED","startDate":"2026-09-20","endDate":"2026-09-30",
                "sourceUrl":"https://example.com/notice","sourcePage":3}]}
                """;
        mvc.perform(put(path + "/application-schedules").param("version", "0")
                .with(user("admin").roles("ADMIN")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isNoContent());
        mvc.perform(put(path + "/application-schedules").param("version", "0")
                .with(user("admin").roles("ADMIN")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isConflict());
        mvc.perform(get(path).with(user("admin").roles("ADMIN")))
                .andExpect(jsonPath("$.data.schedules[0].sourcePage").value(3));
        mvc.perform(get(path + "/changes").with(user("admin").roles("ADMIN")))
                .andExpect(jsonPath("$.data[0].action").value("UPDATE_SCHEDULE"));
    }

    private long createAnnouncement(long complexId) throws Exception {
        return createAnnouncement(complexId, "\"2026-10-01\"");
    }

    /** winnerAnnouncementDate는 JSON 값 그대로(날짜 글자는 따옴표 포함, 없으면 null)다. */
    private long createAnnouncement(long complexId, String winnerAnnouncementDate) throws Exception {
        String request = """
                {"housingComplexId":%d,"name":"관리 테스트 공고","rentalType":"HAPPY_HOUSING",
                "recruitmentType":"NEW","agencyCode":"LH","postedDate":"2026-09-01",
                "applicationStartDate":"2026-09-10","applicationEndDate":"2026-09-20",
                "winnerAnnouncementDate":%s,"originalUrl":"https://example.com/notice",
                "receptionPlaces": [{"name":"LH","method":"ONLINE","contact":"1600-1004"}],
                "supplyRow":{"sourceComplexName":"테스트 단지","sourceHousingTypeName":"36A",
                "supplyPnu":"1114010100100010000","supplyCategory":"NEW_SUPPLY","totalSupplyHouseholdCount":5}}
                """.formatted(complexId, winnerAnnouncementDate);
        var result = mvc.perform(post("/api/admin/announcements").with(user("admin").roles("ADMIN"))
                .with(csrf()).contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isCreated()).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("data").get("announcementId").asLong();
    }

    @Test
    void 장기전세_단지를_목록과_상세에서_조회하고_수정한다() throws Exception {
        long id = createComplex();
        entityManager.createNativeQuery("UPDATE housing_complexes SET supply_type = 'LONG_TERM_JEONSE' WHERE id = :id")
                .setParameter("id", id).executeUpdate();
        entityManager.clear();
        mvc.perform(get("/api/admin/housing-complexes").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].rental").value("LONG_TERM_JEONSE"));
        var detail = getData("/api/admin/housing-complexes/" + id);
        mvc.perform(put("/api/admin/housing-complexes/" + id).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(detail.get("data").toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.data.rentalType").value("LONG_TERM_JEONSE"));
    }

    @Test
    void 단지와_공고는_등록시각_최신순으로_전체_페이지를_반환한다() throws Exception {
        long olderId = createComplex();
        long newerId = createComplex("두꺼비 행복주택 2단지");
        long announcementId = createAnnouncement(olderId);
        createAnnouncement(newerId);
        for (String table : List.of("housing_complexes", "announcements")) {
            long id = table.equals("housing_complexes") ? olderId : announcementId;
            entityManager.createNativeQuery("UPDATE " + table + " SET created_at = '2026-01-01T00:00:00Z'")
                    .executeUpdate();
            entityManager.createNativeQuery("UPDATE " + table + " SET created_at = '2026-02-01T00:00:00Z' WHERE id = :id")
                    .setParameter("id", id).executeUpdate();
            entityManager.clear();
            String path = table.equals("housing_complexes") ? "/api/admin/housing-complexes" : "/api/admin/announcements";
            mvc.perform(get(path).param("size", "1").with(user("admin").roles("ADMIN")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].id").value(id))
                    .andExpect(jsonPath("$.data.totalPages").value(2))
                    .andExpect(jsonPath("$.data.totalElements").value(2));
            mvc.perform(get(path).param("size", "1").param("page", "1").with(user("admin").roles("ADMIN")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.hasNext").value(false))
                    .andExpect(jsonPath("$.data.totalPages").value(2));
            mvc.perform(get(path).param("keyword", "없는검색결과").with(user("admin").roles("ADMIN")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalPages").value(0))
                    .andExpect(jsonPath("$.data.totalElements").value(0));
        }
    }

    private long createComplex() throws Exception {
        return createComplex("두꺼비 행복주택");
    }

    /** 같은 주소·공급유형의 단지는 이름이 달라야 하므로, 한 테스트에서 둘째 단지는 다른 이름으로 만든다. */
    private long createComplex(String name) throws Exception {
        var result = mvc.perform(post("/api/admin/housing-complexes")
                .with(user("admin").roles("ADMIN")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(complexRequest().replace("두꺼비 행복주택", name)))
                .andExpect(status().isCreated()).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("data").get("housingComplexId").asLong();
    }

    @Test
    void 주택형_수정은_단지_버전을_갱신하고_이력을_남긴다() throws Exception {
        long id = createComplex();
        long typeId = createHousingType(id);
        String path = "/api/admin/housing-complexes/" + id;
        long version = getData(path).get("data").get("version").asLong();
        String body = """
                {"version": %d, "name": "59B", "exclusiveArea": 59.1234, "householdCount": 0}
                """.formatted(version);
        mvc.perform(put(path + "/housing-types/" + typeId).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.housingTypes[0].name").value("59B"))
                .andExpect(jsonPath("$.data.housingTypes[0].exclusiveArea").value(59.1234))
                .andExpect(jsonPath("$.data.housingTypes[0].householdCount").value(0));
        assertThat(getData(path).get("data").get("version").asLong()).isGreaterThan(version);
        mvc.perform(put(path + "/housing-types/" + typeId).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
        mvc.perform(get(path + "/changes").with(user("admin").roles("ADMIN")))
                .andExpect(jsonPath("$.data[0].action").value("UPDATE_HOUSING_TYPE"))
                .andExpect(jsonPath("$.data[0].beforeValue").value(Matchers.containsString("46A")))
                .andExpect(jsonPath("$.data[0].afterValue").value(Matchers.containsString("59B")));
    }

    @Test
    void 관리자는_원천이_없는_단지에_주택형을_추가하고_같은_이름은_거절한다() throws Exception {
        long id = createComplex();
        String path = "/api/admin/housing-complexes/" + id;
        long version = getData(path).get("data").get("version").asLong();
        String body = """
                {"version": %d, "name": "16A", "exclusiveArea": 16.37, "supplyArea": 27.6384}
                """.formatted(version);
        mvc.perform(post(path + "/housing-types").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.housingTypes[0].name").value("16A"))
                .andExpect(jsonPath("$.data.housingTypes[0].exclusiveArea").value(16.37));
        long next = getData(path).get("data").get("version").asLong();
        assertThat(next).isGreaterThan(version);
        mvc.perform(post(path + "/housing-types").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body.replace(String.valueOf(version), String.valueOf(next))))
                .andExpect(status().isConflict());
        // 공백·대소문자만 다른 이름도 같은 주택타입이다.
        mvc.perform(post(path + "/housing-types").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body.replace(String.valueOf(version), String.valueOf(next))
                                .replace("16A", "16 a")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("이 단지에 같은 이름")));
        // 단지 주택타입은 공고문 표기 이름으로 나누므로 같은 전용면적이어도 이름이 다르면 추가한다(59B-1·59D-1).
        mvc.perform(post(path + "/housing-types").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body.replace(String.valueOf(version), String.valueOf(next))
                                .replace("16A", "16B").replace("16.37", "16.3700")))
                .andExpect(status().isOk());
        mvc.perform(get(path + "/changes").with(user("admin").roles("ADMIN")))
                .andExpect(jsonPath("$.data[0].action").value("CREATE_HOUSING_TYPE"));
    }

    @Test
    void PDF_보정이_공고문_값으로_만든_주택형은_관리자_수정으로_보호하지_않는다() throws Exception {
        long id = createComplex();
        String path = "/api/admin/housing-complexes/" + id;
        long version = getData(path).get("data").get("version").asLong();
        mvc.perform(post(path + "/housing-types").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"version": %d, "name": "059.6300A", "exclusiveArea": 59.63, "supplyArea": 78.9091,
                                 "householdCount": 198, "fromAnnouncement": true}
                                """.formatted(version)))
                .andExpect(status().isOk());
        long next = getData(path).get("data").get("version").asLong();
        mvc.perform(post(path + "/housing-types").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"version": %d, "name": "74A", "exclusiveArea": 74.5, "householdCount": 35,
                                 "fromAnnouncement": false}
                                """.formatted(next)))
                .andExpect(status().isOk());
        long last = getData(path).get("data").get("version").asLong();
        mvc.perform(post(path + "/housing-types").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"version": %d, "name": "84A", "exclusiveArea": 84.5}
                                """.formatted(last)))
                .andExpect(status().isOk());

        List<Object[]> flags = entityManager.createNativeQuery("""
                SELECT name, admin_modified, name_admin_modified, household_count_admin_modified, total_household_count
                FROM housing_types WHERE housing_complex_id = :id ORDER BY exclusive_area
                """).setParameter("id", id).getResultList();
        assertThat(flags).hasSize(3);
        assertThat(flags.get(0)).containsExactly("059.6300A", false, false, false, 198);
        assertThat(flags.get(1)).containsExactly("74A", true, true, true, 35);
        assertThat(flags.get(2)).containsExactly("84A", true, true, false, null);
    }

    @Test
    void 주택형_수정은_소속단지와_권한과_입력값을_검증한다() throws Exception {
        long id = createComplex();
        long otherId = createComplex("두꺼비 행복주택 2단지");
        long typeId = createHousingType(id);
        String path = "/api/admin/housing-complexes/" + id + "/housing-types/" + typeId;
        long version = getData("/api/admin/housing-complexes/" + id).get("data").get("version").asLong();
        String body = """
                {"version": %d, "name": "59B", "exclusiveArea": 59.5, "householdCount": null}
                """.formatted(version);
        mvc.perform(put(path).with(user(memberId()).roles("USER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(put(path).with(user("admin").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(put("/api/admin/housing-complexes/" + otherId + "/housing-types/" + typeId)
                        .with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        for (String invalid : List.of(body.replace("59.5", "-1"),
                body.replace("59.5", "59.12345"), body.replace("59B", " "),
                body.replace("null", "-1"))) {
            mvc.perform(put(path).with(user("admin").roles("ADMIN")).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(invalid))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(put(path).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.housingTypes[0].householdCount").isEmpty());
        long currentVersion = getData("/api/admin/housing-complexes/" + id).get("data").get("version").asLong();
        mvc.perform(delete("/api/admin/housing-complexes/" + id).param("version", String.valueOf(currentVersion))
                        .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isNoContent());
        long deletedVersion = getData("/api/admin/housing-complexes/" + id).get("data").get("version").asLong();
        mvc.perform(put(path).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("\"version\": " + version, "\"version\": " + deletedVersion)))
                .andExpect(status().isConflict());
    }

    @Test
    void 주택형_휴지통은_공개_조회에서_빼고_기록과_복구를_보존한다() throws Exception {
        long id = createComplex();
        long typeId = createHousingType(id);
        String path = "/api/admin/housing-complexes/" + id;
        String typePath = path + "/housing-types/" + typeId;
        long version = getData(path).get("data").get("version").asLong();
        mvc.perform(delete(typePath).param("version", String.valueOf(version))
                        .with(user(memberId()).roles("USER")).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(delete(typePath).param("version", String.valueOf(version))
                        .with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.housingTypes[0].id").value(typeId))
                .andExpect(jsonPath("$.data.housingTypes[0].deleted").value(true));
        mvc.perform(delete(typePath).param("version", String.valueOf(version))
                        .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isConflict());
        mvc.perform(get("/api/v1/complexes/" + id))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.housingTypes").isEmpty());
        long deletedVersion = getData(path).get("data").get("version").asLong();
        mvc.perform(put(typePath).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"version": %d, "name": "59B", "exclusiveArea": 59.5, "householdCount": null}
                                """.formatted(deletedVersion))).andExpect(status().isConflict());
        mvc.perform(post(typePath + "/restore").param("version", String.valueOf(deletedVersion))
                        .with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.housingTypes[0].deleted").value(false));
        mvc.perform(get("/api/v1/complexes/" + id)).andExpect(jsonPath("$.data.housingTypes[0].name").value("46A"));
        mvc.perform(get(path + "/changes").with(user("admin").roles("ADMIN")))
                .andExpect(jsonPath("$.data[0].action").value("RESTORE_HOUSING_TYPE"))
                .andExpect(jsonPath("$.data[0].beforeValue").value(Matchers.containsString("\"deleted\":true")))
                .andExpect(jsonPath("$.data[0].afterValue").value(Matchers.containsString("\"deleted\":false")))
                .andExpect(jsonPath("$.data[1].action").value("DELETE_HOUSING_TYPE"))
                .andExpect(jsonPath("$.data[1].beforeValue").value(Matchers.containsString("\"deleted\":false")))
                .andExpect(jsonPath("$.data[1].afterValue").value(Matchers.containsString("\"deleted\":true")));
    }

    @Test
    void 주택형_이름_수정과_복구는_같은_이름_주택형을_단지에_둘_만들지_않고_같은_면적은_막지_않는다() throws Exception {
        long id = createComplex();
        long first = createHousingType(id);
        var second = HousingTypeFixtures.createFromAnnouncement(complexes.findById(id).orElseThrow(), "TYPE-59-" + id, "59A", new BigDecimal("59.5"), null, null);
        entityManager.persist(second);
        entityManager.flush();
        String path = "/api/admin/housing-complexes/" + id;
        String secondPath = path + "/housing-types/" + second.getId();
        String body = """
                {"version": %d, "name": "%s", "exclusiveArea": %s, "householdCount": null}
                """;
        // 같은 전용면적(46.8)으로 바꾸는 것은 막지 않는다. 이름이 다르면 다른 주택타입이다.
        mvc.perform(put(secondPath).with(user("admin").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(getData(path).get("data").get("version").asLong(), "59A", "46.8000")))
                .andExpect(status().isOk());
        // 다른 주택형과 같은 이름으로는 바꾸지 않는다.
        mvc.perform(put(secondPath).with(user("admin").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(getData(path).get("data").get("version").asLong(), "46A형", "46.8")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("이 단지에 같은 이름")));

        mvc.perform(delete(path + "/housing-types/" + first).param("version", String.valueOf(getData(path).get("data").get("version").asLong()))
                .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isOk());
        mvc.perform(put(secondPath).with(user("admin").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(getData(path).get("data").get("version").asLong(), "46A", "46.8")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("휴지통에 같은 이름")));

        // 휴지통 주택형과 같은 이름의 주택형이 그사이 생겼으면 복구하지 않는다.
        var legacy = HousingTypeFixtures.createFromAnnouncement(complexes.findById(id).orElseThrow(), "TYPE-46A2-" + id, "46A", new BigDecimal("46.9"), null, null);
        entityManager.persist(legacy);
        entityManager.flush();
        mvc.perform(post(path + "/housing-types/" + first + "/restore").param("version", String.valueOf(getData(path).get("data").get("version").asLong()))
                        .with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("복구할 수 없습니다")));
        // 면적만 바꿔 숫자 형명이 다른 주택형과 같은 집이 되면(046.9700A를 46.9로 고치면 46.9의 46A와 같음) 막는다.
        var coded = HousingTypeFixtures.createFromAnnouncement(complexes.findById(id).orElseThrow(), "TYPE-CODED-" + id, "046.9700A", new BigDecimal("46.97"), null, null);
        entityManager.persist(coded);
        entityManager.flush();
        mvc.perform(put(path + "/housing-types/" + coded.getId()).with(user("admin").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(getData(path).get("data").get("version").asLong(), "046.9700A", "46.9")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("같은 이름")));
        // 이름·면적을 바꾸지 않는 수정(세대수)은 같은 이름 주택형이 겹친 기존 단지에서도 막지 않는다.
        mvc.perform(put(path + "/housing-types/" + legacy.getId()).with(user("admin").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(getData(path).get("data").get("version").asLong(), "46A", "46.9").replace("\"householdCount\": null", "\"householdCount\": 12")))
                .andExpect(status().isOk());
    }

    @Test
    void 공급행이_연결된_주택형은_휴지통으로_옮기지_않는다() throws Exception {
        long id = createComplex();
        long typeId = createHousingType(id);
        long announcementId = createAnnouncement(id);
        entityManager.createNativeQuery("UPDATE supply_rows SET housing_type_id = :typeId WHERE announcement_id = :id")
                .setParameter("typeId", typeId).setParameter("id", announcementId).executeUpdate();
        String path = "/api/admin/housing-complexes/" + id;
        long version = getData(path).get("data").get("version").asLong();
        mvc.perform(delete(path + "/housing-types/" + typeId).param("version", String.valueOf(version))
                        .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isConflict());
        assertThat(getData(path).get("housingTypes").get(0).get("deleted").asBoolean()).isFalse();
    }

    @Test
    void 휴지통_주택형은_수정하지_않고_휴지통_오류로_응답한다() throws Exception {
        long id = createComplex();
        long typeId = createHousingType(id);
        String path = "/api/admin/housing-complexes/" + id;
        long version = getData(path).get("data").get("version").asLong();
        mvc.perform(delete(path + "/housing-types/" + typeId).param("version", String.valueOf(version))
                .with(user("admin").roles("ADMIN")).with(csrf())).andExpect(status().isOk());
        long trashedVersion = getData(path).get("data").get("version").asLong();
        // 실제 요청처럼 휴지통 주택형을 DB에서 다시 읽게 영속성 컨텍스트를 비운다(주택형 조회는 휴지통을 거른다).
        entityManager.flush();
        entityManager.clear();

        mvc.perform(put(path + "/housing-types/" + typeId).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"version": %d, "name": "59B", "exclusiveArea": 46.8, "householdCount": 0}
                                """.formatted(trashedVersion)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADMIN_DATA_TRASHED"));
        assertThat(getData(path).get("housingTypes").get(0).get("name").asText()).isEqualTo("46A");
    }

    private long createHousingType(long complexId) {
        var type = HousingTypeFixtures.createFromAnnouncement(
                complexes.findById(complexId).orElseThrow(), "TYPE-" + complexId,
                "46A", new BigDecimal("46.8"), null, null);
        entityManager.persist(type);
        entityManager.flush();
        return type.getId();
    }

    /** 공고문이 당첨자를 '자격 검증 후 개별 안내'하는 공고는 관리자 등록과 기본정보 수정에서 당첨자 발표일을 비워 둔다. */
    @Test
    void 당첨자_발표일_없이_공고를_등록하고_비운_채로_수정한다() throws Exception {
        long id = createAnnouncement(createComplex(), "null");
        String path = "/api/admin/announcements/" + id;
        var data = (ObjectNode) getData(path).get("data");
        assertThat(data.get("winnerAnnouncementDate").isNull()).isTrue();
        data.put("name", "개별 안내 공고");
        mvc.perform(put(path).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(data.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.data.name").value("개별 안내 공고"))
                .andExpect(jsonPath("$.data.data.winnerAnnouncementDate").isEmpty());
    }

    @Test
    void 연락처가_미확인인_기존_공고도_수정하고_null을_보존한다() throws Exception {
        long id = createAnnouncement(createComplex());
        entityManager.createNativeQuery("UPDATE announcement_reception_places SET contact = NULL WHERE announcement_id = :id")
                .setParameter("id", id).executeUpdate();
        entityManager.clear();
        String path = "/api/admin/announcements/" + id;
        var data = (ObjectNode) getData(path).get("data");
        data.put("name", "단지 탭에서 수정한 공고");
        mvc.perform(put(path).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(data.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.data.name").value("단지 탭에서 수정한 공고"))
                .andExpect(jsonPath("$.data.data.receptionPlaces[0].contact").isEmpty());
        var updated = (ObjectNode) getData(path).get("data");
        ((ObjectNode) updated.get("receptionPlaces").get(0)).put("name", " ");
        mvc.perform(put(path).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(updated.toString()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 공고_접수처는_보낸_목록_순서대로_저장하고_줄이거나_순서를_바꿔도_그대로_반영한다() throws Exception {
        long id = createAnnouncement(createComplex());
        String path = "/api/admin/announcements/" + id;
        var data = (ObjectNode) getData(path).get("data");
        var places = data.putArray("receptionPlaces");
        places.addObject().put("name", "LH 청약플러스").put("method", "ONLINE").put("url", "https://apply.lh.or.kr");
        places.addObject().put("name", "견본주택").put("method", "VISIT").put("address", "서울시 1")
                .put("guidance", "인터넷 취약계층만 현장 접수");
        places.addObject().put("name", "지역본부").put("method", "VISIT").put("contact", "02-000-0000");
        mvc.perform(put(path).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(data.toString()))
                .andExpect(status().isOk());
        assertThat(receptionRows(id)).containsExactly("0|LH 청약플러스|ONLINE|null", "1|견본주택|VISIT|인터넷 취약계층만 현장 접수",
                "2|지역본부|VISIT|null");

        var reordered = (ObjectNode) getData(path).get("data");
        var kept = reordered.withArray("receptionPlaces");
        var visit = kept.get(1).deepCopy();
        kept.removeAll();
        kept.add(visit);
        kept.addObject().put("name", "LH 청약플러스").put("method", "ONLINE");
        mvc.perform(put(path).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(reordered.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.data.receptionPlaces.length()").value(2));
        entityManager.clear();
        assertThat(receptionRows(id)).containsExactly("0|견본주택|VISIT|인터넷 취약계층만 현장 접수", "1|LH 청약플러스|ONLINE|null");

        // 배포 전에 열린 화면은 접수처 하나를 receptionPlace로 보낸다. 무시하고 지우지 않고 한 곳으로 읽는다.
        var legacy = (ObjectNode) getData(path).get("data");
        legacy.remove("receptionPlaces");
        legacy.putObject("receptionPlace").put("name", "LH 청약센터").put("method", "ONLINE");
        mvc.perform(put(path).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(legacy.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.data.receptionPlace").doesNotExist());
        entityManager.clear();
        assertThat(receptionRows(id)).containsExactly("0|LH 청약센터|ONLINE|null");
    }

    private List<String> receptionRows(long id) {
        return ((List<?>) entityManager.createNativeQuery("""
                        SELECT display_order || '|' || name || '|' || method || '|' || COALESCE(guidance, 'null')
                        FROM announcement_reception_places WHERE announcement_id = :id ORDER BY display_order
                        """).setParameter("id", id).getResultList()).stream().map(String::valueOf).toList();
    }

    @Test
    void PDF_근거와_변경값을_같은_수정이력에_보존한다() throws Exception {
        for (String path : List.of("/api/admin/housing-complexes/" + createComplex(),
                "/api/admin/announcements/" + createAnnouncement(createComplex("두꺼비 행복주택 2단지")))) {
            var data = (ObjectNode) getData(path).get("data");
            String originalName = data.get("name").asText();
            data.put("name", "PDF 확인 이름");
            data.set("documentEvidence", json.readTree(documentEvidence()));
            mvc.perform(put(path).with(user("admin").roles("ADMIN")).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(data.toString()))
                    .andExpect(status().isOk());
            var history = getData(path + "/changes").get(0);
            var after = json.readTree(history.get("afterValue").asText());
            assertThat(after.get("name").asText()).isEqualTo("PDF 확인 이름");
            assertThat(after.get("documentEvidence").get("citations").get(0).get("page").asInt()).isEqualTo(2);
            assertThat(after.get("documentEvidence").get("sha256").asText()).isEqualTo("a".repeat(64));
            // 변경 전 값은 바꾸기 전에 뜬 값이고 이번 근거는 붙지 않는다.
            var before = json.readTree(history.get("beforeValue").asText());
            assertThat(before.get("name").asText()).isEqualTo(originalName);
            assertThat(before.path("documentEvidence").has("sha256")).isFalse();
            assertThat(history.get("actor").asText()).isEqualTo("admin");
        }
    }

    @Test
    void 잘못된_PDF_근거는_값과_이력을_변경하지_않는다() throws Exception {
        String path = "/api/admin/housing-complexes/" + createComplex();
        var data = (ObjectNode) getData(path).get("data");
        String before = data.toString();
        data.put("name", "잘못된 수정");
        for (String invalid : List.of(documentEvidence().replace("https://example.com/notice.pdf", "file:///tmp/a"),
                documentEvidence().replace("a".repeat(64), "bad-hash"),
                documentEvidence().replace("\"page\":2", "\"page\":0"),
                documentEvidence().replace("공고문에서 확인", " "),
                documentEvidence().replace("PDF 확인 이름", " "))) {
            data.set("documentEvidence", json.readTree(invalid));
            mvc.perform(put(path).with(user("admin").roles("ADMIN")).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(data.toString()))
                    .andExpect(status().isBadRequest());
        }
        assertThat(getData(path).get("data").toString()).isEqualTo(before);
        assertThat(getData(path + "/changes").size()).isZero();
    }

    private String documentEvidence() {
        return """
                {"sourceUrl":"https://example.com/notice.pdf","fileName":"공고.pdf","sha256":"%s",
                 "note":"공고문에서 확인","citations":[{"field":"name","page":2,"quote":"PDF 확인 이름"}]}
                """.formatted("a".repeat(64));
    }

    private JsonNode getData(String path) throws Exception {
        var result = mvc.perform(get(path).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("data");
    }
    private String complexRequest() {
        return """
                {
                  "name": "두꺼비 행복주택",
                  "rentalType": "HAPPY_HOUSING",
                  "agencyCode": "LH",
                  "address": {
                    "roadAddress": "서울특별시 중구 세종대로 110",
                    "pnu": "1114010100100010000",
                    "legalDongCode": "1114010100",
                    "provinceCode": "11",
                    "cityCountyDistrictCode": "11140",
                    "latitude": 37.566500,
                    "longitude": 126.978000
                  },
                  "totalHouseholdCount": 0,
                  "completionDate": "2020-06-30",
                  "heatingType": "INDIVIDUAL",
                  "buildingType": "APARTMENT",
                  "corridorType": "STAIR",
                  "hasElevator": true,
                  "totalParkingCount": 0,
                  "overviewImageUrl": "https://example.com/complex.png",
                  "moveOutCountLastYear": 0
                }
                """;
    }
}
