package com.toadzip.backend.correction.apply.domain;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 공고문에 적힌 단지 이름으로 등록된 단지를 견준다. 띄어쓰기·기호·'아파트'와 괄호 안 설명(자치구·정비사업명)은 표기 차이로 보고,
 * 앞에 지구 이름이 붙은 이름('마곡지구 9단지 - 마곡엠밸리 9단지')은 앞쪽과 뒤쪽 이름으로도 따로 견준다. 등록된 단지는 어느 쪽으로도 적혀 있다. 여러 단지를 묶어 적은 이름('이펜하우스 1,2단지')은 어느
 * 단지도 가리키지 않는다. 괄호 안의 지번이나 시군구가 서로 어긋나면 이름이 같아도 다른 단지로 본다. 이름은 주소만큼 확실하지 않으므로 이 결과로 단지를
 * 정하지 않고 관리자에게 보일 후보를 고르는 데만 쓴다.
 */
public record AnnouncedComplexName(String written) {
    private static final Pattern PARENTHESES = Pattern.compile("\\(([^)]*)\\)");
    private static final Pattern AREA_SEPARATOR = Pattern.compile("\\s+(?:-\\s+|·\\s*)");
    private static final Pattern SEVERAL = Pattern.compile("[,~]|[0-9]\\s*[·/]\\s*[0-9]");
    /** 표기 차이로 보는 글자. '6-1단지'의 숫자 사이 '-'는 단지 번호라 남긴다. */
    private static final Pattern NOTATION = Pattern.compile("(?!(?<=[0-9])-[0-9])[\\p{IsWhite_Space}\\p{P}\\p{S}]");
    private static final Pattern LOT_NUMBER = Pattern.compile("[0-9]+(?:-[0-9]+)?");
    private static final Pattern DISTRICT = Pattern.compile("(?<![가-힣])[가-힣]{1,5}(?<!지)[구군](?![가-힣])");

    public AnnouncedComplexName {
        written = normalized(written);
    }

    /** 이 이름이 roadAddress에 등록된 registeredName 단지를 가리킬 수 있는지. */
    public boolean mayMean(String registeredName, String roadAddress) {
        String registered = normalized(registeredName);
        String registeredCore = core(registered);
        return !registeredCore.isEmpty() && cores().contains(registeredCore)
                && agrees(inParentheses(LOT_NUMBER, written), inParentheses(LOT_NUMBER, registered))
                && agrees(inParentheses(DISTRICT, written), found(DISTRICT, roadAddress));
    }

    /** 표기 차이를 뺀 이름. 등록된 단지의 {@link #coreOf}가 이 가운데 하나와 같아야 같은 단지일 수 있다. */
    public Set<String> cores() {
        return names().stream().map(AnnouncedComplexName::core).collect(Collectors.toSet());
    }

    /** 등록된 단지 이름에서 표기 차이를 뺀 이름. 단지가 많을 때 {@link #mayMean}으로 견줄 단지를 먼저 추리는 데 쓴다. */
    public static String coreOf(String registeredName) {
        return core(normalized(registeredName));
    }

    /** 적힌 이름과, 앞에 지구 이름 하나가 붙었으면 그 앞쪽과 뒤쪽 이름. 여러 단지를 묶어 적었으면 없다. */
    private List<String> names() {
        String name = PARENTHESES.matcher(written).replaceAll("");
        String[] parts = AREA_SEPARATOR.split(name);
        if (SEVERAL.matcher(name).find() || parts.length > 2) {
            return List.of();
        }
        return parts.length == 2 ? List.of(name, parts[0], parts[1]) : List.of(name);
    }

    /** 어느 한쪽이 적지 않았으면 어긋난다고 볼 근거가 없다. */
    private static boolean agrees(Set<String> left, Set<String> right) {
        return left.isEmpty() || right.isEmpty() || left.stream().anyMatch(right::contains);
    }

    private static Set<String> inParentheses(Pattern pattern, String name) {
        return PARENTHESES.matcher(name).results().map(result -> result.group(1))
                .flatMap(inside -> found(pattern, inside).stream()).collect(Collectors.toSet());
    }

    private static Set<String> found(Pattern pattern, String text) {
        if (text == null) {
            return Set.of();
        }
        Matcher matcher = pattern.matcher(text);
        return matcher.results().map(MatchResult::group).collect(Collectors.toSet());
    }

    /** NFKC는 공고문이 가운뎃점으로 쓰는 'ㆍ'를 다른 글자로 바꾸므로 먼저 '·'로 맞춘다. */
    private static String normalized(String name) {
        return Normalizer.normalize(name.replace('ㆍ', '·'), Normalizer.Form.NFKC);
    }

    private static String core(String name) {
        String bare = PARENTHESES.matcher(name).replaceAll("").toLowerCase(Locale.ROOT);
        return NOTATION.matcher(bare).replaceAll("").replace("아파트", "");
    }
}
