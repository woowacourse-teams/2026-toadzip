package com.toadzip.backend.announcement.registration.controller;

import static org.hamcrest.Matchers.hasItems;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.attachment.repository.AnnouncementAttachmentRepository;
import com.toadzip.backend.announcement.registration.repository.AdminAnnouncementImportRepository;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.schedule.repository.AnnouncementScheduleRepository;
import com.toadzip.backend.announcement.service.AnnouncementQueryService;
import com.toadzip.backend.announcement.supply.repository.SupplyRowRepository;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

@SpringBootTest(properties = {"spring.main.web-application-type=servlet",
        "app.notification.publisher-enabled=true", "app.notification.activation-at=2026-01-01T00:00:00Z"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminAnnouncementImportIntegrationTest {

    private static final String ENDPOINT = "/api/admin/announcement-imports";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AdminAnnouncementImportRepository importRepository;

    @Autowired
    private AnnouncementRepository announcementRepository;

    @Autowired
    private SupplyRowRepository supplyRowRepository;

    @Autowired
    private AnnouncementScheduleRepository scheduleRepository;

    @Autowired
    private AnnouncementQueryService announcementQueries;

    @Autowired
    private AnnouncementAttachmentRepository attachmentRepository;

    @Autowired
    private HousingComplexRepository housingComplexRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired private JdbcTemplate notificationJdbc;

    @BeforeEach
    void cleanDatabase() {
        notificationJdbc.update("DELETE FROM notification_outbox_events");
        importRepository.deleteAll();
        attachmentRepository.deleteAll();
        scheduleRepository.deleteAll();
        supplyRowRepository.deleteAll();
        jdbcTemplate.update("DELETE FROM announcement_complexes");
        announcementRepository.deleteAll();
        housingComplexRepository.deleteAll();
    }

    @Test
    void 검증은_후보를_반환하지만_데이터를_저장하지_않는다() throws Exception {
        HousingComplex complex = housingComplexRepository.save(createHousingComplex());

        mockMvc.perform(post(ENDPOINT + "/validate")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(importJson()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.registerable").value(true))
                .andExpect(jsonPath("$.data.supplyRows[0].status").value("AUTO_SELECTED"))
                .andExpect(jsonPath("$.data.supplyRows[0].suggestedHousingComplexId").value(complex.getId()));

        assertEquals(0, announcementRepository.count());
        assertEquals(0, importRepository.count());
    }

    @Test
    void 검토한_JSON은_공고와_모든_하위_데이터를_원자적으로_등록한다() throws Exception {
        HousingComplex complex = housingComplexRepository.save(createHousingComplex());

        mockMvc.perform(post(ENDPOINT)
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registrationJson(complex.getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.importId").isNumber())
                .andExpect(jsonPath("$.data.announcementId").isNumber())
                .andExpect(jsonPath("$.data.supplyRowCount").value(1))
                .andExpect(jsonPath("$.data.scheduleCount").value(1))
                .andExpect(jsonPath("$.data.attachmentCount").value(1))
                .andExpect(jsonPath("$.data.supplyTargetCount").value(1));

        assertEquals(1, announcementRepository.count());
        assertEquals(1, supplyRowRepository.count());
        assertEquals(1, scheduleRepository.count());
        assertEquals(1, attachmentRepository.count());
        assertEquals(1, importRepository.count());
        // 등록은 단지 주택형을 만들지 않는다(쓰기 잠금 없이 두는 근거, AdminWriteLockIntegrationTest).
        assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM housing_types WHERE housing_complex_id = ?",
                Integer.class, complex.getId()));
        // 공급행은 (공고, 단지명) 공고 단지에 들고, 그 공고 단지는 관리자가 고른 단지에 관리자 연결된다.
        assertEquals(List.of("두꺼비 행복주택:" + complex.getId() + ":ADMIN:admin"), jdbcTemplate.queryForList("""
                SELECT ac.source_complex_name || ':' || ac.housing_complex_id || ':' || ac.link_method || ':'
                    || ac.linked_by
                FROM supply_rows r JOIN announcement_complexes ac ON ac.id = r.announcement_complex_id
                """, String.class));
        assertEquals(1, notificationJdbc.queryForObject("SELECT count(*) FROM notification_outbox_events",
                Integer.class));
        // 접수처를 한 곳만 받던 예전 JSON의 receptionPlace는 첫 접수처로 저장한다.
        assertEquals(List.of("0|LH 청약플러스|ONLINE|1600-1004"), notificationJdbc.queryForList(
                "SELECT display_order || '|' || name || '|' || method || '|' || contact FROM announcement_reception_places",
                String.class));
        // 대상 모집수(10)가 공급행 모집수(20)보다 적으면 나머지 10은 공급행의 칸('청년'과 더한 '전체')이 함께 쓴다.
        long announcementId = announcementRepository.findAll().getFirst().getId();
        var detail = announcementQueries.getAnnouncement(announcementId);
        assertEquals(20, detail.supplyRows().getFirst().totalSupplyHouseholdCount());
        // '전체' 칸은 대상이 아니라 보이지 않고, 나머지 10은 청년 몫으로 읽히지 않고 공급행 모집수(20)에만 든다.
        assertEquals(List.of("청년|공고문 참조|10|5|10000000|200000|null"),
                detail.supplyRows().getFirst().targets().stream().map(target -> String.join("|", target.target(),
                        target.applicationCondition(), String.valueOf(target.supplyHouseholdCount()),
                        String.valueOf(target.waitlistCount()), String.valueOf(target.deposit()),
                        String.valueOf(target.monthlyRent()), String.valueOf(target.sharedSupplyHouseholdCount())))
                        .toList());
    }

    @Test
    void 공고_JSON에_선택_면적이_있으면_공통_주택형과_분리해_공급행에_보관한다() throws Exception {
        HousingComplex complex = housingComplexRepository.save(createHousingComplex());
        ObjectNode document = (ObjectNode) objectMapper.readTree(importJson());
        ((ObjectNode) document.path("supplyRows").get(0))
                .put("exclusiveArea", 36.5).put("supplyArea", 49.8);

        mockMvc.perform(post(ENDPOINT).with(user("admin").roles("ADMIN")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(registrationJson(document.toString(),
                        "[{\"supplyRowIndex\":0,\"housingComplexId\":%d}]".formatted(complex.getId()))))
                .andExpect(status().isCreated());

        var stored = supplyRowRepository.findAll().getFirst();
        assertEquals(0, stored.getExclusiveArea().compareTo(new BigDecimal("36.5")));
        assertEquals(0, stored.getSupplyArea().compareTo(new BigDecimal("49.8")));
    }

    @Test
    void 같은_단지명의_공급행은_한_단지로만_등록하고_서로_다른_단지를_고르면_막는다() throws Exception {
        HousingComplex first = housingComplexRepository.save(createHousingComplex());
        HousingComplex second = housingComplexRepository.save(createHousingComplex(
                "두꺼비 행복주택", "ADMIN-IMPORT-TEST-COMPLEX-SAME-NAME", "1114010100100010000"));
        ObjectNode document = (ObjectNode) objectMapper.readTree(importJson());
        ArrayNode supplyRows = (ArrayNode) document.get("supplyRows");
        supplyRows.add(((ObjectNode) supplyRows.get(0).deepCopy()).put("sourceHousingTypeName", "46A"));
        String importData = objectMapper.writeValueAsString(document);
        // 같은 PNU라 두 단지 모두 두 행의 후보다. 거절이 후보 검사가 아니라 같은 이름 검사에서 나는지 보려는 전제다.
        mockMvc.perform(post(ENDPOINT + "/validate").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(importData))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.supplyRows[0].candidates[*].housingComplexId",
                        hasItems(first.getId().intValue(), second.getId().intValue())))
                .andExpect(jsonPath("$.data.supplyRows[1].candidates[*].housingComplexId",
                        hasItems(first.getId().intValue(), second.getId().intValue())));

        mockMvc.perform(post(ENDPOINT).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registrationJson(importData, selections(first.getId(), second.getId()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_IMPORT_INVALID"));
        assertEquals(0, announcementRepository.count());

        mockMvc.perform(post(ENDPOINT).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registrationJson(importData, selections(second.getId(), second.getId()))))
                .andExpect(status().isCreated());
        assertEquals(List.of(second.getId() + ":2"), jdbcTemplate.queryForList("""
                SELECT ac.housing_complex_id || ':' || count(r.id)
                FROM announcement_complexes ac JOIN supply_rows r ON r.announcement_complex_id = ac.id
                GROUP BY ac.id, ac.housing_complex_id
                """, String.class));
    }

    @Test
    void 같은_JSON을_다시_등록하면_409로_차단한다() throws Exception {
        HousingComplex complex = housingComplexRepository.save(createHousingComplex());
        String request = registrationJson(complex.getId());

        mockMvc.perform(post(ENDPOINT)
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated());

        mockMvc.perform(post(ENDPOINT)
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_IMPORT_DUPLICATED"));

        assertEquals(1, announcementRepository.count());
    }

    @Test
    void 다른_JSON이라도_같은_원문_URL은_DB에서_거부한다() throws Exception {
        HousingComplex complex = housingComplexRepository.save(createHousingComplex());
        String first = registrationJson(complex.getId());
        String second = first.replace("import-1", "import-2")
                .replace("IMPORT-2026-1", "IMPORT-2026-2");

        mockMvc.perform(post(ENDPOINT)
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(first))
                .andExpect(status().isCreated());
        mockMvc.perform(post(ENDPOINT)
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(second))
                .andExpect(status().isCreated());

        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "UPDATE admin_announcement_imports SET original_url = ? WHERE original_url = ?",
                "https://example.com/announcements/import-1",
                "https://example.com/announcements/import-2"
        ));
        assertEquals(2, importRepository.count());
    }

    @Test
    void 미확정값이_있으면_등록을_차단한다() throws Exception {
        HousingComplex complex = housingComplexRepository.save(createHousingComplex());
        String request = registrationJson(complex.getId()).replace(
                "\"unresolvedFields\": []",
                "\"unresolvedFields\": [{\"path\":\"$.announcement.name\",\"reason\":\"확인 불가\"}]"
        );

        mockMvc.perform(post(ENDPOINT)
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_IMPORT_INVALID"));

        assertEquals(0, announcementRepository.count());
    }

    @Test
    void 공급행별_후보가_아닌_단지_선택은_등록을_차단한다() throws Exception {
        HousingComplex first = housingComplexRepository.save(createHousingComplex());
        HousingComplex second = housingComplexRepository.save(createHousingComplex(
                "두꺼비 행복주택 B단지",
                "ADMIN-IMPORT-TEST-COMPLEX-B",
                "1114010100100020000"
        ));
        String importData = twoRowImportJson();
        mockMvc.perform(post(ENDPOINT + "/validate")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(importData))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.registerable").value(true))
                .andExpect(jsonPath("$.data.supplyRows[0].suggestedHousingComplexId").value(first.getId()))
                .andExpect(jsonPath("$.data.supplyRows[1].suggestedHousingComplexId").value(second.getId()));
        List<String> invalidSelections = List.of(
                selections(second.getId(), first.getId()),
                "[{\"supplyRowIndex\":0,\"housingComplexId\":%d}]".formatted(first.getId()),
                """
                [{"supplyRowIndex":0,"housingComplexId":%d},
                 {"supplyRowIndex":0,"housingComplexId":%d}]
                """.formatted(first.getId(), second.getId()),
                selections(999999L, second.getId())
        );

        for (String complexSelections : invalidSelections) {
            mockMvc.perform(post(ENDPOINT)
                            .with(user("admin").roles("ADMIN"))
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(registrationJson(importData, complexSelections)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_IMPORT_INVALID"));

            assertEquals(0, announcementRepository.count());
            assertEquals(0, importRepository.count());
        }
    }

    private HousingComplex createHousingComplex() {
        return createHousingComplex(
                "두꺼비 행복주택",
                "ADMIN-IMPORT-TEST-COMPLEX",
                "1114010100100010000"
        );
    }

    private HousingComplex createHousingComplex(String name, String sourceIdentifier, String pnu) {
        return HousingComplex.create(
                name,
                sourceIdentifier,
                RentalType.HAPPY_HOUSING,
                Address.create(
                        "서울특별시 중구 세종대로 110",
                        pnu,
                        "1114010100",
                        "11",
                        "11140",
                        new BigDecimal("37.566500"),
                        new BigDecimal("126.978000")
                ),
                100,
                AgencyCode.LH,
                LocalDate.of(2020, 6, 30),
                "INDIVIDUAL",
                "APARTMENT",
                "STAIR",
                true,
                80,
                null,
                0
        );
    }

    private String registrationJson(long housingComplexId) {
        return registrationJson(
                importJson(),
                "[{\"supplyRowIndex\":0,\"housingComplexId\":%d}]".formatted(housingComplexId)
        );
    }

    private String registrationJson(String importData, String complexSelections) {
        return """
                {
                  "importData": %s,
                  "complexSelections": %s
                }
                """.formatted(importData, complexSelections);
    }

    private String selections(long firstId, long secondId) {
        return """
                [{"supplyRowIndex":0,"housingComplexId":%d},
                 {"supplyRowIndex":1,"housingComplexId":%d}]
                """.formatted(firstId, secondId);
    }

    private String twoRowImportJson() {
        ObjectNode document = (ObjectNode) objectMapper.readTree(importJson());
        ArrayNode supplyRows = (ArrayNode) document.get("supplyRows");
        ObjectNode secondRow = (ObjectNode) supplyRows.get(0).deepCopy();
        ObjectNode complexReference = (ObjectNode) secondRow.get("complexReference");
        complexReference.put("sourceComplexName", "두꺼비 행복주택 B단지");
        complexReference.put("pnu", "1114010100100020000");
        supplyRows.add(secondRow);
        return objectMapper.writeValueAsString(document);
    }

    private String importJson() {
        return """
                {
                  "schemaVersion": "admin-announcement-import/v1",
                  "source": {
                    "originalUrl": "https://example.com/announcements/import-1",
                    "sourceDocumentId": "IMPORT-2026-1",
                    "extractedAt": "2026-09-18T10:30:00+09:00"
                  },
                  "announcement": {
                    "name": "2026년 행복주택 입주자 모집",
                    "rentalType": "HAPPY_HOUSING",
                    "recruitmentType": "NEW",
                    "agencyCode": "LH",
                    "postedDate": "2026-09-01",
                    "applicationStartDate": "2026-09-10",
                    "applicationEndDate": "2026-09-12",
                    "winnerAnnouncementDate": "2026-10-01"
                  },
                  "receptionPlace": {
                    "name": "LH 청약플러스",
                    "method": "ONLINE",
                    "address": null,
                    "contact": "1600-1004",
                    "url": "https://apply.lh.or.kr"
                  },
                  "supplyRows": [{
                    "complexReference": {
                      "sourceComplexName": "두꺼비 행복주택",
                      "pnu": "1114010100100010000"
                    },
                    "sourceHousingTypeName": "36A",
                    "expectedMoveInMonth": "2027-03",
                    "supplyCategory": "NEW_SUPPLY",
                    "totalSupplyHouseholdCount": 20,
                    "targets": [{
                      "target": "청년",
                      "supplyRank": "1순위",
                      "supplyHouseholdCount": 10,
                      "reserveCount": 5,
                      "rentalDeposit": 10000000,
                      "monthlyRent": 200000,
                      "convertedDeposit": null,
                      "applicationCondition": "공고문 참조"
                    }]
                  }],
                  "schedules": [{
                    "scheduleType": "APPLICATION",
                    "name": "인터넷 접수",
                    "startAt": "2026-09-10T10:00:00",
                    "endAt": "2026-09-12T17:00:00"
                  }],
                  "attachments": [{
                    "fileName": "공고문.pdf",
                    "fileType": "ANNOUNCEMENT",
                    "fileUrl": "https://example.com/files/announcement.pdf"
                  }],
                  "unresolvedFields": []
                }
                """;
    }
}
