package com.toadzip.backend.eligibility.service;

import com.toadzip.backend.eligibility.domain.EligibilityAvailability;
import com.toadzip.backend.eligibility.domain.EligibilityBasis;
import com.toadzip.backend.eligibility.domain.EligibilityDecision;
import com.toadzip.backend.eligibility.domain.EligibilityWork.Kind;
import com.toadzip.backend.eligibility.domain.EligibilityWork;
import com.toadzip.backend.eligibility.domain.EligibleNoticeDiscovered;
import com.toadzip.backend.eligibility.domain.StoredEligibilityResult;
import com.toadzip.backend.eligibility.repository.EligibilityResultRepository;
import com.toadzip.backend.eligibility.repository.EligibilityWorkRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Short write transactions only. No evaluation or entire fan-out under a row lock. */
@Service
public class EligibilityRecheckTransactions {
    /** 지금은 판정하지 못하지만 나중에 다시 판정할 수 있는 상태. */
    private static final Set<EligibilityAvailability> JUDGED_LATER = EnumSet.of(
            EligibilityAvailability.NOT_STRUCTURED, EligibilityAvailability.NOT_PUBLISHED);

    private final EligibilityWorkRepository work;
    private final EligibilityResultRepository results;
    private final EligibilitySnapshotService snapshots;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    private final int leaseSeconds;

    public EligibilityRecheckTransactions(EligibilityWorkRepository work, EligibilityResultRepository results,
            EligibilitySnapshotService snapshots, Clock clock, ApplicationEventPublisher events,
            @Value("${comparison.recheck.lease-seconds:120}") int leaseSeconds) {
        this.work = work;
        this.results = results;
        this.snapshots = snapshots;
        this.clock = clock;
        this.events = events;
        this.leaseSeconds = Math.max(1, leaseSeconds);
    }

    @Transactional
    public Optional<EligibilityWork> claim(Kind kind) {
        return work.claim(kind, clock.instant(), leaseSeconds);
    }

    @Transactional
    public boolean commit(EligibilityWork claimed, StoredEligibilityResult evaluated) {
        var basis = evaluated.basis();
        if (claimed.kind() == Kind.PROFILE && claimed.id() != basis.userId()) {
            return false;
        }
        if (!work.lockUser(basis.userId())) {
            return true;
        }
        if (claimed.kind() == Kind.PROFILE && !work.lockClaim(claimed, clock.instant())) {
            return false;
        }
        var notice = work.notice(basis.rootAnnouncementId(), true);
        if (notice.isEmpty() || notice.get().retired()) {
            return false;
        }
        if (claimed.kind() == Kind.NOTICE && !work.lockClaim(claimed, clock.instant())) {
            return false;
        }
        var current = snapshots.basis(basis.userId(), basis.rootAnnouncementId());
        if (!basis.equals(current) || !clock.instant().isBefore(claimed.leaseUntil())
                || claimed.kind() == Kind.NOTICE && claimed.id() != current.rootAnnouncementId()
                || claimed.kind() == Kind.PROFILE && claimed.revision() != current.profileVersion()) {
            return false;
        }
        work.observe(basis.rootAnnouncementId(), basis.noticeGeneration(), basis.noticeKey());
        if (notice.get().observedBasis() != null && !notice.get().observedBasis().equals(basis.noticeKey())) {
            return false;
        }
        Optional<StoredEligibilityResult> previous = results.find(basis.userId(), basis.rootAnnouncementId());
        if (previous.isPresent() && previous.get().basis().equals(basis)) {
            return true;
        }
        results.save(new StoredEligibilityResult(basis, evaluated.result(), clock.instant()));
        updateDiscovery(claimed.kind(), evaluated, previous);
        return true;
    }

    /**
     * 정정본의 신청자격이 아직 공개되지 않았거나 공고가 휴지통에 있어 판정하지 못했으면 앞서 찾은 발견을 그대로 둔다.
     * 정정공고는 신청 단위 ID가 모두 바뀌고 휴지통의 공고는 되돌아올 수 있으므로, 남아 있는 발견으로 이미 지원할 수 있던 공고인지
     * 가린다. 발견을 읽는 쪽은 판정할 수 있는 공고인지 따로 본다. 취소공고는 되돌아오지 않으므로 지운다.
     */
    private void updateDiscovery(Kind kind, StoredEligibilityResult current,
            Optional<StoredEligibilityResult> previous) {
        if (JUDGED_LATER.contains(current.basis().availability())) {
            return;
        }
        var known = results.discovery(current.basis().userId(), current.basis().rootAnnouncementId());
        List<String> eligible = eligible(current.result());
        List<String> earlier = previous.map(stored -> eligible(stored.result())).orElse(List.of());
        List<String> newlyEligible = eligible.stream().filter(option -> !earlier.contains(option)).toList();
        if (!newlyEligible.isEmpty()) {
            Instant now = clock.instant();
            UUID discoveryId = results.newDiscovery(current.basis(), newlyEligible, now);
            if (known.isEmpty() && causedByNotice(kind, current.basis(), previous)) {
                events.publishEvent(new EligibleNoticeDiscovered(current.basis().userId(),
                        current.basis().rootAnnouncementId(), current.basis().announcementId(), discoveryId, now));
            }
            return;
        }
        if (known.isPresent()) {
            results.refreshDiscovery(current.basis(), known.get().optionIds().stream()
                    .filter(eligible::contains).toList());
        }
    }

    /** 저장한 조건으로 한 바퀴를 다 판정한 뒤에 공고 쪽이 바뀌어 생긴 발견만 공고 때문으로 본다. */
    private boolean causedByNotice(Kind kind, EligibilityBasis current, Optional<StoredEligibilityResult> previous) {
        return kind == Kind.NOTICE && work.profileProgress(current.userId()).completed(current.profileVersion())
                && previous.map(stored -> current.differsOnlyByNotice(stored.basis())).orElse(true);
    }

    private List<String> eligible(EligibilityDecision result) {
        if (result == null) {
            return List.of();
        }
        return result.eligibleOptionIds();
    }

    @Transactional
    public boolean purgeRetired(EligibilityWork claimed, long userId) {
        if (!work.lockUser(userId)) {
            return true;
        }
        if (!work.lockClaim(claimed, clock.instant())) {
            return false;
        }
        var state = work.notice(claimed.id(), false);
        if (state.isEmpty() || !state.get().retired()) {
            return false;
        }
        results.delete(userId, claimed.id());
        return true;
    }

    @Transactional
    public boolean checkpoint(EligibilityWork claimed, long cursor) {
        return work.checkpoint(claimed, cursor, clock.instant());
    }

    @Transactional
    public void progress(EligibilityWork claimed, long cursor, boolean completed) {
        work.progress(claimed, cursor, completed, clock.instant());
    }

    @Transactional
    public void retry(EligibilityWork claimed, String errorCode) {
        work.retry(claimed, clock.instant(), errorCode);
    }

    @Transactional
    public void observe(long rootId, long generation, String key) {
        work.observe(rootId, generation, key);
    }
}
