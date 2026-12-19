package com.toadzip.backend.eligibility.domain;

import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;

public record EligibilityBasis(
        long userId, long rootAnnouncementId, long announcementId, long profileVersion, long noticeGeneration,
        Long ruleSetId, String availability, String applicationStatus, String evaluatorVersion) {
    public boolean active() {
        return "AVAILABLE".equals(availability) && ApplicationStatus.isOpen(applicationStatus);
    }

    public String noticeKey() {
        return announcementId + ":" + ruleSetId + ":" + availability + ":" + applicationStatus + ":" + evaluatorVersion;
    }
}
