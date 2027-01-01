package com.toadzip.backend.correction.publication.domain;

import com.toadzip.backend.correction.apply.domain.AnnouncedComplexName;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 자동 공개가 새로 등록할 단지의 이름. 공개 화면에 그대로 보이고 다음 공고가 이 단지를 알아보는 데도 쓰므로, 단지 하나를 가리키는
 * 이름일 때만 등록한다.
 */
public record NewComplexName(String value) {
    /** 공고문이 이름 뒤에 덧붙인 위치('오티에르 포레 (성동구 성수동)'). 단지 이름이 아니다. */
    private static final Pattern LOCATION_NOTE =
            Pattern.compile("\\s*\\([가-힣]+[시군구]\\s+[가-힣0-9]+[읍면동가리]\\)$");
    private static final Pattern PARENTHESES = Pattern.compile("\\([^)]*\\)");
    /** 어느 단지에나 붙는 말. 이것과 숫자·영문만 있는 이름('A-1블록', '행복주택 1차')은 어느 단지인지 가리키지 못한다. */
    private static final Pattern COMMON_WORDS = Pattern.compile("[0-9]+\\s*(?:년|차|호|동)|신혼희망타운|분양전환|재개발|통합|공공"
            + "|국민|영구|장기|행복|전세|임대|주택|아파트|블록|블럭|단지|[^가-힣]");

    public static NewComplexName from(String announced) {
        return new NewComplexName(LOCATION_NOTE.matcher(announced.strip()).replaceAll("").strip());
    }

    /** 이 이름으로 등록할 수 없는 이유. 등록할 수 있으면 비어 있다. */
    public Optional<String> problem() {
        if (new AnnouncedComplexName(value).cores().isEmpty()) {
            return Optional.of("여러 단지를 묶은 이름이라");
        }
        String identifying = COMMON_WORDS.matcher(PARENTHESES.matcher(value).replaceAll("")).replaceAll("");
        if (identifying.isEmpty()) {
            return Optional.of("이름만으로 어느 단지인지 알 수 없어");
        }
        return Optional.empty();
    }
}
