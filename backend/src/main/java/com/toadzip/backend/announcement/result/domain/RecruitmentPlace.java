package com.toadzip.backend.announcement.result.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * 모집 결과를 모으는 시·군·구. 기관의 결과 자료와 도로명주소가 같은 이름을 쓴다.
 * 구가 나뉜 인천 중구만은 예전 이름으로 적힌 결과를 어느 새 구의 것인지 알 수 없어 잇지 않는다.
 */
@Embeddable
public record RecruitmentPlace(@Column(nullable = false, length = 50) String province,
        @Column(nullable = false, length = 50) String district) {

    private static final String SEJONG = "세종특별자치시";

    /** 도로명주소의 앞 두 마디. 세종은 시·군·구가 없어 시 이름을 그대로 쓴다. */
    public static Optional<RecruitmentPlace> ofRoadAddress(String roadAddress) {
        if (roadAddress == null) {
            return Optional.empty();
        }
        List<String> parts = Arrays.asList(roadAddress.strip().split("\\s+"));
        if (parts.getFirst().equals(SEJONG)) {
            return Optional.of(new RecruitmentPlace(SEJONG, SEJONG));
        }
        if (parts.size() < 2) {
            return Optional.empty();
        }
        return Optional.of(new RecruitmentPlace(parts.get(0), parts.get(1)));
    }

    public String name() {
        if (province.equals(district)) {
            return province;
        }
        return province + " " + district;
    }
}
