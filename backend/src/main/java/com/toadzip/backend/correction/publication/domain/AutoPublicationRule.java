package com.toadzip.backend.correction.publication.domain;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;

/**
 * 자동 공개가 공고문으로 값을 정해도 되는 공고인지 정한다. 사람이 값을 정하지 않았고(관리자 수정·정본 확정 없음) 휴지통이 아니며, 확인할
 * 원천 변경이 없고 취소공고가 아니어야 한다. 이미 공개된 공고도 이 조건이면 자동 확정한다. 보정 절차의 판단이라 공고가 아니라 여기에 둔다.
 */
public final class AutoPublicationRule {

    private AutoPublicationRule() {
    }

    public static boolean allows(Announcement announcement) {
        return !announcement.isAdminModified() && !announcement.isSupplyConfirmed() && !announcement.isAdminDeleted()
                && !announcement.isSourceReviewRequired()
                && announcement.getStatus() != AnnouncementPublicationType.CANCELLATION;
    }
}
