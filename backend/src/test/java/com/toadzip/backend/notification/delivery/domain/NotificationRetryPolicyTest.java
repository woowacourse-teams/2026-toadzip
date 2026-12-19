package com.toadzip.backend.notification.delivery.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.notification.delivery.domain.NotificationSendResult.Status;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class NotificationRetryPolicyTest {
    private final NotificationRetryPolicy policy = new NotificationRetryPolicy();
    private final Instant now = Instant.parse("2026-10-13T00:00:00Z");

    @Test
    void 지수_재시도는_지터와_한시간_상한을_적용한다() {
        assertThat(policy.nextAttemptAt(now, 1, null, Duration.ofSeconds(3)))
                .isEqualTo(Instant.parse("2026-10-13T00:01:03Z"));
        assertThat(policy.nextAttemptAt(now, 2, null, Duration.ZERO))
                .isEqualTo(Instant.parse("2026-10-13T00:02:00Z"));
        assertThat(policy.nextAttemptAt(now, 8, null, Duration.ofSeconds(15)))
                .isEqualTo(Instant.parse("2026-10-13T01:00:00Z"));
    }

    @Test
    void 서버가_요청한_재시도_하한을_지킨다() {
        assertThat(policy.nextAttemptAt(now, 1, now.plusSeconds(7200), Duration.ZERO))
                .isEqualTo(Instant.parse("2026-10-13T02:00:00Z"));
    }

    @Test
    void 여덟번째_실패나_발생후_24시간에는_종료한다() {
        assertThat(policy.isExhausted(7, now, now.plusSeconds(86399))).isFalse();
        assertThat(policy.isExhausted(8, now, now)).isTrue();
        assertThat(policy.isExhausted(1, now, now.plusSeconds(86400))).isTrue();
    }

    @Test
    void 재시도_가능한_실패는_다음_시도가_창_안이면_재시도로_남긴다() {
        var outcome = policy.outcome(1, now, result(Status.RETRYABLE, null), now, Duration.ofSeconds(3));

        assertThat(outcome).isEqualTo(new NotificationDeliveryOutcome(NotificationDeliveryStatus.RETRY.name(),
                Instant.parse("2026-10-13T00:01:03Z"), null, false));
    }

    @Test
    void 다음_시도가_창이_닫히는_시각과_같으면_실패로_끝낸다() {
        Instant sentAt = now.plusSeconds(86400 - 60);

        var outcome = policy.outcome(1, now, result(Status.RETRYABLE, null), sentAt, Duration.ZERO);

        assertThat(outcome).isEqualTo(new NotificationDeliveryOutcome(NotificationDeliveryStatus.FAILED.name(),
                sentAt, sentAt, false));
    }

    @Test
    void 다음_시도가_창이_닫히기_1초_전이면_재시도한다() {
        Instant sentAt = now.plusSeconds(86400 - 61);

        var outcome = policy.outcome(1, now, result(Status.RETRYABLE, null), sentAt, Duration.ZERO);

        assertThat(outcome.status()).isEqualTo(NotificationDeliveryStatus.RETRY.name());
        assertThat(outcome.nextAttemptAt()).isEqualTo(now.plusSeconds(86399));
        assertThat(outcome.finishedAt()).isNull();
    }

    @Test
    void 여덟번째_시도의_재시도_가능한_실패는_실패로_끝낸다() {
        var outcome = policy.outcome(8, now, result(Status.RETRYABLE, null), now, Duration.ZERO);

        assertThat(outcome).isEqualTo(new NotificationDeliveryOutcome(NotificationDeliveryStatus.FAILED.name(),
                now, now, false));
    }

    @Test
    void 창이_닫힌_뒤의_재시도_가능한_실패는_실패로_끝낸다() {
        Instant sentAt = now.plusSeconds(86400);

        var outcome = policy.outcome(1, now, result(Status.RETRYABLE, null), sentAt, Duration.ZERO);

        assertThat(outcome.status()).isEqualTo(NotificationDeliveryStatus.FAILED.name());
    }

    @Test
    void 서버가_요청한_재시도_시각이_창_밖이면_실패로_끝낸다() {
        var outcome = policy.outcome(1, now, result(Status.RETRYABLE, now.plusSeconds(86400)), now, Duration.ZERO);

        assertThat(outcome.status()).isEqualTo(NotificationDeliveryStatus.FAILED.name());
    }

    @Test
    void 서버가_요청한_재시도_시각이_창_안이면_그_시각에_재시도한다() {
        var outcome = policy.outcome(1, now, result(Status.RETRYABLE, now.plusSeconds(86399)), now, Duration.ZERO);

        assertThat(outcome.status()).isEqualTo(NotificationDeliveryStatus.RETRY.name());
        assertThat(outcome.nextAttemptAt()).isEqualTo(now.plusSeconds(86399));
    }

    @Test
    void 수락된_발송은_보냄으로_끝낸다() {
        var outcome = policy.outcome(1, now, result(Status.ACCEPTED, null), now, Duration.ZERO);

        assertThat(outcome).isEqualTo(new NotificationDeliveryOutcome(NotificationDeliveryStatus.SENT.name(),
                now, now, false));
    }

    @Test
    void 건너뛴_발송은_기기를_끄지_않고_건너뜀으로_끝낸다() {
        var outcome = policy.outcome(1, now, result(Status.SKIPPED, null), now, Duration.ZERO);

        assertThat(outcome).isEqualTo(new NotificationDeliveryOutcome(NotificationDeliveryStatus.SKIPPED.name(),
                now, now, false));
    }

    @Test
    void 등록이_무효인_기기는_건너뜀으로_끝내고_기기를_끈다() {
        var outcome = policy.outcome(1, now, result(Status.INVALID_REGISTRATION, null), now, Duration.ZERO);

        assertThat(outcome).isEqualTo(new NotificationDeliveryOutcome(NotificationDeliveryStatus.SKIPPED.name(),
                now, now, true));
    }

    @Test
    void 영구_실패는_창_안이어도_실패로_끝낸다() {
        var outcome = policy.outcome(1, now, result(Status.PERMANENT_FAILURE, null), now, Duration.ZERO);

        assertThat(outcome).isEqualTo(new NotificationDeliveryOutcome(NotificationDeliveryStatus.FAILED.name(),
                now, now, false));
    }

    private static NotificationSendResult result(Status status, Instant retryAfter) {
        return new NotificationSendResult(status, null, null, retryAfter);
    }
}
