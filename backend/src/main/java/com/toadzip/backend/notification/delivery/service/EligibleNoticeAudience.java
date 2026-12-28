package com.toadzip.backend.notification.delivery.service;

import com.toadzip.backend.eligibility.domain.RegionalDiscovery;
import com.toadzip.backend.eligibility.service.EligibleDiscoveryReader;
import com.toadzip.backend.notification.delivery.repository.NotificationAudienceRepository;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** '내 조건에 맞는 공고만' 받는 관심 지역 알림을 지금 받아도 되는지. 구독과 판정이 모두 그대로여야 한다. */
@Service
@RequiredArgsConstructor
public class EligibleNoticeAudience {
    private final NotificationAudienceRepository audience;
    private final EligibleDiscoveryReader discoveries;

    /** 받을 수 있는 구독 지역을 더 구체적인 지역부터 돌려준다. */
    public RegionalDiscovery find(long userId, long rootAnnouncementId, Instant occurredAt, Instant now) {
        List<String> regions = audience.eligibleOnlyRegions(userId, occurredAt, now);
        if (regions.isEmpty()) {
            return RegionalDiscovery.gone();
        }
        return discoveries.read(userId, rootAnnouncementId, regions);
    }
}
