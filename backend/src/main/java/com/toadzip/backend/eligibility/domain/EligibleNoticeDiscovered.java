package com.toadzip.backend.eligibility.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * 공고가 공개·정정되거나 신청자격이 확인되어 회원이 그 공고에 처음 지원할 수 있게 됐다. rootAnnouncementId는 정정이 이어져도 같은 원공고다.
 * 회원이 조건을 고쳐서 생긴 발견과, 이미 지원할 수 있던 공고가 정정되어 생긴 발견에는 내지 않는다.
 */
public record EligibleNoticeDiscovered(long userId, long rootAnnouncementId, long announcementId, UUID discoveryId,
        Instant discoveredAt) {
}
