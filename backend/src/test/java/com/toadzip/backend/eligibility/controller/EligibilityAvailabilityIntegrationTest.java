package com.toadzip.backend.eligibility.controller;

import static com.toadzip.backend.eligibility.domain.EligibilityWork.Kind.NOTICE;
import static com.toadzip.backend.eligibility.domain.EligibilityWork.Kind.PROFILE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.eligibility.BasicComparisonFixtures;
import com.toadzip.backend.eligibility.EligibilityFixtures;
import com.toadzip.backend.eligibility.domain.EligibilityEvaluator;
import com.toadzip.backend.eligibility.dto.EligibilityRequests.SaveProfile;
import com.toadzip.backend.eligibility.repository.EligibilityResultRepository;
import com.toadzip.backend.eligibility.service.EligibilityRecheckWorker;
import com.toadzip.backend.eligibility.service.EligibilitySnapshotService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 신청자격을 판정할 수 있는 공고인지(availability)가 밖으로 나가는 세 곳의 글자를 고정한다:
 * 응답의 {@code availability}, 저장된 판정 결과의 {@code availability} 칸, 공고 기준 키.
 * 기준 키가 달라지면 저장된 결과가 모두 오래된 것으로 보여 다시 판정한다.
 */
class EligibilityAvailabilityIntegrationTest extends EligibilityIntegrationSupport {
    @Autowired EligibilityRecheckWorker worker;
    @Autowired EligibilitySnapshotService snapshots;
    @Autowired EligibilityResultRepository results;

    @Test
    void 공개본이_있는_공개_공고는_AVAILABLE이고_기준_키에_공개본_ID가_들어간다() throws Exception {
        long notice = structuredNotice();

        expectAvailability(notice, "AVAILABLE");
        assertThat(noticeKey(notice)).isEqualTo(key(notice, ruleSetId(notice), "AVAILABLE:APPLYING"));
    }

    @Test
    void 공개본이_없는_공개_공고는_NOT_STRUCTURED이고_기준_키의_공개본_자리는_null이다() throws Exception {
        long notice = announcement();

        expectAvailability(notice, "NOT_STRUCTURED");
        assertThat(noticeKey(notice)).isEqualTo(key(notice, null, "NOT_STRUCTURED:APPLYING"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "lifecycle_state = 'UNCONFIRMED'", "lifecycle_state = 'CONFIRMED_PENDING'", "admin_deleted = TRUE"
    })
    void 공개_전이거나_휴지통에_있는_공고는_공개본이_있어도_NOT_PUBLISHED다(String change) throws Exception {
        long notice = structuredNotice();

        jdbc.update("UPDATE announcements SET " + change + " WHERE id = ?", notice);

        expectAvailability(notice, "NOT_PUBLISHED");
        assertThat(noticeKey(notice)).isEqualTo(key(notice, ruleSetId(notice), "NOT_PUBLISHED:APPLYING"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"취소공고", "CANCELLATION"})
    void 취소공고는_공개본이_있어도_CANCELLED다(String publicationType) throws Exception {
        long notice = structuredNotice();

        jdbc.update("UPDATE announcements SET status = ? WHERE id = ?", publicationType, notice);

        expectAvailability(notice, "CANCELLED");
        assertThat(noticeKey(notice)).isEqualTo(key(notice, ruleSetId(notice), "CANCELLED:CANCELLED"));
    }

    @Test
    void 신청자격_안내는_로그인하지_않아도_관리자가_공개한_내용만_보인다() throws Exception {
        long notice = structuredNotice();
        long draftOnly = announcement();
        saveDraft(draftOnly, null, 0, EligibilityFixtures.d05());

        guide(notice).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.announcementId").value(notice))
                .andExpect(jsonPath("$.data.availability").value("AVAILABLE"))
                .andExpect(jsonPath("$.data.targets[0].applicants").isNotEmpty());
        guide(draftOnly).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.availability").value("NOT_STRUCTURED"))
                .andExpect(jsonPath("$.data.targets").isEmpty())
                .andExpect(jsonPath("$.data.unlinked").isEmpty())
                .andExpect(jsonPath("$.data.others").isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "lifecycle_state = 'UNCONFIRMED'", "lifecycle_state = 'CONFIRMED_PENDING'", "admin_deleted = TRUE"
    })
    void 공개_전이거나_휴지통에_있는_공고의_신청자격_안내는_찾을_수_없다(String change) throws Exception {
        long notice = structuredNotice();

        jdbc.update("UPDATE announcements SET " + change + " WHERE id = ?", notice);

        guide(notice).andExpect(status().isNotFound());
    }

    private ResultActions guide(long notice) throws Exception {
        return mvc.perform(get("/api/v2/announcements/" + notice + "/eligibility-guide"));
    }

    @Test
    void 공개_전인_취소공고는_NOT_PUBLISHED가_먼저다() throws Exception {
        long notice = structuredNotice();

        jdbc.update("UPDATE announcements SET status = '취소공고', lifecycle_state = 'UNCONFIRMED' WHERE id = ?", notice);

        expectAvailability(notice, "NOT_PUBLISHED");
    }

    @Test
    void 공개본이_없는_취소공고는_CANCELLED가_먼저다() throws Exception {
        long notice = announcement();

        jdbc.update("UPDATE announcements SET status = '취소공고' WHERE id = ?", notice);

        expectAvailability(notice, "CANCELLED");
        assertThat(noticeKey(notice)).isEqualTo(key(notice, null, "CANCELLED:CANCELLED"));
    }

    @Test
    void 재판정이_저장한_availability_칸과_공고_기준_키는_공고가_바뀔_때마다_같은_글자로_남는다() throws Exception {
        long notice = structuredNotice();
        long ruleSetId = ruleSetId(notice);
        saveProfile();

        assertThat(worker.runOnce(PROFILE)).isTrue();

        expectStored(notice, "AVAILABLE", key(notice, ruleSetId, "AVAILABLE:APPLYING"));
        eligibility(notice).andExpect(jsonPath("$.data.freshness").value("CURRENT"));

        jdbc.update("UPDATE announcements SET status = 'CANCELLATION' WHERE id = ?", notice);
        assertThat(worker.runOnce(NOTICE)).isTrue();

        expectStored(notice, "CANCELLED", key(notice, ruleSetId, "CANCELLED:CANCELLED"));

        jdbc.update("UPDATE announcements SET lifecycle_state = 'UNCONFIRMED' WHERE id = ?", notice);
        assertThat(worker.runOnce(NOTICE)).isTrue();

        expectStored(notice, "NOT_PUBLISHED", key(notice, ruleSetId, "NOT_PUBLISHED:CANCELLED"));
    }

    @Test
    void 공개본이_없는_공고의_재판정은_NOT_STRUCTURED를_판정_없이_저장한다() throws Exception {
        long notice = announcement();
        saveProfile();

        assertThat(worker.runOnce(PROFILE)).isTrue();

        expectStored(notice, "NOT_STRUCTURED", key(notice, null, "NOT_STRUCTURED:APPLYING"));
        assertThat(jdbc.queryForObject("SELECT status FROM comparison_latest_results"
                + " WHERE user_id = ? AND announcement_id = ?", String.class, USER, notice))
                .isEqualTo("NOT_EVALUATED");
    }

    @Test
    void 저장된_availability가_아는_값이_아니면_없는_결과로_읽고_다음_재판정이_덮어쓴다() throws Exception {
        long notice = structuredNotice();
        saveProfile();
        assertThat(worker.runOnce(PROFILE)).isTrue();

        jdbc.update("UPDATE comparison_latest_results SET availability = 'LEGACY'"
                + " WHERE user_id = ? AND announcement_id = ?", USER, notice);

        assertThat(results.find(USER, notice)).isEmpty();
        assertThat(results.findAll(USER, List.of(notice))).isEmpty();
        eligibility(notice).andExpect(jsonPath("$.data.availability").value("AVAILABLE"))
                .andExpect(jsonPath("$.data.freshness").value("RECHECKING"))
                .andExpect(jsonPath("$.data.staleReasons[0]").value("NOT_EVALUATED_YET"))
                .andExpect(jsonPath("$.data.result").doesNotExist());

        jdbc.update("UPDATE announcements SET application_end_date = '2026-10-31' WHERE id = ?", notice);
        assertThat(worker.runOnce(NOTICE)).isTrue();

        expectStored(notice, "AVAILABLE", key(notice, ruleSetId(notice), "AVAILABLE:APPLYING"));
        eligibility(notice).andExpect(jsonPath("$.data.freshness").value("CURRENT"));
    }

    /** 저장된 칸의 글자와, 그 행을 다시 읽어 지금 기준과 비교했을 때 달라진 것이 없다는 것을 함께 본다. */
    private void expectStored(long notice, String availability, String observedBasis) throws Exception {
        assertThat(jdbc.queryForObject("SELECT availability FROM comparison_latest_results"
                + " WHERE user_id = ? AND announcement_id = ?", String.class, USER, notice))
                .isEqualTo(availability);
        assertThat(jdbc.queryForObject("SELECT observed_basis FROM comparison_notice_rechecks"
                + " WHERE announcement_id = ?", String.class, notice)).isEqualTo(observedBasis);
        eligibility(notice).andExpect(jsonPath("$.data.availability").value(availability))
                .andExpect(jsonPath("$.data.staleReasons").isEmpty());
    }

    private void expectAvailability(long notice, String availability) throws Exception {
        eligibility(notice).andExpect(jsonPath("$.data.availability").value(availability));
        mvc.perform(get("/api/v2/announcements/" + notice + "/basic-comparison")
                        .with(user(Long.toString(USER)).roles("USER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.availability").value(availability));
    }

    private ResultActions eligibility(long notice) throws Exception {
        return mvc.perform(get("/api/v2/announcements/" + notice + "/eligibility")
                .with(user(Long.toString(USER)).roles("USER"))).andExpect(status().isOk());
    }

    private String noticeKey(long notice) {
        return snapshots.basis(USER, notice).noticeKey();
    }

    /** 기준 키의 모양: 공고 ID:공개본 ID:availability:접수 상태:판정기 버전. 공개본이 없으면 그 자리가 글자 null이다. */
    private String key(long notice, Long ruleSetId, String availabilityAndApplicationStatus) {
        return notice + ":" + ruleSetId + ":" + availabilityAndApplicationStatus + ":" + EligibilityEvaluator.VERSION;
    }

    private long ruleSetId(long notice) {
        return jdbc.queryForObject("SELECT id FROM basic_comparison_rule_sets"
                + " WHERE announcement_id = ? AND status = 'PUBLISHED'", Long.class, notice);
    }

    private long structuredNotice() throws Exception {
        long notice = announcement();
        publish(notice, saveDraft(notice, null, 0, EligibilityFixtures.d05())).andExpect(status().isOk());
        return notice;
    }

    private void saveProfile() throws Exception {
        mvc.perform(put("/api/v2/me/eligibility-profile").with(user(Long.toString(USER)).roles("USER"))
                        .with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(
                                new SaveProfile(0L, 3, BasicComparisonFixtures.b()))))
                .andExpect(status().isOk());
    }
}
