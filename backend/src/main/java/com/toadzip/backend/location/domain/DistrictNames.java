package com.toadzip.backend.location.domain;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 주소에 적힌 시·군·구·읍·면 이름. 맨 앞의 시도는 약칭·옛 이름이 섞여 {@link RoadNumberAddress#province}로 따로 견주므로 뺀다.
 */
public final class DistrictNames {

    private DistrictNames() {
    }

    public static Set<String> in(String address) {
        return Arrays.stream(address.strip().split("\\s+")).skip(1).filter(word -> word.matches("[가-힣]+[시군구읍면]"))
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * written이 적은 시·군·구·읍·면이 found에 모두 있는지. 도로명은 시 안에서만 고유해 도로명과 건물번호가 같아도 다른 시일 수 있다.
     * written이 구나 읍·면을 빼고 적은 것은 어긋난 것이 아니다.
     */
    public static boolean agree(String written, String found) {
        return in(found).containsAll(in(written));
    }
}
