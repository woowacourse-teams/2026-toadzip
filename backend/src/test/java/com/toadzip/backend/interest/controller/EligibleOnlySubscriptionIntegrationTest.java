package com.toadzip.backend.interest.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.eligibility.domain.EligibilityProfile;
import com.toadzip.backend.eligibility.domain.FamilyDetailsState;
import com.toadzip.backend.eligibility.domain.InputValue;
import com.toadzip.backend.eligibility.domain.ProfileField;
import com.toadzip.backend.eligibility.repository.EligibilityJsonCodec;
import com.toadzip.backend.eligibility.repository.EligibilityProfileRepository;
import com.toadzip.backend.global.config.MigratedSchemaIntegrationTest;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@MigratedSchemaIntegrationTest
@Transactional
class EligibleOnlySubscriptionIntegrationTest {
    private static final String ENDPOINT = "/api/v1/notification-subscriptions/me";
    private static final long MEMBER = 90000900L;
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EligibilityProfileRepository profiles;
    @Autowired private EligibilityJsonCodec codec;

    @BeforeEach
    void member() {
        jdbc.update("INSERT INTO users(id,login_identifier,created_at) VALUES (?,?,now())", MEMBER,
                "eligible-only-member");
    }

    @Test
    void 내_조건을_저장한_회원은_지원_가능한_공고만_받겠다고_신청한다() throws Exception {
        saveConditions();

        change(0, "CONFIRMED", "REGION", "true").andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("ACTIVATED"))
                .andExpect(jsonPath("$.currentTarget.eligibleOnly").value(true));

        settings().andExpect(jsonPath("$.targets[0].eligibleOnly").value(true));
    }

    @Test
    void 내_조건이_없으면_지원_가능한_공고만_받을_수_없다() throws Exception {
        change(0, "CONFIRMED", "REGION", "true").andExpect(status().isBadRequest());

        settings().andExpect(jsonPath("$.targets.length()").value(0));
    }

    @Test
    void 저장한_조건을_모두_지웠으면_지원_가능한_공고만_받을_수_없다() throws Exception {
        saveConditions();
        clearConditions();

        change(0, "CONFIRMED", "REGION", "true").andExpect(status().isBadRequest());
    }

    @Test
    void 받고_있는_알림의_범위를_바꿔도_신청_시각과_유효기간은_그대로다() throws Exception {
        saveConditions();
        change(0, "CONFIRMED", "REGION", null).andExpect(jsonPath("$.currentTarget.eligibleOnly").value(false));
        jdbc.update("UPDATE notification_subscriptions SET activated_at=activated_at-interval '1 day',"
                + "expires_at=expires_at-interval '1 day' WHERE user_id=?", MEMBER);
        Map<String, Object> before = period();

        change(1, "CONFIRMED", "REGION", "true").andExpect(jsonPath("$.outcome").value("UPDATED"))
                .andExpect(jsonPath("$.currentTarget.eligibleOnly").value(true));
        assertThat(period()).isEqualTo(before);

        change(2, "CONFIRMED", "REGION", "false").andExpect(jsonPath("$.outcome").value("UPDATED"))
                .andExpect(jsonPath("$.currentTarget.eligibleOnly").value(false));
        assertThat(period()).isEqualTo(before);
    }

    @Test
    void 범위를_고르지_않은_요청은_받고_있는_범위를_바꾸지_않는다() throws Exception {
        saveConditions();
        change(0, "CONFIRMED", "REGION", "true");

        change(1, "CONFIRMED", "REGION", null).andExpect(jsonPath("$.outcome").value("ALREADY_ACTIVE"))
                .andExpect(jsonPath("$.currentTarget.eligibleOnly").value(true));
    }

    @Test
    void 해제한_뒤_다시_신청하면_고르지_않은_범위는_모든_새_공고다() throws Exception {
        saveConditions();
        change(0, "CONFIRMED", "REGION", "true");
        change(1, "CANCELLED", "REGION", null).andExpect(jsonPath("$.currentTarget.active").value(false));

        change(2, "CONFIRMED", "REGION", null).andExpect(jsonPath("$.outcome").value("ACTIVATED"))
                .andExpect(jsonPath("$.currentTarget.eligibleOnly").value(false));
    }

    @Test
    void 지역_알림_신청이_아니면_범위를_고를_수_없다() throws Exception {
        saveConditions();

        change(0, "CONFIRMED", "COMPLEX", "true").andExpect(status().isBadRequest());
        change(0, "CANCELLED", "REGION", "true").andExpect(status().isBadRequest());
    }

    @Test
    void 같은_요청_번호로_범위만_바꾼_요청은_거절한다() throws Exception {
        saveConditions();
        String eventId = UUID.randomUUID().toString();
        send(body(eventId, 0, "CONFIRMED", "REGION", "false")).andExpect(status().isOk());

        send(body(eventId, 0, "CONFIRMED", "REGION", "true")).andExpect(status().isConflict());
    }

    private void saveConditions() {
        profiles.save(MEMBER, 0, codec.write(new EligibilityProfile(FamilyDetailsState.NOT_STARTED, Map.of(
                ProfileField.BIRTH_DATE, InputValue.provided(ProfileField.BIRTH_DATE, "1997-01-10")))), Instant.now());
    }

    private void clearConditions() {
        profiles.save(MEMBER, 1, codec.write(EligibilityProfile.empty()), Instant.now());
    }

    private Map<String, Object> period() {
        return jdbc.queryForMap("SELECT activated_at,expires_at FROM notification_subscriptions WHERE user_id=?",
                MEMBER);
    }

    private ResultActions settings() throws Exception {
        return mvc.perform(get(ENDPOINT).with(user(Long.toString(MEMBER)).roles("USER"))).andExpect(status().isOk());
    }

    private ResultActions change(long revision, String type, String target, String eligibleOnly) throws Exception {
        return send(body(UUID.randomUUID().toString(), revision, type, target, eligibleOnly));
    }

    private ResultActions send(String body) throws Exception {
        return mvc.perform(post(ENDPOINT).with(user(Long.toString(MEMBER)).roles("USER")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String body(String eventId, long revision, String type, String target, String eligibleOnly) {
        return """
                {"eventId":"%s","expectedUserId":"%s","expectedSettingsRevision":%s,"eventType":"%s",
                 "noticeVersion":"notification-2026-12-28-v1","source":"SETTING","targetType":"%s","targetId":"11",
                 "eligibleOnly":%s}
                """.formatted(eventId, MEMBER, revision, type, target, eligibleOnly);
    }
}
