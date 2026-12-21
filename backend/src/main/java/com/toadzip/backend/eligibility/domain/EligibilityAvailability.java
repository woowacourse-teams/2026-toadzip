package com.toadzip.backend.eligibility.domain;

import java.util.Arrays;
import java.util.Optional;

/**
 * 신청자격을 판정할 수 있는 공고인가.
 *
 * <p>상수 이름이 응답의 {@code availability}, 저장된 판정 결과의 {@code availability} 칸, 공고 기준 키
 * ({@link EligibilityBasis#noticeKey})에 글자 그대로 나간다. 이름을 바꾸면 저장된 결과가 모두 오래된 것으로 보여 다시 판정한다.
 */
public enum EligibilityAvailability {
    /** 공개된 공고에 공개한 신청자격 내용이 있어 판정할 수 있다. */
    AVAILABLE,
    /** 공개된 공고지만 공개한 신청자격 내용이 없다. */
    NOT_STRUCTURED,
    /** 공개 전이거나 휴지통에 있는 공고다. */
    NOT_PUBLISHED,
    /** 취소공고다. */
    CANCELLED;

    /** 공개되지 않았으면 다른 것을 보지 않고, 공개된 공고는 취소 여부를 신청자격 내용이 있는지보다 먼저 본다. */
    public static EligibilityAvailability of(boolean published, boolean cancelled, boolean structured) {
        if (!published) {
            return NOT_PUBLISHED;
        }
        if (cancelled) {
            return CANCELLED;
        }
        if (!structured) {
            return NOT_STRUCTURED;
        }
        return AVAILABLE;
    }

    /** 저장된 이름의 값. 이름이 없거나 모르는 값이면 비어 있다. */
    public static Optional<EligibilityAvailability> find(String name) {
        return Arrays.stream(values()).filter(availability -> availability.name().equals(name)).findFirst();
    }

    public boolean isAvailable() {
        return this == AVAILABLE;
    }
}
