package com.toadzip.backend.interest.domain;

public enum NotificationInterestOutcome {
    ACTIVATED,
    ALREADY_ACTIVE,
    /** 받고 있는 알림의 받는 범위만 바꿨다. */
    UPDATED,
    NOT_ACTIVATED,
    CANCELLED,
    UNCHANGED,
    OBSERVED,
    UNKNOWN
}
