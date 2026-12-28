package com.toadzip.backend.eligibility.domain;

import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;

public record EligibilityBasis(
        long userId, long rootAnnouncementId, long announcementId, long profileVersion, long noticeGeneration,
        Long ruleSetId, EligibilityAvailability availability, String applicationStatus, String evaluatorVersion) {
    /** 접수 상태는 판정 결과와 함께 저장되는 글자라 모르는 값(UNKNOWN)도 담긴다. 모르는 값은 열린 것으로 보지 않는다. */
    public boolean active() {
        return available() && ApplicationStatus.find(applicationStatus)
                .filter(status -> !status.isFinished())
                .isPresent();
    }

    public boolean available() {
        return availability.isAvailable();
    }

    /** 회원 조건과 판정 방식은 그대로이고 공고 쪽만 바뀌었다. */
    public boolean differsOnlyByNotice(EligibilityBasis previous) {
        return profileVersion == previous.profileVersion && evaluatorVersion.equals(previous.evaluatorVersion);
    }

    public String noticeKey() {
        return announcementId + ":" + ruleSetId + ":" + availability.name() + ":" + applicationStatus + ":"
                + evaluatorVersion;
    }
}
