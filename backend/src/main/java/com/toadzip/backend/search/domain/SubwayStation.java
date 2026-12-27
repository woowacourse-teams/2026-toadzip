package com.toadzip.backend.search.domain;

import com.toadzip.backend.housing.domain.MapCoordinate;
import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;

/**
 * 이름, 노선과 위치가 정해진 지하철역. 환승역은 노선마다 나누지 않고 하나다.
 *
 * @param name '역'을 뺀 이름
 * @param alternativeName 역 이름의 괄호 안에 함께 적는 이름. 없으면 빈 문자열
 */
public record SubwayStation(
        String id,
        String name,
        String alternativeName,
        List<String> lines,
        String regionName,
        MapCoordinate coordinate
) {
    private static final String SUFFIX = "역";
    private static final int SHORTEST_REGION_WORD = 2;
    private static final int EXACT_NAME = 0;
    private static final int EXACT_ALTERNATIVE_NAME = 1;
    private static final int NAME_PREFIX = 2;
    private static final int PARTIAL_NAME = 3;
    private static final int PARTIAL_ALTERNATIVE_NAME = 4;

    public SubwayStation {
        lines = List.copyOf(lines);
    }

    /**
     * 검색어와 맞는 정도. 작을수록 잘 맞고, 맞지 않으면 비어 있다.
     * '부산 시청'처럼 지역이나 노선을 함께 적을 수 있지만 한 단어는 역 이름이어야 한다. '부산시청'처럼 붙여 적어도 된다.
     */
    public OptionalInt rank(SearchMatch match) {
        List<String> words = match.tokens().stream().filter(token -> !token.equals(SUFFIX))
                .map(SubwayStation::withoutSuffix).toList();
        if (!words.stream().allMatch(word -> nameRank(word).isPresent() || describes(word))) {
            return OptionalInt.empty();
        }
        return words.stream().map(this::nameRank).flatMapToInt(OptionalInt::stream).min();
    }

    /** 괄호 이름으로만 찾았으면 왜 나왔는지 알 수 있게 그 이름을 함께 보인다. */
    public String title(SearchMatch match) {
        String title = name + SUFFIX;
        int rank = rank(match).orElse(EXACT_NAME);
        if (rank == EXACT_ALTERNATIVE_NAME || rank == PARTIAL_ALTERNATIVE_NAME) {
            return title + "(" + alternativeName + ")";
        }
        return title;
    }

    public String description() {
        return regionName + " · " + String.join(", ", lines);
    }

    private OptionalInt nameRank(String word) {
        if (name.equalsIgnoreCase(word) || isNameAfterRegion(word)) {
            return OptionalInt.of(EXACT_NAME);
        }
        if (alternativeName.equalsIgnoreCase(word)) {
            return OptionalInt.of(EXACT_ALTERNATIVE_NAME);
        }
        if (lowerCase(name).startsWith(word)) {
            return OptionalInt.of(NAME_PREFIX);
        }
        if (lowerCase(name).contains(word)) {
            return OptionalInt.of(PARTIAL_NAME);
        }
        if (lowerCase(alternativeName).contains(word)) {
            return OptionalInt.of(PARTIAL_ALTERNATIVE_NAME);
        }
        return OptionalInt.empty();
    }

    /** '부산시청'이나 '광주공항'처럼 이 역의 지역과 이름을 붙여 적었는가. */
    private boolean isNameAfterRegion(String word) {
        int regionLength = word.length() - name.length();
        return regionLength >= SHORTEST_REGION_WORD && word.endsWith(lowerCase(name))
                && isIn(word.substring(0, regionLength));
    }

    private boolean isIn(String region) {
        return regionName.contains(ProvinceAlias.officialName(region));
    }

    private boolean describes(String word) {
        return isIn(word) || lines.stream().anyMatch(line -> lowerCase(line).contains(word));
    }

    private static String withoutSuffix(String token) {
        if (token.endsWith(SUFFIX)) {
            return token.substring(0, token.length() - SUFFIX.length());
        }
        return token;
    }

    private static String lowerCase(String value) {
        return value.toLowerCase(Locale.ROOT);
    }
}
