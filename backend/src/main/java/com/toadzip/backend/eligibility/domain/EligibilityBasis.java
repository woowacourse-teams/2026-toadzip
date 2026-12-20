package com.toadzip.backend.eligibility.domain;

import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;

public record EligibilityBasis(
        long userId, long rootAnnouncementId, long announcementId, long profileVersion, long noticeGeneration,
        Long ruleSetId, EligibilityAvailability availability, String applicationStatus, String evaluatorVersion) {
    public boolean active() {
        return available() && ApplicationStatus.isOpen(applicationStatus);
    }

    public boolean available() {
        return availability.isAvailable();
    }

    public String noticeKey() {
        return announcementId + ":" + ruleSetId + ":" + availability.name() + ":" + applicationStatus + ":"
                + evaluatorVersion;
    }
}
