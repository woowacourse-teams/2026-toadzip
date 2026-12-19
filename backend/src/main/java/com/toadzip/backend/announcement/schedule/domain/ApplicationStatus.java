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

    /** 저장소·SQL이 돌려준 상태 이름의 상태. 이름이 없거나 모르는 값(UNKNOWN 등)이면 비어 있다. */
    public static Optional<ApplicationStatus> find(String name) {
        return Arrays.stream(values()).filter(status -> status.name().equals(name)).findFirst();
    }

    /** 저장소가 돌려준 상태 이름이 끝난 상태인지. 이름이 없거나 모르는 값이면 끝나지 않은 것으로 본다. */
    public static boolean isFinished(String name) {
        return find(name).filter(ApplicationStatus::isFinished).isPresent();
    }

    /** 저장소가 돌려준 상태 이름이 아직 끝나지 않은 알려진 상태(공고중·접수중·조건부)인지. 모르는 값은 열린 것으로 보지 않는다. */
    public static boolean isOpen(String name) {
        return find(name).filter(status -> !status.isFinished()).isPresent();
    }
}
