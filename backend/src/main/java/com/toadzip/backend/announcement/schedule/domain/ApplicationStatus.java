package com.toadzip.backend.announcement.schedule.domain;

import java.util.Arrays;

public enum ApplicationStatus {
    BEFORE_APPLICATION,
    APPLYING,
    CONDITIONAL,
    CLOSED,
    CANCELLED;

    /** 접수가 끝났거나 취소된 상태. */
    public boolean isFinished() {
        return this == CLOSED || this == CANCELLED;
    }

    /** 저장소가 돌려준 상태 이름이 끝난 상태인지. 이름이 없거나 모르는 값이면 끝나지 않은 것으로 본다. */
    public static boolean isFinished(String name) {
        return Arrays.stream(values()).anyMatch(status -> status.isFinished() && status.name().equals(name));
    }
}
