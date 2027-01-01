package com.toadzip.backend.location.domain;

import java.util.Arrays;
import java.util.Collections;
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

    /**
     * 두 주소에 적힌 시·군이 서로 다른지. 한쪽이라도 시·군이 없으면(특별시·광역시) 다르다고 하지 않는다. 군이 시로 바뀐 곳(여주군·여주시)은
     * 같은 곳이다.
     */
    public static boolean differInCity(String one, String other) {
        Set<String> cities = cities(one);
        Set<String> others = cities(other);
        return !cities.isEmpty() && !others.isEmpty() && Collections.disjoint(cities, others);
    }

    /** 두 주소에 적힌 읍·면이 서로 다른지. 한쪽이라도 읍·면이 없으면 다르다고 하지 않는다. 면이 읍으로 바뀐 곳(구지면·구지읍)은 같은 곳이다. */
    public static boolean differInTown(String one, String other) {
        Set<String> towns = towns(one);
        Set<String> others = towns(other);
        return !towns.isEmpty() && !others.isEmpty() && Collections.disjoint(towns, others);
    }

    private static Set<String> towns(String address) {
        return in(address).stream().filter(name -> name.matches("[가-힣]+[읍면]"))
                .map(name -> name.substring(0, name.length() - 1)).collect(Collectors.toUnmodifiableSet());
    }

    private static Set<String> cities(String address) {
        return in(address).stream().filter(name -> name.matches("[가-힣]+[시군]"))
                .map(name -> name.substring(0, name.length() - 1)).collect(Collectors.toUnmodifiableSet());
    }
}
