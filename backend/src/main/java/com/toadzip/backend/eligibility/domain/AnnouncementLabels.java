package com.toadzip.backend.eligibility.domain;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 공고문에 적힌 이름(경로·자격·공급대상 표기)을 다듬는다. 화면에 보일 이름은 목차 기호를 떼고, 이름끼리 비교할 값은 공백을 모두 뗀다.
 */
final class AnnouncementLabels {
    /** 공고문 목차 기호: 가. 1) A. (나) (1) ① ⅰ. 같은 앞머리. 기호만 있는 이름은 그대로 둔다. */
    private static final Pattern OUTLINE_MARKER = Pattern.compile(
            "^\\s*(?:\\(\\s*(?:[가-힣]|\\d{1,2}|[A-Za-z])\\s*\\)|(?:[가-힣]|\\d{1,2}|[A-Za-z]|[ⅰ-ⅹⅠ-Ⅹ])\\s*[.)](?!\\d)|[①-⑳])\\s*");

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

    static String compact(String value) {
        return Objects.requireNonNullElse(value, "").replaceAll("\\s+", "");
    }
}
