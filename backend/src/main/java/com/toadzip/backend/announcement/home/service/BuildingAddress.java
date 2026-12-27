package com.toadzip.backend.announcement.home.service;

import com.toadzip.backend.location.domain.RoadNumberAddress;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 주택목록의 주소 칸 하나. text는 건물번호까지의 도로명주소이고, name은 그 뒤에 적힌 건물 이름이다(없으면 null). 이름은
 * `(거의동) , 우리사랑`, `(괴전동,안심역 서원 프레시빌)`, `15 동양해봄채`처럼 지역본부마다 다르게 적는다. dong은 이름 끝에 붙은 동이다(없으면 null).
 * 동 열을 비우고 `천수빌A동`과 `천수빌B동`으로만 가른 목록이 있어, 읽지 않으면 두 동의 201호가 같은 집이 된다.
 */
record BuildingAddress(Place place, String text, String name, String dong) {

    private static final Pattern DISTRICT = Pattern.compile("[가-힣]{1,10}(?:시|군|구)");
    private static final Pattern PARENTHESES = Pattern.compile("\\(([^()]*)(?:\\)|$)");
    private static final Pattern NAMED_DONG = Pattern.compile("(.+?)\\s*([A-Za-z]|[가나다라마바사아자차]|[0-9]{1,4})동");
    private static final Pattern LEGAL_DONG = Pattern.compile("[가-힣0-9·]+(?:동|리|읍|면|동[0-9]+가|로[0-9]+가)");

    /** 괄호 없이 적은 법정동(`신가동`). `천수빌가동`처럼 건물 이름에 붙은 동과 헷갈리지 않게 두 글자 이름만 법정동으로 본다. */
    private static final Pattern BARE_LEGAL_DONG = Pattern.compile("[가-힣]{2}동");

    /** region은 주소가 시·도부터 시작하지 않을 때 앞에 붙일 시·도다. */
    static Optional<BuildingAddress> parse(String address, String region) {
        String full = withProvince(address.strip(), region);
        return RoadNumberAddress.parse(full).map(road -> {
            int end = end(full, road);
            String upToNumber = full.substring(0, end).replaceAll("\\s+", " ");
            // 첫 낱말은 시·도다. 세종처럼 시·군·구가 없는 곳은 빈 글자다.
            String district = Stream.of(upToNumber.split(" ")).skip(1).filter(word -> DISTRICT.matcher(word).matches())
                    .collect(Collectors.joining(" "));
            Place place = new Place(road.province(), district, road.road(), road.buildingNumber());
            String name = name(full.substring(end));
            Matcher named = NAMED_DONG.matcher(name == null ? "" : name);
            return named.matches() ? new BuildingAddress(place, upToNumber, named.group(1), named.group(2))
                    : new BuildingAddress(place, upToNumber, name, null);
        });
    }

    private static String withProvince(String address, String region) {
        // '제주시'는 도 이름으로 시작하는 것처럼 읽히지만 시 이름이다.
        if (address.startsWith("제주시")) {
            return "제주특별자치도 " + address;
        }
        return RoadNumberAddress.province(address).isEmpty() && RoadNumberAddress.province(region).isPresent()
                ? region.strip() + " " + address : address;
    }

    private static String name(String rest) {
        String outside = trim(PARENTHESES.matcher(rest).replaceAll(" "));
        if (!outside.isEmpty() && !BARE_LEGAL_DONG.matcher(outside).matches()) {
            return outside;
        }
        return PARENTHESES.matcher(rest).results().map(result -> Stream.of(result.group(1).split(","))
                .map(BuildingAddress::trim).filter(part -> !part.isEmpty() && !LEGAL_DONG.matcher(part).matches()
                        && !part.matches("[0-9-]+")).collect(Collectors.joining(" ")))
                .filter(name -> !name.isEmpty()).findFirst().orElse(null);
    }

    /** 도로명과 건물번호가 끝나는 자리. 도로명은 띄어 쓴 표기(`로 145번길`)일 수 있다. */
    private static int end(String address, RoadNumberAddress road) {
        String spaced = Stream.of(road.road().split("")).map(Pattern::quote).collect(Collectors.joining("\\s*"));
        Matcher matcher = Pattern.compile(spaced + "\\s*" + Pattern.quote(road.buildingNumber())).matcher(address);
        return matcher.find() ? matcher.end() : address.length();
    }

    private static String trim(String value) {
        return value.replaceAll("^[\\s,.·-]+|[\\s,.·-]+$", "").replaceAll("\\s+", " ");
    }

    /**
     * 건물 하나. 도로명은 시·군·구 안에서만 고유해 시·군·구까지 같아야 같은 건물이다. 읍·면은 목록마다 적거나 빼므로 비교하지 않는다.
     */
    record Place(String province, String district, String road, String number) {
    }
}
