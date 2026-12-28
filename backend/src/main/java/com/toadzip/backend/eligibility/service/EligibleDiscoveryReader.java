package com.toadzip.backend.eligibility.service;

import com.toadzip.backend.eligibility.domain.EligibilityDecision;
import com.toadzip.backend.eligibility.domain.RegionalDiscovery;
import com.toadzip.backend.eligibility.domain.StoredEligibilityResult;
import com.toadzip.backend.eligibility.repository.EligibilityRegionMembership;
import com.toadzip.backend.eligibility.repository.EligibilityResultRepository;
import com.toadzip.backend.eligibility.repository.EligibilityResultRepository.Discovery;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 알림 작업자가 회원 요청 없이 발견의 현재 상태를 읽는다. */
@Service
@RequiredArgsConstructor
public class EligibleDiscoveryReader {
    private final EligibilityResultRepository results;
    private final EligibilitySnapshotService snapshots;
    private final EligibilityRegionMembership membership;

    /** 고른 지역의 순서를 지켜, 회원이 아직 확인하지 않은 공고에 지금도 지원할 수 있는 지역만 돌려준다. */
    @Transactional(readOnly = true)
    public RegionalDiscovery read(long userId, long rootAnnouncementId, List<String> regionCodes) {
        Optional<Discovery> found = results.discovery(userId, rootAnnouncementId)
                .filter(discovery -> discovery.acknowledgedAt() == null);
        if (found.isEmpty()) {
            return RegionalDiscovery.gone();
        }
        var current = snapshots.basis(userId, rootAnnouncementId);
        if (!current.active()) {
            return RegionalDiscovery.gone();
        }
        Optional<StoredEligibilityResult> stored = results.find(userId, current.rootAnnouncementId())
                .filter(result -> result.basis().equals(current));
        if (stored.isEmpty()) {
            return RegionalDiscovery.rechecking();
        }
        return RegionalDiscovery.current(current.announcementId(), regionCodes.stream()
                .filter(region -> covers(stored.get().result(), region)).toList());
    }

    private boolean covers(EligibilityDecision decision, String region) {
        return !decision.eligibleOptionIdsIn(region, membership).isEmpty();
    }
}
