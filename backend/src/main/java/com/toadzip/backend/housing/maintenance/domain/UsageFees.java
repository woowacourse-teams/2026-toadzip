package com.toadzip.backend.housing.maintenance.domain;

import static java.lang.Math.addExact;

/**
 * 쓴 만큼 나오는 개별사용료의 단지 전체 금액(원). 앞서 더 걷은 금액을 돌려주는 달은 항목이 음수일 수 있다.
 *
 * @param heating 난방·온수·가스
 * @param other 생활폐기물 수수료, 건물 보험료처럼 나머지를 더한 값
 */
public record UsageFees(long electricity, long water, long heating, long other) {

    long total() {
        return addExact(addExact(electricity, water), addExact(heating, other));
    }
}
