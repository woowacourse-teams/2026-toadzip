package com.toadzip.backend.eligibility.domain;

import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 공고문에 적힌 이름(경로·자격·공급대상 표기)을 다듬는다. 화면에 보일 이름은 목차 기호를 떼고, 이름끼리 비교할 값은 공백을 모두 뗀다.
 */
final class AnnouncementLabels {
    /** 공고문 목차 기호: 가. 1) A. (나) (1) ① ⅰ. 같은 앞머리. 기호만 있는 이름은 그대로 둔다. */
    private static final Pattern OUTLINE_MARKER = Pattern.compile(
            "^\\s*(?:\\(\\s*(?:[가-힣]|\\d{1,2}|[A-Za-z])\\s*\\)|(?:[가-힣]|\\d{1,2}|[A-Za-z]|[ⅰ-ⅹⅠ-Ⅹ])\\s*[.)](?!\\d)|[①-⑳])\\s*");
    private static final Pattern TARGET_SUFFIX = Pattern.compile("(?:가족|가구|계층)$");
    /** 주거약자용이라는 표기. '주거약자용 外', '주거약자 외', '주거약자X', '비주거약자'는 주거약자용이 아니라는 뜻이다. */
    private static final Pattern HOUSING_VULNERABLE = Pattern.compile("(?<!비)주거약자(?![용형]?(?:外|외|제외|[Xx×]))");
    /** 여러 주택형을 한 이름에 이은 표시: '55A1 · 55C(주거약자)', '26A, 26B', '26A/B'. */
    private static final Pattern JOINED_TYPES = Pattern.compile("[·ㆍ,/+&]|및");
    /** 주거약자가 아닌 사람도 신청할 수 있을지 모르는 말: '주거약자용 포함', '주거약자 우선'. */
    private static final Pattern NOT_ONLY = Pattern.compile("포함|우선|겸용|아님|아닌");

    /** 주택형을 주거약자만 신청하는지. 이름에 주거약자용이 아닌 주택형도 함께 적혔으면 이름만으로는 알 수 없다(UNKNOWN). */
    enum VulnerableHousing { ONLY, NONE, UNKNOWN }

    private AnnouncementLabels() {
    }

    static String displayName(String value) {
        String text = Objects.requireNonNullElse(value, "").strip();
        String stripped = OUTLINE_MARKER.matcher(text).replaceFirst("").strip();
        if (stripped.isEmpty()) {
            return text;
        }
        return stripped;
    }

    static VulnerableHousing vulnerableHousing(String typeLabel) {
        String label = compact(typeLabel);
        Set<Boolean> marked = Arrays.stream(JOINED_TYPES.split(label))
                .map(name -> HOUSING_VULNERABLE.matcher(name).find()).collect(Collectors.toSet());
        if (!marked.contains(true)) {
            return VulnerableHousing.NONE;
        }
        return marked.size() > 1 || NOT_ONLY.matcher(label).find() ? VulnerableHousing.UNKNOWN : VulnerableHousing.ONLY;
    }

    /** 대상 이름에서 공백과 끝의 '가족·가구·계층'을 뗀 값. '신생아 가구'와 '신생아'를 같은 대상으로 본다. 떼고 한 글자만 남으면 떼지 않는다. */
    static String targetCore(String value) {
        String name = compact(value);
        String core = TARGET_SUFFIX.matcher(name).replaceFirst("");
        return core.length() >= 2 ? core : name;
    }

    static String compact(String value) {
        return Objects.requireNonNullElse(value, "").replaceAll("\\s+", "");
    }
}
