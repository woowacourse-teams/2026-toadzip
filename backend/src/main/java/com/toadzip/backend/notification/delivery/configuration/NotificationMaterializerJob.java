package com.toadzip.backend.notification.delivery.configuration;

import com.toadzip.backend.notification.delivery.service.NotificationMaterializationService;
import com.toadzip.backend.notification.delivery.service.NotificationScheduleService;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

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
            if (service.materializeNextPage(clock.instant(), 200).isEmpty()) {
                return;
            }
        }
    }
}
