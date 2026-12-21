package com.toadzip.backend.eligibility.controller;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.eligibility.domain.EligibilityContent;
import com.toadzip.backend.eligibility.dto.EligibilityRequests.SaveDraft;
import com.toadzip.backend.global.config.MigratedSchemaIntegrationTest;
import com.toadzip.backend.global.config.TestClock;
import com.toadzip.backend.notification.NotificationFixtures;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.function.Supplier;

@MigratedSchemaIntegrationTest
@Transactional
abstract class EligibilityIntegrationSupport {
    static final long USER = 56211;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EntityManager entities;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired TestClock clock;

    @BeforeEach
    void member() {
        clock.fixAt(Instant.parse("2026-10-28T05:00:00Z"), ZoneOffset.UTC);
        jdbc.update(
                "INSERT INTO users(id, login_identifier, created_at) VALUES (?, ?, now()) ON"
                        + " CONFLICT DO NOTHING",
                USER,
                "basiccomparison-fixture-" + USER);
        // Tests that physically remove a profile also reset its associated fixture job.
        jdbc.update("UPDATE comparison_profile_rechecks SET requested_version = 0, cursor_announcement_id = 0,"
                        + " state = 'PENDING', claim_token = NULL, lease_until = NULL,"
                        + " next_attempt_at = '1970-01-01 UTC'"
                        + " WHERE user_id = ? AND NOT EXISTS"
                        + " (SELECT 1 FROM basic_comparison_profiles WHERE user_id = ?)", USER, USER);
    }

    long announcement() {
        long id = new NotificationFixtures(entities, jdbc).announcement().getId();
        jdbc.update(
                "UPDATE announcements SET application_start_date = '2026-10-26',"
                        + " application_end_date = '2026-10-30' WHERE id = ?",
                id);
        return id;
    }

    JsonNode saveDraft(long announcement, Long draftId, long revision, EligibilityContent content)
            throws Exception {
        return response(
                mvc.perform(
                                put(admin(announcement))
                                        .with(user("admin").roles("ADMIN"))
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                json.writeValueAsString(
                                                        new SaveDraft(draftId, revision, content))))
                        .andExpect(status().isOk()));
    }

    ResultActions publish(long announcement, JsonNode draft)
            throws Exception {
        return mvc.perform(
                post(admin(announcement) + "/publish")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                json.writeValueAsString(
                                        Map.of(
                                                "draftId",
                                                draft.path("id").asLong(),
                                                "expectedRevision",
                                                draft.path("revision").asLong()))));
    }

    JsonNode response(ResultActions action) throws Exception {
        return json.readTree(action.andReturn().getResponse().getContentAsString()).path("data");
    }

    String admin(long announcement) {
        return "/api/admin/announcements/" + announcement + "/basic-comparison-rule-set/draft";
    }

    <T> T transaction(Supplier<T> action) {
        return new TransactionTemplate(transactions).execute(status -> action.get());
    }
}
