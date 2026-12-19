package com.toadzip.backend.correction.apply.domain;

import java.util.Collection;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * 공고문과 지금 값이 같아 저장할 것이 하나도 없는 보정인지 정한다. 이런 보정은 거절하지 않고 '변경 없음'으로 끝내며 적용도 값을 쓰지
 * 않는다(사용자 결정). 미확정 공고 공개 요청도, 값이 같아도 주택형 관측 시각을 앞당기는 것도 저장할 변경이다.
 */
public final class UnchangedCorrection {

    private UnchangedCorrection() {
    }

    /**
     * @param changes             종류별 변경 목록(기본정보·일정·첨부·주택형·단지명 등)
     * @param advancesObservation 주택형 관측 시각을 앞당기는지. 다른 변경이 하나도 없을 때만 묻는다
     */
    public static boolean isUnchanged(boolean publishes, boolean supplyChanged, List<? extends Collection<?>> changes,
            BooleanSupplier advancesObservation) {
        return !publishes && !supplyChanged && changes.stream().allMatch(Collection::isEmpty)
                && !advancesObservation.getAsBoolean();
    }
}
