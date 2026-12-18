package com.toadzip.backend.announcement.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.time.Instant;
import org.hibernate.annotations.ColumnDefault;

/**
 * 관리자 보정과 공고문(PDF) 확정이 남긴 기록이다. 수명주기({@link AnnouncementLifecycle})와 달리 칸 단위 값 출처를 답한다. 기본정보를 관리자가
 * 고쳤는지, 접수 일정을 확인했는지, 공고 공급표(정본)를 언제 확정했는지를 갖는다.
 */
@Embeddable
public class AdminCorrection {

    /** 관리자가 기본정보 칸을 고쳤다. 이런 공고는 원천 정정 사유를 따르지 않고 정정공고로 자동으로 잇지 않는다. */
    @Column(nullable = false)
    @ColumnDefault("false")
    private boolean adminModified;

    private Instant adminUpdatedAt;

    /** 관리자가 접수 일정을 확인했다. 원천은 일정을 덮지 않는다. */
    @Column(nullable = false)
    private boolean applicationScheduleReviewed;

    /**
     * 공고 공급표(정본)를 처음 쓴 시각(PDF 보정·자동 공개·작업실 적용, 등록, JSON 등록). 비어 있으면 공급정보가 없는 공고다(기관 API의
     * 공급 값은 쓰지 않는다). 한번 세우면 정본 행을 다 지워도 확정 전으로 돌아가지 않는다.
     */
    private Instant supplyConfirmedAt;

    protected AdminCorrection() {
    }

    static AdminCorrection none() {
        return new AdminCorrection();
    }

    boolean isAdminModified() {
        return adminModified;
    }

    Instant getAdminUpdatedAt() {
        return adminUpdatedAt;
    }

    boolean isApplicationScheduleReviewed() {
        return applicationScheduleReviewed;
    }

    Instant getSupplyConfirmedAt() {
        return supplyConfirmedAt;
    }

    boolean isSupplyConfirmed() {
        return supplyConfirmedAt != null;
    }

    /** 사람이 값을 정하지 않았다(관리자 수정·정본 확정 없음). 자동 공개가 공고문으로 값을 정할 수 있는 공고다. */
    boolean isUntouched() {
        return !adminModified && !isSupplyConfirmed();
    }

    /** 원천 정정 사유를 따르는지. 관리자가 기본정보를 고친 공고는 관리자 값을 지킨다. */
    boolean followsSourceCorrectionReason() {
        return !adminModified;
    }

    /** 정제가 공고명으로 찾은 원공고에 자동으로 이어도 되는지. 관리자가 기본정보를 고친 공고는 관리자 판단을 지킨다. */
    boolean allowsAutoRevisionLink() {
        return !adminModified;
    }

    /** 접수 일정을 지키는지. 관리자가 확인한 일정은 원천과 관리자 기본정보 수정이 바꾸지 않는다. */
    boolean protectsSchedule() {
        return applicationScheduleReviewed;
    }

    void recordAdminChange(Instant now) {
        adminUpdatedAt = now;
    }

    void reviseBasicInfo(Instant now) {
        adminModified = true;
        adminUpdatedAt = now;
    }

    void confirmApplicationSchedule() {
        applicationScheduleReviewed = true;
    }

    /** 이미 확정한 공고는 처음 확정한 시각을 지킨다. */
    void confirmSupply(Instant now) {
        if (supplyConfirmedAt == null) {
            supplyConfirmedAt = now;
        }
    }
}
