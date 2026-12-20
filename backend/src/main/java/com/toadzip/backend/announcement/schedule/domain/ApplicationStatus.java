package com.toadzip.backend.announcement.schedule.domain;

import java.util.Arrays;
import java.util.Optional;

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

    /**
     * 조회 행이 돌려준 상태 이름의 상태. 문자열을 상태로 바꾸는 방법은 이것뿐이다.
     * 이름이 없거나 모르는 값(UNKNOWN 등)이면 비어 있다.
     */
    public static Optional<ApplicationStatus> find(String name) {
        return Arrays.stream(values()).filter(status -> status.name().equals(name)).findFirst();
    }
}
