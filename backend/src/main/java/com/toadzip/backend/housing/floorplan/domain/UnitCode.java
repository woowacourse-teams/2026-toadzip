package com.toadzip.backend.housing.floorplan.domain;

import java.text.Normalizer;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 주택형 이름 앞에 적힌 형 코드. 면적 숫자(㎡)와 형 글자로 나눈다("55A 신혼부부(주거약자)" → 55·a, "059.9100A" → 59·a).
 * 평면도 한 장에 여러 형을 적은 이름("46A,B형", "21A/21C형", "46A·B")은 형마다 코드를 둔다. 평형("22평")이나 면적 숫자가 없는
 * 이름("청년")은 코드가 없다.
 */
public record UnitCode(int area, String suffix) {

    // 숫자 뒤에 글자가 더 붙은 형("59B1S")은 "59B1"과 다른 형이라 끝까지 읽는다.
    private static final String SUFFIX = "([a-z]{0,3}(?:\\d{1,2}[a-z]{0,2})?(?:-\\d{1,2})?)";
    private static final Pattern FIRST = Pattern.compile("0*(\\d{2,3})(?:\\.\\d+)?(?:m2)?" + SUFFIX + "(?!\\d|평)");
    // 가운뎃점은 원천마다 문자가 다르다(·, ・, ㆍ). ㆍ는 NFKC를 거치면 U+119E가 된다.
    private static final Pattern NEXT = Pattern.compile("[,/\\u00B7\\u30FB\\u119E](?:0*(\\d{2,3}))?(?=[a-z])" + SUFFIX);

    /** 이름에 적힌 형 코드. 적힌 순서다. */
    public static Set<UnitCode> read(String name) {
        String normalized = Normalizer.normalize(Objects.requireNonNullElse(name, ""), Normalizer.Form.NFKC)
                .strip().toLowerCase(Locale.ROOT);
        Set<UnitCode> codes = new LinkedHashSet<>();
        Matcher first = FIRST.matcher(normalized);
        if (!first.lookingAt()) {
            return codes;
        }
        int area = Integer.parseInt(first.group(1));
        codes.add(new UnitCode(area, first.group(2)));
        Matcher next = NEXT.matcher(normalized).region(first.end(), normalized.length());
        while (next.lookingAt()) {
            int nextArea = Optional.ofNullable(next.group(1)).map(Integer::parseInt).orElse(area);
            codes.add(new UnitCode(nextArea, next.group(2)));
            next.region(next.end(), normalized.length());
        }
        return codes;
    }

    /** 같은 형을 적은 것일 수 있는지. 면적이 같고 형 글자가 같거나 어느 한쪽에 없다. */
    boolean mayBeSameUnit(UnitCode other) {
        return area == other.area && mayShareLetter(other);
    }

    /** 면적 숫자와 상관없이 형 글자가 같거나 어느 한쪽에 없는지. */
    boolean mayShareLetter(UnitCode other) {
        return suffix.equals(other.suffix) || suffix.isEmpty() || other.suffix.isEmpty();
    }

    /** 한쪽이 다른 쪽을 더 잘게 나눈 형일 수 있는지("36A"와 "36A1", "22A1"과 "22A-1"). */
    public boolean mayBeVariantOf(UnitCode other) {
        String mine = suffix.replace("-", "");
        String theirs = other.suffix.replace("-", "");
        return area == other.area && (mine.startsWith(theirs) || theirs.startsWith(mine));
    }

    boolean hasSuffix() {
        return !suffix.isEmpty();
    }
}
