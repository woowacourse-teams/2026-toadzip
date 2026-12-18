package com.toadzip.backend.interest.controller;

import static com.toadzip.backend.announcement.fixture.AnnouncementFixture.announcement;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.fixture.AnnouncementStateChanges;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.interest.domain.NotificationTargetType;
import com.toadzip.backend.interest.repository.NotificationSubscriptionRepository;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "spring.main.web-application-type=servlet")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class NotificationInterestIntegrationTest {

    private static final String ENDPOINT = "/api/v1/notification-subscriptions/me";
    private static final long MEMBER = 90000001L;
    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private AnnouncementRepository announcements;
    @Autowired private Clock clock;

    @BeforeEach
    void member() {
        jdbc.update("INSERT INTO users (id, login_identifier, email, created_at) VALUES (?, ?, ?, CURRENT_TIMESTAMP)",
                MEMBER, "privacy-notification-member", "retained@example.com");
    }

    @Autowired private NotificationSubscriptionRepository subscriptions;

    @Test
    void 활성화_시각은_중복확인에_보존되고_재구독에_갱신된다() {
        var first = Instant.parse("2026-10-13T00:00:00Z");
        var type = NotificationTargetType.REGION;
        subscriptions.activateForMember(MEMBER, type, "11", first);
        subscriptions.activateForMember(MEMBER, type, "11", first.plusSeconds(10));
        assertEquals(first, jdbc.queryForObject("SELECT activated_at FROM notification_subscriptions WHERE user_id = ?",
                Timestamp.class, MEMBER).toInstant());
        subscriptions.cancel(MEMBER, type, "11", first.plusSeconds(20));
        subscriptions.activateForMember(MEMBER, type, "11", first.plusSeconds(30));
        assertEquals(first.plusSeconds(30), jdbc.queryForObject(
                "SELECT activated_at FROM notification_subscriptions WHERE user_id = ?",
                Timestamp.class, MEMBER).toInstant());
    }

    @Test
    void 분석_거부와_무관하게_이메일없이_신청_조회_취소한다() throws Exception {
        jdbc.update("""
                INSERT INTO privacy_analytics_consents(id,user_id,decision,revision,notice_version,scope_version,
                    decided_at,created_at,updated_at)
                VALUES (?,?,'DENIED',1,'analytics-2026-10-09-v1','analytics-scope-1',now(),now(),now())
                """, UUID.randomUUID(), MEMBER);
        mockMvc.perform(post(ENDPOINT).with(user(Long.toString(MEMBER)).roles("USER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(request("CONFIRMED", 0)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("ACTIVATED"))
                .andExpect(jsonPath("$.settingsRevision").value(1))
                .andExpect(jsonPath("$.currentTarget.active").value(true));
        mockMvc.perform(get(ENDPOINT).with(user(Long.toString(MEMBER)).roles("USER")))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.userId").value(Long.toString(MEMBER)))
                .andExpect(jsonPath("$.settingsRevision").value(1))
                .andExpect(jsonPath("$.emailConfirmed").doesNotExist())
                .andExpect(jsonPath("$.targets[0].noticeVersion").value("notification-2026-10-15-v1"));
        mockMvc.perform(post(ENDPOINT).with(user(Long.toString(MEMBER)).roles("USER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(request("CANCELLED", 1)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.currentTarget.active").value(false));
        assertEquals("retained@example.com", jdbc.queryForObject("SELECT email FROM users WHERE id = ?",
                String.class, MEMBER));
        assertEquals("DENIED", jdbc.queryForObject("SELECT decision FROM privacy_analytics_consents WHERE user_id = ?",
                String.class, MEMBER));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM notification_email_preferences WHERE user_id = ?",
                Integer.class, MEMBER));
    }

    @Test
    void 업무요청에서_이메일과_분석식별자는_null도_거절한다() throws Exception {
        for (String field : List.of("email", "sessionId", "clientId")) {
            String body = request("CONFIRMED", 0).replace("\"eventType\"", "\"" + field + "\":null,\"eventType\"");
            mockMvc.perform(post(ENDPOINT).with(user(Long.toString(MEMBER)).roles("USER")).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_NOTIFICATION_INTEREST"));
        }
    }

    @Test
    void 알림_설정은_본인_인증과_CSRF를_요구한다() throws Exception {
        mockMvc.perform(get(ENDPOINT)).andExpect(status().isUnauthorized());
        mockMvc.perform(post(ENDPOINT).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(request("CONFIRMED", 0))).andExpect(status().isUnauthorized());
        mockMvc.perform(post(ENDPOINT).with(user(Long.toString(MEMBER)).roles("USER"))
                        .contentType(MediaType.APPLICATION_JSON).content(request("CONFIRMED", 0)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(ENDPOINT).with(user(Long.toString(MEMBER)).roles("USER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request("CONFIRMED", 0).replace(Long.toString(MEMBER), "90000002")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOTIFICATION_SETTINGS_CONFLICT"));
    }

    @Test
    void 신청은_최신_안내가_필요하며_클릭_이벤트는_업무요청이_아니다() throws Exception {
        for (String body : List.of(request("CONFIRMED", 0).replace("notification-2026-10-15-v1", "old"),
                request("CONFIRMED", 0).replace("\"noticeVersion\":\"notification-2026-10-15-v1\",", ""),
                request("CLICKED", 0))) {
            mockMvc.perform(post(ENDPOINT).with(user(Long.toString(MEMBER)).roles("USER")).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void 회원이_아닌_로그인의_관심_신호는_비회원으로_기록하지_않고_거절한다() throws Exception {
        mockMvc.perform(post("/api/v1/notification-interest-events").with(user("scheduler").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(observation("CLICKED")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM privacy_notification_events", Integer.class));
    }

    @Test
    void 미동의_분석과_비회원_신청을_차단한다() throws Exception {
        for (String type : List.of("CLICKED", "EXPOSED", "DECLINED")) {
            mockMvc.perform(post("/api/v1/notification-interest-events").with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(observation(type)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("ANALYTICS_CONSENT_REQUIRED"));
        }
        mockMvc.perform(post("/api/v1/notification-interest-events").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(observation("CONFIRMED")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/announcements/1/views").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"viewerId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ANALYTICS_CONSENT_REQUIRED"));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM privacy_notification_events", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM announcement_views", Integer.class));
    }

    @Test
    void 미확정_공고는_알림을_신청할_수_없다() throws Exception {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneId.of("Asia/Seoul"));
        Announcement announcement = announcements.saveAndFlush(announcement()
                .sourceAnnouncementIdentifier("ADMIN_ENTRY-notification-unconfirmed").name("미확정 공고")
                .supplyType(RentalType.HAPPY_HOUSING).provider(AgencyCode.SH).postedDate(today)
                .applicationPeriod(today, today.plusDays(2)).winnerAnnouncementDate(today.plusDays(10))
                .originalUrl("https://example.com/notice").unconfirmed().build());
        String body = request("CONFIRMED", 0).replace("\"targetType\":\"REGION\",\"targetId\":\"11\"",
                "\"targetType\":\"ANNOUNCEMENT\",\"targetId\":\"" + announcement.getId() + "\"");

        mockMvc.perform(post(ENDPOINT).with(user(Long.toString(MEMBER)).roles("USER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());

        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM notification_subscriptions WHERE user_id = ?",
                Integer.class, MEMBER));
    }

    @Test
    void 북마크하지_않은_공고_알림도_접수상태와_일정을_조회한다() throws Exception {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneId.of("Asia/Seoul"));
        Announcement announcement = announcements.saveAndFlush(announcement()
                .sourceAnnouncementIdentifier("ADMIN_ENTRY-notification-status").name("알림 공고")
                .supplyType(RentalType.HAPPY_HOUSING).provider(AgencyCode.LH).postedDate(today.minusDays(3))
                .applicationPeriod(today.minusDays(1), today.plusDays(2)).winnerAnnouncementDate(today.plusDays(10))
                .originalUrl("https://example.com/notice").build());
        subscriptions.activateForMember(MEMBER, NotificationTargetType.ANNOUNCEMENT,
                announcement.getId().toString(), clock.instant());
        subscriptions.activateForMember(MEMBER, NotificationTargetType.REGION, "11", clock.instant());

        mockMvc.perform(get(ENDPOINT).with(user(Long.toString(MEMBER)).roles("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.targets[0].status").value("APPLYING"))
                .andExpect(jsonPath("$.targets[0].applicationStartDate").value(today.minusDays(1).toString()))
                .andExpect(jsonPath("$.targets[0].applicationEndDate").value(today.plusDays(2).toString()))
                .andExpect(jsonPath("$.targets[1].status").isEmpty());

        AnnouncementStateChanges.confirmCurrentApplicationPeriod(announcement);
        announcements.saveAndFlush(announcement);
        mockMvc.perform(get(ENDPOINT).with(user(Long.toString(MEMBER)).roles("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.targets[0].status").value("CLOSED"))
                .andExpect(jsonPath("$.targets[0].applicationStartDate").isEmpty())
                .andExpect(jsonPath("$.targets[0].applicationEndDate").isEmpty());
    }

    private String observation(String type) {
        return """
                {"eventId":"%s","sessionId":"%s","eventType":"%s","source":"REGION_SEARCH",
                 "targetType":"REGION","targetId":"11"}
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), type);
    }

    private String request(String type, long revision) {
        return """
                {"eventId":"%s","expectedUserId":"%s","expectedSettingsRevision":%s,
                 "noticeVersion":"notification-2026-10-15-v1","eventType":"%s",
                 "source":"SETTING","targetType":"REGION","targetId":"11"}
                """.formatted(UUID.randomUUID(), MEMBER, revision, type);
    }
}
