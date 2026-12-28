package com.toadzip.backend.notification.delivery.configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.toadzip.backend.notification.delivery.domain.PendingNotificationEvent;
import com.toadzip.backend.notification.delivery.service.NotificationMaterializationFailure;
import com.toadzip.backend.notification.delivery.service.NotificationMaterializationService;
import com.toadzip.backend.notification.delivery.service.NotificationScheduleService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class NotificationJobConfigurationTest {
    @Test
    void 기본값은_생성_스케줄러를_등록하지_않고_활성화_설정에만_등록한다() {
        var context = new ApplicationContextRunner()
                .withUserConfiguration(NotificationJobConfiguration.class, NotificationMaterializerJob.class)
                .withBean(Clock.class, Clock::systemUTC)
                .withBean(NotificationScheduleService.class, () -> mock(NotificationScheduleService.class))
                .withBean(NotificationMaterializationService.class, () -> mock(NotificationMaterializationService.class));
        context.run(application -> assertThat(application).doesNotHaveBean(NotificationMaterializerJob.class));
        context.withPropertyValues("app.notification.materializer-enabled=true").run(application -> {
            assertThat(application).hasSingleBean(NotificationMaterializerJob.class);
            assertThat(application).hasBean("notificationMaterializerScheduler");
        });
    }

    @Test
    void 한번_실행에서_최대_200페이지만_처리한다() {
        var service = mock(NotificationMaterializationService.class);
        Instant now = Instant.parse("2026-10-13T00:00:00Z");
        when(service.materializeNextPage(now, 200)).thenReturn(OptionalInt.of(200));
        materializerJob(service, now).materialize();
        verify(service, times(200)).materializeNextPage(now, 200);
    }

    @Test
    void 알릴_회원이_없는_이벤트가_이어져도_이벤트가_없을_때까지_처리한다() {
        var service = mock(NotificationMaterializationService.class);
        Instant now = Instant.parse("2026-10-13T00:00:00Z");
        when(service.materializeNextPage(now, 200))
                .thenReturn(OptionalInt.of(0), OptionalInt.of(0), OptionalInt.of(3), OptionalInt.empty());
        materializerJob(service, now).materialize();
        verify(service, times(4)).materializeNextPage(now, 200);
    }

    @Test
    void 이벤트_하나가_실패하면_그_이벤트만_미루고_이어서_처리한다() {
        var service = mock(NotificationMaterializationService.class);
        Instant now = Instant.parse("2026-10-13T00:00:00Z");
        var event = new PendingNotificationEvent(7, 1, now, null, 0, null, null);
        var failure = mock(NotificationMaterializationFailure.class);
        when(failure.event()).thenReturn(event);
        when(failure.getCause()).thenReturn(new IllegalStateException("읽지 못함"));
        when(service.materializeNextPage(now, 200)).thenThrow(failure).thenReturn(OptionalInt.of(1), OptionalInt.empty());

        materializerJob(service, now).materialize();

        verify(service).postponeFailed(event, now);
        verify(service, times(3)).materializeNextPage(now, 200);
    }

    private NotificationMaterializerJob materializerJob(NotificationMaterializationService service, Instant now) {
        return new NotificationMaterializerJob(service, Clock.fixed(now, ZoneOffset.UTC),
                mock(NotificationScheduleService.class), new NotificationProperties(false, true, false, null, null));
    }

    @Test
    void 일정도_발행_활성화_설정에만_현재_시각으로_발행한다() {
        var schedules = mock(NotificationScheduleService.class);
        var materializer = mock(NotificationMaterializationService.class);
        Instant now = Instant.parse("2026-10-13T00:00:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        new NotificationMaterializerJob(materializer, clock, schedules,
                new NotificationProperties(false, true, false, null, null)).publishSchedules();
        verifyNoInteractions(schedules);
        new NotificationMaterializerJob(materializer, clock, schedules,
                new NotificationProperties(true, true, false, now.minusSeconds(1), null)).publishSchedules();
        verify(schedules).publishDue(now);
    }
}
