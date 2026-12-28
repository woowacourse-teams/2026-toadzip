package com.toadzip.backend.eligibility.controller;

import static com.toadzip.backend.eligibility.domain.EligibilityWork.Kind.NOTICE;
import static com.toadzip.backend.eligibility.domain.EligibilityWork.Kind.PROFILE;
import static com.toadzip.backend.eligibility.domain.ProfileField.HOUSEHOLD_MONTHLY_INCOME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.eligibility.BasicComparisonFixtures;
import com.toadzip.backend.eligibility.EligibilityFixtures;
import com.toadzip.backend.eligibility.domain.EligibilityContent;
import com.toadzip.backend.eligibility.domain.EligibleNoticeDiscovered;
import com.toadzip.backend.eligibility.dto.EligibilityRequests.SaveProfile;
import com.toadzip.backend.eligibility.repository.EligibilityResultRepository;
import com.toadzip.backend.eligibility.service.EligibilityRecheckWorker;
import com.toadzip.backend.notification.NotificationFixtures;
import com.toadzip.backend.notification.delivery.configuration.NotificationProperties;
import com.toadzip.backend.notification.delivery.domain.ClaimedNotificationDelivery;
import com.toadzip.backend.notification.delivery.domain.NotificationSendResult;
import com.toadzip.backend.notification.delivery.repository.NotificationAudienceRepository;
import com.toadzip.backend.notification.delivery.repository.NotificationDeliveryRepository;
import com.toadzip.backend.notification.delivery.repository.NotificationOutboxRepository;
import com.toadzip.backend.notification.delivery.service.EligibleNoticeAudience;
import com.toadzip.backend.notification.delivery.service.EligibleNoticeNotificationListener;
import com.toadzip.backend.notification.delivery.service.NotificationDeliveryService;
import com.toadzip.backend.notification.delivery.service.NotificationMaterializationFailure;
import com.toadzip.backend.notification.delivery.service.NotificationMaterializationService;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.node.ObjectNode;

/** 관심 지역에서 지원 가능한 공고만 받는 알림을 판정부터 발송까지 잇는다. 공고 fixture의 신청 단위는 경남 사천시(48240)에 있다. */
@RecordApplicationEvents
class EligibleNoticeNotificationIntegrationTest extends EligibilityIntegrationSupport {
    private static final String SACHEON = "48240";
    @Autowired EligibilityRecheckWorker worker;
    @Autowired EligibilityResultRepository results;
    @Autowired NotificationMaterializationService materializer;
    @Autowired NotificationAudienceRepository audience;
    @Autowired EligibleNoticeAudience eligibleAudience;
    @Autowired NotificationDeliveryRepository deliveries;
    @Autowired ApplicationEvents events;
    private final List<ClaimedNotificationDelivery> sent = new ArrayList<>();
    private Instant now;

    @BeforeEach
    void subscriber() {
        now = clock.instant();
        // 앞선 테스트가 남긴 공고의 재판정이 이 테스트의 작업보다 먼저 잡히지 않게 한다.
        jdbc.update("UPDATE comparison_notice_rechecks SET state='DONE',claim_token=NULL,lease_until=NULL");
    }

    @Test
    void 새로_공개된_공고에_지원할_수_있으면_관심_지역_이름으로_한번_알린다() throws Exception {
        saveProfile(0, 3000000);
        subscribe(SACHEON, true);
        long notice = publishedNotice();

        deliverDiscoveries();

        assertThat(inboxMessages()).containsExactly("경상남도 사천시에 내 조건에 맞는 공고가 있어요.");
        assertThat(sent).singleElement().satisfies(delivery -> {
            assertThat(delivery.announcementId()).isEqualTo(notice);
            assertThat(delivery.pushBody())
                    .isEqualTo("경상남도 사천시에 내 조건에 맞는 공고가 있어요. 알림 보관함에서 확인해 주세요.");
        });
        mvc.perform(get("/api/v1/notifications").with(user(Long.toString(USER)).roles("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].type").value("ANNOUNCEMENT_CREATED"))
                .andExpect(jsonPath("$.items[0].content.type").value("ELIGIBLE_ANNOUNCEMENT"));
    }

    @Test
    void 관심_지역_밖에서만_지원할_수_있으면_알리지_않는다() throws Exception {
        saveProfile(0, 3000000);
        subscribe("11", true);
        publishedNotice();

        deliverDiscoveries();

        assertThat(discovered()).hasSize(1);
        assertThat(outboxStatuses()).isEmpty();
    }

    @Test
    void 지원할_수_없는_공고는_알리지_않는다() throws Exception {
        saveProfile(0, 5000000);
        subscribe(SACHEON, true);
        publishedNotice();

        assertThat(discovered()).isEmpty();
    }

    @Test
    void 회원이_조건을_고쳐서_지원할_수_있게_된_공고는_알리지_않는다() throws Exception {
        publishedNotice();
        saveProfile(0, 5000000);
        subscribe(SACHEON, true);

        saveProfile(1, 3000000);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM comparison_discoveries WHERE user_id=?", Long.class, USER))
                .isOne();
        assertThat(discovered()).isEmpty();
    }

    @Test
    void 이미_지원할_수_있던_공고는_정정되어도_다시_알리지_않는다() throws Exception {
        saveProfile(0, 3000000);
        subscribe(SACHEON, true);
        long original = publishedNotice();
        deliverDiscoveries();
        results.acknowledge(USER, original, results.discovery(USER, original).orElseThrow().eventId(), now);

        long correction = correctionOf(original);
        runNoticeRechecks();
        assertThat(results.find(USER, original).orElseThrow().result()).isNull();
        publish(correction, saveDraft(correction, null, 0, renumbered())).andExpect(status().isOk());
        runNoticeRechecks();

        assertThat(results.discovery(USER, original).orElseThrow().optionIds()).allMatch(id -> id.endsWith("-again"));
        assertThat(discovered()).hasSize(1);
    }

    @Test
    void 휴지통에_넣었다_되돌린_공고는_다시_알리지_않는다() throws Exception {
        saveProfile(0, 3000000);
        subscribe(SACHEON, true);
        long notice = publishedNotice();
        deliverDiscoveries();

        jdbc.update("UPDATE announcements SET admin_deleted=true WHERE id=?", notice);
        rejudge(notice);
        assertThat(results.find(USER, notice).orElseThrow().result()).isNull();
        jdbc.update("UPDATE announcements SET admin_deleted=false WHERE id=?", notice);
        rejudge(notice);

        assertThat(results.find(USER, notice).orElseThrow().result()).isNotNull();
        assertThat(discovered()).hasSize(1);
    }

    @Test
    void 지원할_수_없던_공고가_정정되어_지원할_수_있게_되면_알린다() throws Exception {
        saveProfile(0, 3000000);
        subscribe(SACHEON, true);
        long notice = publishedNotice();
        jdbc.update("DELETE FROM comparison_discoveries WHERE user_id=?", USER);
        storeIneligible(notice, "evaluator_version");
        events.clear();

        rejudge(notice);

        assertThat(discovered()).hasSize(1);
    }

    @Test
    void 판정_방식이_바뀌어_지원할_수_있게_된_공고는_알리지_않는다() throws Exception {
        saveProfile(0, 3000000);
        subscribe(SACHEON, true);
        long notice = publishedNotice();
        jdbc.update("DELETE FROM comparison_discoveries WHERE user_id=?", USER);
        storeIneligible(notice, "'이전 판정 방식'");
        events.clear();

        rejudge(notice);

        assertThat(results.discovery(USER, notice)).isPresent();
        assertThat(discovered()).isEmpty();
    }

    @Test
    void 고친_조건으로_아직_다_판정하지_못했으면_공고_재판정이_먼저_찾아도_알리지_않는다() throws Exception {
        long notice = publishedNotice();
        saveProfile(0, 5000000);
        subscribe(SACHEON, true);
        requestProfile(1, 3000000);
        jdbc.update("UPDATE comparison_notice_rechecks SET state='PENDING',cursor_user_id=0,"
                + "next_attempt_at='1970-01-01 UTC' WHERE announcement_id=?", notice);

        assertThat(worker.runOnce(NOTICE)).isTrue();

        assertThat(results.discovery(USER, notice)).isPresent();
        assertThat(discovered()).isEmpty();
    }

    @Test
    void 지원_가능한_공고만_받는_지역은_자격과_무관한_새_공고_알림에서_뺀다() {
        var fixtures = new NotificationFixtures(entities, jdbc);
        var announcement = fixtures.announcement();
        fixtures.link(announcement, fixtures.complex(SACHEON, "4824025000"));
        fixtures.event(announcement);
        subscribe(SACHEON, true);
        fixtures.user(USER + 1);
        fixtures.subscribe(USER + 1, "REGION", SACHEON, NotificationFixtures.NOW.minusSeconds(60));
        jdbc.update("UPDATE notification_subscriptions SET activated_at=? WHERE user_id=?",
                Timestamp.from(NotificationFixtures.NOW.minusSeconds(60)), USER);

        materializer.materializeNextPage(NotificationFixtures.NOW, 200);

        assertThat(jdbc.queryForList("SELECT user_id FROM user_notifications", Long.class)).containsExactly(USER + 1);
    }

    @Test
    void 알리기_전에_회원이_이미_확인한_공고는_알리지_않는다() throws Exception {
        saveProfile(0, 3000000);
        subscribe(SACHEON, true);
        long notice = publishedNotice();
        appendDiscoveries();
        results.acknowledge(USER, notice, results.discovery(USER, notice).orElseThrow().eventId(), now);

        materializer.materializeNextPage(now, 200);

        assertThat(inboxMessages()).isEmpty();
        assertThat(outboxStatuses()).containsExactly("SKIPPED");
    }

    @Test
    void 알리기_전에_회원이_조건을_고쳐_새로_찾은_공고로_바뀌어도_알린다() throws Exception {
        saveProfile(0, 3000000);
        subscribe(SACHEON, true);
        long notice = publishedNotice();
        appendDiscoveries();
        jdbc.update("UPDATE comparison_discoveries SET event_id=gen_random_uuid() WHERE user_id=? AND announcement_id=?",
                USER, notice);

        materializer.materializeNextPage(now, 200);

        assertThat(inboxMessages()).hasSize(1);
    }

    @Test
    void 다시_판정하는_동안은_기다렸다가_여전히_지원할_수_있으면_알린다() throws Exception {
        saveProfile(0, 3000000);
        subscribe(SACHEON, true);
        long notice = publishedNotice();
        appendDiscoveries();
        jdbc.update("UPDATE comparison_notice_rechecks SET generation=generation+1,state='PENDING',cursor_user_id=0,"
                + "next_attempt_at='1970-01-01 UTC' WHERE announcement_id=?", notice);

        materializer.materializeNextPage(now, 200);
        assertThat(inboxMessages()).isEmpty();
        assertThat(outboxStatuses()).containsExactly("PENDING");

        assertThat(worker.runOnce(NOTICE)).isTrue();
        materializer.materializeNextPage(now.plusSeconds(60), 200);
        assertThat(inboxMessages()).hasSize(1);
        assertThat(discovered()).hasSize(1);
    }

    @Test
    void 판정_결과를_읽지_못한_이벤트만_미뤄_뒤의_이벤트를_막지_않는다() throws Exception {
        saveProfile(0, 3000000);
        subscribe(SACHEON, true);
        publishedNotice();
        appendDiscoveries();
        jdbc.update("UPDATE comparison_latest_results SET result='{\"unknown\":1}' WHERE user_id=?", USER);

        assertThatThrownBy(() -> materializer.materializeNextPage(now, 200))
                .isInstanceOfSatisfying(NotificationMaterializationFailure.class,
                        failure -> materializer.postponeFailed(failure.event(), now));

        assertThat(materializer.materializeNextPage(now, 200)).isEmpty();
        assertThat(jdbc.queryForList("SELECT status || ':' || last_error_code FROM notification_outbox_events"
                + " WHERE recipient_user_id=?", String.class, USER)).containsExactly("PENDING:MATERIALIZATION_FAILED");
    }

    @Test
    void 보관함에_넣은_뒤_지원할_수_없게_되면_기기로_보내지_않는다() throws Exception {
        saveProfile(0, 3000000);
        subscribe(SACHEON, true);
        publishedNotice();
        appendDiscoveries();
        materializer.materializeNextPage(now, 200);

        saveProfile(1, 5000000);
        deliver(now.plusSeconds(120));

        assertThat(sent).isEmpty();
        assertThat(deliveryStatuses()).containsExactly("SKIPPED");
    }

    @Test
    void 기기로_보내기_직전에_다시_판정하는_중이면_나중에_다시_시도한다() throws Exception {
        saveProfile(0, 3000000);
        subscribe(SACHEON, true);
        publishedNotice();
        appendDiscoveries();
        materializer.materializeNextPage(now, 200);
        requestProfile(1, 2900000);

        deliver(now.plusSeconds(120));
        assertThat(sent).isEmpty();
        assertThat(deliveryStatuses()).containsExactly("RETRY");

        assertThat(worker.runOnce(PROFILE)).isTrue();
        deliver(now.plusSeconds(600));
        assertThat(sent).hasSize(1);
        assertThat(deliveryStatuses()).containsExactly("SENT");
    }

    @Test
    void 회원을_지우면_그_회원의_판정에서_나온_알림_이벤트도_지운다() throws Exception {
        saveProfile(0, 3000000);
        subscribe(SACHEON, true);
        publishedNotice();
        appendDiscoveries();
        materializer.materializeNextPage(now, 200);
        assertThat(outboxStatuses()).containsExactly("COMPLETED");

        jdbc.update("DELETE FROM users WHERE id=?", USER);

        assertThat(outboxStatuses()).isEmpty();
    }

    private void deliverDiscoveries() {
        appendDiscoveries();
        materializer.materializeNextPage(now, 200);
        deliver(now.plusSeconds(120));
    }

    /** 테스트 트랜잭션은 커밋되지 않아 리스너가 스스로 돌지 않는다. 판정이 낸 이벤트를 발행이 켜진 저장소로 넘긴다. */
    private void appendDiscoveries() {
        var enabled = new NotificationProperties(true, true, true, now.minus(Duration.ofDays(1)), "");
        var outbox = new NotificationOutboxRepository(jdbc, enabled, clock, json);
        var listener = new EligibleNoticeNotificationListener(outbox, eligibleAudience);
        discovered().forEach(listener::appendEligibleNotice);
    }

    private List<EligibleNoticeDiscovered> discovered() {
        return events.stream(EligibleNoticeDiscovered.class).toList();
    }

    /** 발송은 DB 트랜잭션 밖에서만 돌 수 있어, 테스트가 되돌리려고 잡아 둔 트랜잭션을 발송 동안만 없는 것으로 보인다. */
    private void deliver(Instant at) {
        var service = new NotificationDeliveryService(deliveries, audience, eligibleAudience, delivery -> {
            sent.add(delivery);
            return new NotificationSendResult(NotificationSendResult.Status.ACCEPTED, "projects/test/1", null, null);
        }, transactions, Clock.fixed(at, ZoneOffset.UTC));
        TransactionSynchronizationManager.setActualTransactionActive(false);
        try {
            service.deliverAvailable(20);
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(true);
        }
    }

    private long publishedNotice() throws Exception {
        long notice = announcement();
        publish(notice, saveDraft(notice, null, 0, EligibilityFixtures.d05())).andExpect(status().isOk());
        assertThat(worker.runOnce(NOTICE)).isTrue();
        return notice;
    }

    private long correctionOf(long original) {
        long correction = announcement();
        jdbc.update("UPDATE announcements SET previous_announcement_id=?,status='CORRECTION' WHERE id=?", original,
                correction);
        return correction;
    }

    /** 정정공고는 공급행이 새로 만들어져 내용이 같아도 신청 단위 ID가 모두 바뀐다. */
    private EligibilityContent renumbered() {
        var content = (ObjectNode) json.valueToTree(EligibilityFixtures.d05());
        content.path("options").forEach(option -> ((ObjectNode) option)
                .put("id", option.path("id").asString() + "-again"));
        return json.treeToValue(content, EligibilityContent.class);
    }

    private void runNoticeRechecks() {
        for (int index = 0; index < 4; index++) {
            worker.runOnce(NOTICE);
        }
    }

    /** 공고 쪽 기준이 지금과 달랐을 때 지원할 수 없다고 판정한 결과로 되돌린다. */
    private void storeIneligible(long notice, String evaluatorVersion) {
        jdbc.update("UPDATE comparison_latest_results SET notice_generation=notice_generation-1,result=NULL,"
                + "evaluator_version=" + evaluatorVersion + " WHERE user_id=? AND announcement_id=?", USER, notice);
    }

    private void rejudge(long notice) {
        jdbc.update("UPDATE comparison_notice_rechecks SET state='PENDING',cursor_user_id=0,"
                + "next_attempt_at='1970-01-01 UTC' WHERE announcement_id=?", notice);
        assertThat(worker.runOnce(NOTICE)).isTrue();
    }

    private void saveProfile(long version, long income) throws Exception {
        requestProfile(version, income);
        assertThat(worker.runOnce(PROFILE)).isTrue();
    }

    private void requestProfile(long version, long income) throws Exception {
        mvc.perform(put("/api/v2/me/eligibility-profile").with(user(Long.toString(USER)).roles("USER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(
                                new SaveProfile(version, 3, BasicComparisonFixtures.with(
                                        BasicComparisonFixtures.b(), HOUSEHOLD_MONTHLY_INCOME, income)))))
                .andExpect(status().isOk());
    }

    private void subscribe(String region, boolean eligibleOnly) {
        var fixtures = new NotificationFixtures(entities, jdbc);
        fixtures.subscribe(USER, "REGION", region, now.minusSeconds(60));
        fixtures.device(USER);
        jdbc.update("UPDATE notification_subscriptions SET eligible_only=?,expires_at=? WHERE user_id=?", eligibleOnly,
                Timestamp.from(now.plus(Duration.ofDays(30))), USER);
    }

    private List<String> inboxMessages() {
        return jdbc.queryForList("SELECT content::jsonb->>'message' FROM user_notifications WHERE user_id=?",
                String.class, USER);
    }

    private List<String> outboxStatuses() {
        return jdbc.queryForList("SELECT status FROM notification_outbox_events WHERE recipient_user_id=?",
                String.class, USER);
    }

    private List<String> deliveryStatuses() {
        return jdbc.queryForList("SELECT d.status FROM notification_deliveries d"
                + " JOIN user_notifications n ON n.id=d.notification_id WHERE n.user_id=?", String.class, USER);
    }
}
