package com.toadzip.backend.announcement.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.hamcrest.Matchers.contains;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.announcement.supply.domain.SupplyCategory;
import com.toadzip.backend.announcement.supply.domain.SupplyRow;
import com.toadzip.backend.announcement.supply.repository.SupplyRowRepository;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.notification.delivery.repository.NotificationOutboxRepository;
import com.toadzip.backend.user.domain.User;
import com.toadzip.backend.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {"spring.main.web-application-type=servlet",
        "app.notification.publisher-enabled=true", "app.notification.activation-at=2026-01-01T00:00:00Z"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminAnnouncementRegistrationIntegrationTest {

    @Autowired private UserRepository users;

    private static final String ENDPOINT = "/api/admin/announcements";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private AnnouncementRepository announcementRepository;

    @MockitoSpyBean
    private SupplyRowRepository supplyRowRepository;

    @Autowired
    private HousingComplexRepository housingComplexRepository;

    @Autowired private JdbcTemplate notificationJdbc;
    @MockitoSpyBean private NotificationOutboxRepository outbox;

    @BeforeEach
    void cleanDatabase() {
        notificationJdbc.update("DELETE FROM notification_outbox_events");
        supplyRowRepository.deleteAll();
        notificationJdbc.update("DELETE FROM announcement_complexes");
        announcementRepository.deleteAll();
        housingComplexRepository.deleteAll();
        housingComplexRepository.flush();
    }

    @Test
    @Transactional
    void 관리자는_원공고와_단지에_연결된_단일_공급행을_저장한다() throws Exception {
        HousingComplex housingComplex = housingComplexRepository.save(createHousingComplex());

        MvcResult result = mockMvc.perform(post(ENDPOINT)
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validRequest(housingComplex.getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.announcementId").isNumber())
                .andExpect(jsonPath("$.data.supplyRowId").isNumber())
                .andExpect(jsonPath("$.data.housingComplexId").value(housingComplex.getId()))
                .andReturn();

        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
        long announcementId = data.get("announcementId").asLong();
        long supplyRowId = data.get("supplyRowId").asLong();
        entityManager.flush();
        entityManager.clear();

        Announcement announcement = announcementRepository.findById(announcementId).orElseThrow();
        SupplyRow supplyRow = supplyRowRepository.findById(supplyRowId).orElseThrow();
        assertAnnouncement(announcement);
        assertSupplyRow(supplyRow, announcementId, housingComplex.getId());
        // 등록은 단지 주택형을 만들지 않는다(쓰기 잠금 없이 두는 근거, AdminWriteLockIntegrationTest).
        assertEquals(0, notificationJdbc.queryForObject("SELECT count(*) FROM housing_types WHERE housing_complex_id = ?",
                Integer.class, housingComplex.getId()));
        // 대상 구분 없는 모집수(20)는 공급표의 '전체' 칸 하나가 갖는다. 등록이 공급표를 직접 쓴다.
        assertEquals(List.of("전체:WINNER:20"), notificationJdbc.queryForList("""
                SELECT t.label || ':' || q.kind || ':' || q.household_count
                FROM supply_rows r
                JOIN supply_row_targets c ON c.supply_row_id = r.id
                JOIN announcement_supply_targets t ON t.id = c.supply_target_id
                JOIN supply_quota_members m ON m.supply_row_target_id = c.id
                JOIN supply_quotas q ON q.id = m.supply_quota_id
                WHERE r.announcement_id = ?""", String.class, announcementId));
        // 새 공고 알림은 커밋 직전에 쌓인다. 테스트 트랜잭션은 롤백되므로 커밋 직전 단계만 실행하고 센다.
        TransactionSynchronizationUtils.triggerBeforeCommit(false);
        assertEquals(1, notificationJdbc.queryForObject("SELECT count(*) FROM notification_outbox_events",
                Integer.class));
    }

    @Test
    @Transactional
    void 등록한_공고는_공고_단지로_고른_단지에_이어져_지도와_단지_상세_공고_목록에_보인다() throws Exception {
        HousingComplex housingComplex = housingComplexRepository.save(createHousingComplex());
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
        String request = validRequest(housingComplex.getId())
                .replace("2026-08-10", today.minusDays(1).toString())
                .replace("2026-08-14", today.plusDays(3).toString());

        MvcResult result = mockMvc.perform(post(ENDPOINT).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isCreated()).andReturn();
        long announcementId = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("data").get("announcementId").asLong();
        entityManager.flush();
        entityManager.clear();

        // 등록 요청에는 공고 단지가 없다. 행의 단지명으로 공고 단지를 만들고 관리자가 고른 단지에 잇는다.
        assertEquals(List.of("원문 두꺼비 행복주택:" + housingComplex.getId() + ":ADMIN:admin"),
                notificationJdbc.queryForList("""
                        SELECT ac.source_complex_name || ':' || ac.housing_complex_id || ':' || ac.link_method || ':'
                            || ac.linked_by
                        FROM announcement_complexes ac
                        JOIN supply_rows r ON r.announcement_complex_id = ac.id
                        WHERE ac.announcement_id = ?""", String.class, announcementId));
        mockMvc.perform(get("/api/v2/complexes/map").param("zoom", "18.00")
                        .param("southWestLat", "37.500000").param("southWestLng", "126.900000")
                        .param("northEastLat", "37.600000").param("northEastLng", "127.000000")
                        .param("hasActiveAnnouncement", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nodes[*].complexId", contains(housingComplex.getId().intValue())))
                .andExpect(jsonPath("$.data.nodes[0].applicationStatus").value("APPLYING"));
        mockMvc.perform(get("/api/v1/complexes/{id}", housingComplex.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentAnnouncements[*].announcementId",
                        contains((int) announcementId)));
    }

    @Test
    void 없는_단지_ID면_404이고_아무것도_저장하지_않는다() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validRequest(999L)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("HOUSING_COMPLEX_NOT_FOUND"));

        assertEquals(0, notificationJdbc.queryForObject("SELECT count(*) FROM notification_outbox_events",
                Integer.class));
        assertEquals(0, announcementRepository.count());
        assertEquals(0, supplyRowRepository.count());
    }

    @Test
    void 공급행_저장에_실패하면_앞서_저장한_공고도_롤백한다() throws Exception {
        HousingComplex housingComplex = housingComplexRepository.save(createHousingComplex());
        doThrow(new IllegalStateException("supply row persistence failure"))
                .when(supplyRowRepository)
                .save(any(SupplyRow.class));

        mockMvc.perform(post(ENDPOINT)
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validRequest(housingComplex.getId())))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"));

        assertEquals(0, notificationJdbc.queryForObject("SELECT count(*) FROM notification_outbox_events",
                Integer.class));
        assertEquals(0, announcementRepository.count());
        assertEquals(0, supplyRowRepository.count());
    }

    @Test
    void 아웃박스_기록후_실패하면_공고와_이벤트가_함께_롤백된다() throws Exception {
        HousingComplex complex = housingComplexRepository.save(createHousingComplex());
        NotificationOutboxRepository target =
                AopTestUtils.getUltimateTargetObject(outbox);
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("after-outbox-probe");
        }).when(target).appendNewAnnouncement(any(Announcement.class));
        mockMvc.perform(post(ENDPOINT).with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(validRequest(complex.getId())))
                .andExpect(status().isInternalServerError());
        assertEquals(0, announcementRepository.count());
        assertEquals(0, notificationJdbc.queryForObject("SELECT count(*) FROM notification_outbox_events",
                Integer.class));
    }

    @Test
    void CSRF_토큰이_없으면_공고를_저장할_수_없다() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .with(user("admin").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validRequest(999L)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        assertEquals(0, notificationJdbc.queryForObject("SELECT count(*) FROM notification_outbox_events",
                Integer.class));
        assertEquals(0, announcementRepository.count());
    }

    @Test
    void 비관리자는_공고를_저장할_수_없다() throws Exception {
        long memberId = users.saveAndFlush(User.create(
                "authorization-test:" + UUID.randomUUID(), LocalDateTime.now())).getId();
        mockMvc.perform(post(ENDPOINT)
                        .with(user(Long.toString(memberId)).roles("USER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validRequest(999L)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        assertEquals(0, notificationJdbc.queryForObject("SELECT count(*) FROM notification_outbox_events",
                Integer.class));
        assertEquals(0, announcementRepository.count());
    }

    @Test
    void 비로그인_요청은_공고를_저장할_수_없다() throws Exception {
        mockMvc.perform(post(ENDPOINT)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validRequest(999L)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));

        assertEquals(0, notificationJdbc.queryForObject("SELECT count(*) FROM notification_outbox_events",
                Integer.class));
        assertEquals(0, announcementRepository.count());
    }

    private void assertAnnouncement(Announcement announcement) {
        assertAll(
                () -> assertIdentifier(announcement.getSourceAnnouncementIdentifier(), "ADMIN_ENTRY-ANNOUNCEMENT-"),
                () -> assertEquals(AnnouncementPublicationType.ORIGINAL, announcement.getStatus()),
                () -> assertNull(announcement.getPreviousSourceAnnouncementIdentifier()),
                () -> assertNull(announcement.getPreviousAnnouncement()),
                () -> assertNull(announcement.getCorrectionCancellationReason()),
                () -> assertEquals(LocalDate.of(2026, 8, 1), announcement.getPostedDate()),
                () -> assertEquals("https://example.com/announcements/1", announcement.getOriginalUrl()),
                () -> assertEquals(0L, announcement.getViewCount()),
                () -> assertNull(announcement.getActualCompetitionRate()),
                () -> assertNull(announcement.getPredictedCompetitionRate())
        );
    }

    private void assertSupplyRow(SupplyRow supplyRow, long announcementId, long housingComplexId) {
        assertAll(
                () -> assertEquals(announcementId, supplyRow.getAnnouncement().getId()),
                () -> assertEquals(housingComplexId, supplyRow.getAnnouncementComplex().getHousingComplex().getId()),
                () -> assertNull(supplyRow.getHousingType()),
                () -> assertEquals(0, supplyRow.getDisplayOrder()),
                () -> assertEquals("원문 두꺼비 행복주택", supplyRow.getAnnouncementComplex().getSourceComplexName()),
                () -> assertEquals("36A", supplyRow.getHousingTypeName()),
                () -> assertEquals("1114010100100010000", supplyRow.getSupplyPnu()),
                () -> assertEquals(SupplyCategory.NEW_SUPPLY, supplyRow.getSupplyCategory()),
                // 대상 구분이 없는 등록의 모집수는 공급표의 '전체' 칸이 갖는다.
                () -> assertEquals(20, notificationJdbc.queryForObject("""
                        SELECT sum(q.household_count) FROM supply_quotas q WHERE q.kind = 'WINNER' AND q.id IN (
                            SELECT m.supply_quota_id FROM supply_quota_members m
                            JOIN supply_row_targets c ON c.id = m.supply_row_target_id WHERE c.supply_row_id = ?)
                        """, Integer.class, supplyRow.getId()))
        );
    }

    private void assertIdentifier(String identifier, String prefix) {
        assertThat(identifier).startsWith(prefix);
        String uuidText = identifier.substring(prefix.length());
        assertEquals(uuidText, UUID.fromString(uuidText).toString());
    }

    private HousingComplex createHousingComplex() {
        return HousingComplex.create(
                "두꺼비 행복주택",
                "ADMIN_ENTRY-HOUSING-COMPLEX-123e4567-e89b-12d3-a456-426614174000",
                RentalType.HAPPY_HOUSING,
                Address.create(
                        "서울특별시 중구 세종대로 110",
                        "1114010100100010000",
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

    private String validRequest(long housingComplexId) {
        return """
                {
                  "housingComplexId": %d,
                  "name": "2026년 행복주택 입주자 모집",
                  "rentalType": "HAPPY_HOUSING",
                  "recruitmentType": "NEW",
                  "agencyCode": "LH",
                  "postedDate": "2026-08-01",
                  "applicationStartDate": "2026-08-10",
                  "applicationEndDate": "2026-08-14",
                  "winnerAnnouncementDate": "2026-09-01",
                  "originalUrl": "https://example.com/announcements/1",
                  "receptionPlaces": [{
                    "name": "LH 청약센터",
                    "method": "ONLINE",
                    "address": "서울특별시 중구 세종대로 110",
                    "contact": "1600-1004",
                    "url": "https://apply.lh.or.kr"
                  }],
                  "supplyRow": {
                    "sourceComplexName": "원문 두꺼비 행복주택",
                    "sourceHousingTypeName": "36A",
                    "supplyPnu": "1114010100100010000",
                    "expectedMoveInMonth": "2027-03",
                    "supplyCategory": "NEW_SUPPLY",
                    "totalSupplyHouseholdCount": 20
                  }
                }
                """.formatted(housingComplexId);
    }
}
