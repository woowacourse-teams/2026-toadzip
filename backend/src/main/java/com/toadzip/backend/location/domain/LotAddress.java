package com.toadzip.backend.location.domain;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 시도부터 적은 지번 주소: 시도, 그 뒤의 시·군·구·읍·면, 법정동·리·가, 산 여부, 번지. 번지는 PNU처럼 네 자리까지다.
 *
 * @param written 번지까지의 주소. 번지 뒤에 덧붙인 '일원'·건물 이름은 뺀다.
 * @param dongAddress 번지를 뺀 주소(시도부터 법정동·리·가까지)
 */
public record LotAddress(String written, String dongAddress, String province, Set<String> districts, String dong,
        boolean mountain, int mainNumber, int subNumber) {
    /** 번지 뒤에 다른 글자(757동)나 블록 표기(3 블록)가 붙으면 지번이 아니다. */
    private static final Pattern LOT_NUMBER = Pattern.compile(
            "([가-힣][가-힣0-9]*(?:동|리|가))\\s+(산\\s*)?([0-9]{1,4})(?:-([0-9]{1,4}))?(?![0-9가-힣-])(?!\\s*(?:블록|BL|단지|호))");

    public static Optional<LotAddress> parse(String address) {
        Optional<String> province = RoadNumberAddress.province(address);
        if (province.isEmpty()) {
            return Optional.empty();
        }
        Matcher lot = LOT_NUMBER.matcher(address);
        if (!lot.find()) {
            return Optional.empty();
        }
        String dongAddress = address.substring(0, lot.end(1)).strip();
        return Optional.of(new LotAddress(address.substring(0, lot.end()).strip(), dongAddress, province.get(),
                DistrictNames.in(dongAddress), lot.group(1), lot.group(2) != null, Integer.parseInt(lot.group(3)),
                subNumber(lot.group(4))));
    }

    /** 이 주소가 found와 같은 필지를 가리키는지. 이 주소가 적은 시·군·구·읍·면은 found에도 있어야 한다. */
    public boolean sameLotAs(LotAddress found) {
        return province.equals(found.province) && found.districts.containsAll(districts) && dong.equals(found.dong)
                && mountain == found.mountain && mainNumber == found.mainNumber && subNumber == found.subNumber;
    }

    /** 건물의 지번 주소가 이 주소와 같은 동에 있는지. 이 주소가 적은 시·군·구·읍·면과 동 이름이 모두 있어야 한다. */
    public boolean isInSameDong(String jibunAddress) {
        List<String> words = List.of(jibunAddress.strip().split("\\s+"));
        return words.contains(dong) && words.containsAll(districts)
                && RoadNumberAddress.province(jibunAddress).equals(Optional.of(province));
    }

    /** 공백을 뺀 주소에서 이 지번을 찾을 때 쓰는 동·산·번지(용정리1164-1, 주암동산12). */
    public String dongAndNumber() {
        StringBuilder part = new StringBuilder(dong);
        if (mountain) {
            part.append("산");
        }
        part.append(mainNumber);
        if (subNumber > 0) {
            part.append('-').append(subNumber);
        }
        return part.toString();
    }

    private static int subNumber(String written) {
        if (written == null) {
            return 0;
        }
        return Integer.parseInt(written);
    }
}
