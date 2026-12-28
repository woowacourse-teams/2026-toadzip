package com.toadzip.backend.notification.delivery.configuration;

import com.toadzip.backend.notification.delivery.service.NotificationMaterializationFailure;
import com.toadzip.backend.notification.delivery.service.NotificationMaterializationService;
import com.toadzip.backend.notification.delivery.service.NotificationScheduleService;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.notification.materializer-enabled", havingValue = "true")
class NotificationMaterializerJob {
    /** 회원 한 명짜리 이벤트가 몰려도 한 번에 비울 수 있게 넉넉히 둔다. 일정 알림 발행이 같은 스레드를 쓰므로 끝은 있어야 한다. */
    private static final int MAX_PAGES = 200;
    private final NotificationMaterializationService service;
    private final Clock clock;
    private final NotificationScheduleService schedules;
    private final NotificationProperties properties;

    @Scheduled(fixedDelay = 60000, scheduler = "notificationMaterializerScheduler")
    public void publishSchedules() {
        if (properties.publisherEnabled()) {
            schedules.publishDue(clock.instant());
        }
    }

    @Scheduled(fixedDelayString = "${app.notification.materializer-delay:10000}",
            scheduler = "notificationMaterializerScheduler")
    public void materialize() {
        for (int page = 0; page < MAX_PAGES; page++) {
            if (!materializeNextPage()) {
                return;
            }
        }
    }

    /** 처리할 이벤트가 남아 있을 수 있는지. 이벤트 하나가 실패하면 그 이벤트만 미루고 이어 간다. */
    private boolean materializeNextPage() {
        try {
            return service.materializeNextPage(clock.instant(), 200).isPresent();
        }
        catch (NotificationMaterializationFailure failure) {
            log.error("notification_materialization_failed eventId={} errorType={}", failure.event().id(),
                    failure.getCause().getClass().getSimpleName(), failure);
            service.postponeFailed(failure.event(), clock.instant());
            return true;
        }
    }
}
