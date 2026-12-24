package com.toadzip.backend.location.domain;

import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 공고 단지 자동 연결의 주소 키: (시도, 도로명, 건물번호). 구·시군구 표기는 비교하지 않는다(화성 `동탄구` 생략 흡수).
 * 건물번호가 없는 주소(준공 전 블록 등)는 키를 만들지 않는다.
 */
public record RoadNumberAddress(String province, String road, String buildingNumber) {

    /**
     * 도로명(…로·…길, 띄어 쓴 `로 145번길`·`로 145길` 포함)과 바로 뒤의 건물번호. 번호 뒤에 숫자나 '가'가 이어지면 건물번호가 아니라 동
     * 이름(종로1가·을지로3가·충무로2가)이라, '번'이나 '길'이 이어지면 길 이름(145번길)이라 읽지 않는다.
     */
    private static final Pattern ROAD = Pattern.compile(
            "([가-힣A-Za-z0-9·.]+(?:로|길)(?:\\s+[0-9]+(?:번길|길))?)\\s*([0-9]+(?:-[0-9]+)?)(?![0-9가번길-])");
    /** 시도 표기 앞부분과 그 시도. 긴 앞부분부터 비교한다(`충청북` 다음 `충북`). 특별자치도 표기도 앞부분으로 흡수한다. */
    private static final List<ProvincePrefix> PROVINCES = List.of(
            new ProvincePrefix("충청북", "충북"), new ProvincePrefix("충청남", "충남"),
            new ProvincePrefix("전라북", "전북"), new ProvincePrefix("전라남", "전남"),
            new ProvincePrefix("경상북", "경북"), new ProvincePrefix("경상남", "경남"),
            new ProvincePrefix("서울", "서울"), new ProvincePrefix("부산", "부산"), new ProvincePrefix("대구", "대구"),
            new ProvincePrefix("인천", "인천"), new ProvincePrefix("광주", "광주"), new ProvincePrefix("대전", "대전"),
            new ProvincePrefix("울산", "울산"), new ProvincePrefix("세종", "세종"), new ProvincePrefix("경기", "경기"),
            new ProvincePrefix("강원", "강원"), new ProvincePrefix("충북", "충북"), new ProvincePrefix("충남", "충남"),
            new ProvincePrefix("전북", "전북"), new ProvincePrefix("전남", "전남"), new ProvincePrefix("경북", "경북"),
            new ProvincePrefix("경남", "경남"), new ProvincePrefix("제주", "제주"));
    /**
     * 전남광주통합특별시의 자치구(동·서·남·북·광산구) 주소. 옛 전라남도에는 구가 없으므로 구가 적혀 있으면 옛 광주광역시다.
     */
    private static final Pattern MERGED_GWANGJU = Pattern.compile("전남광주\\S*\\s+[가-힣]+구(?:\\s.*)?");

    public static Optional<RoadNumberAddress> parse(String address) {
        if (address == null || address.isBlank()) {
            return Optional.empty();
        }
        String value = address.strip();
        Optional<String> province = province(value);
        Matcher road = ROAD.matcher(value);
        if (province.isEmpty() || !road.find()) {
            return Optional.empty();
        }
        return Optional.of(new RoadNumberAddress(province.get(), road.group(1).replaceAll("\\s+", ""), road.group(2)));
    }

    /** 두 도로명주소가 같은 곳인지. 도로명은 시·군 안에서만 고유해, 키가 같아도 적힌 시·군이 다르면 다른 곳이다. */
    public static boolean samePlace(String one, String other) {
        Optional<RoadNumberAddress> key = parse(one);
        return key.isPresent() && key.equals(parse(other)) && !DistrictNames.differInCity(one, other);
    }

    /** 도로명의 숫자를 뺀 느슨한 키. 공고문이 도로명 숫자를 빠뜨려도(`광주역8로`↔`광주역로`) 같은 곳으로 맞춘다. */
    public LooseKey looseKey() {
        return new LooseKey(province, road.replaceAll("[0-9]", ""), buildingNumber);
    }

    /** (시도, 숫자를 뺀 도로명, 건물번호). */
    public record LooseKey(String province, String road, String buildingNumber) {
    }

    /**
     * 주소 맨 앞의 시도 표기를 짧은 표기로 맞춘다. 시도로 시작하지 않으면 비어 있다. 전남광주통합특별시는 공고문이 아직 옛 이름으로 적고,
     * 도로명이 옛 시도 안에서만 고유하므로 옛 광주·전남으로 나눠 읽는다.
     */
    public static Optional<String> province(String address) {
        if (address == null) {
            return Optional.empty();
        }
        String value = address.strip();
        if (MERGED_GWANGJU.matcher(value).matches()) {
            return Optional.of("광주");
        }
        return PROVINCES.stream().filter(prefix -> value.startsWith(prefix.prefix())).map(ProvincePrefix::province).findFirst();
    }

    private record ProvincePrefix(String prefix, String province) {
    }
}
