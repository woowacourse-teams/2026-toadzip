package com.toadzip.backend.announcement.result.domain;

import java.util.Optional;
import java.util.regex.Pattern;

/** LH 매입임대 가운데 지난 모집 결과를 공개하는 유형. 자격과 몰리는 정도가 유형마다 달라 같은 유형끼리만 견준다. */
public enum PurchasedRentalProgram {
    YOUTH,
    /** 신혼·신생아Ⅰ(월세형) */
    NEWLYWED,
    /** 신혼·신생아Ⅱ(전세형) */
    NEWLYWED_JEONSE,
    /** 든든전세. 소득·자산을 보지 않아 순위가 없다. */
    SECURE_JEONSE;

    private static final Pattern SECURE = Pattern.compile("든든전세|공공전세");
    private static final Pattern NOT_PUBLISHED = Pattern.compile("기숙사|일반|고령자|다자녀|리츠");
    private static final Pattern NEWLYWED_NAME = Pattern.compile("신혼|신생아");
    private static final Pattern JEONSE = Pattern.compile("Ⅱ|II|전세형");
    private static final Pattern SITTING_TENANTS = Pattern.compile("기존\\s*임차인");

    /** 공고 이름에서 읽는다. 결과를 공개하지 않는 유형(일반·고령자 등)이나 기존 임차인만 받는 모집, 알 수 없는 이름은 비어 있다. */
    public static Optional<PurchasedRentalProgram> fromAnnouncementName(String name) {
        if (isForSittingTenants(name)) {
            return Optional.empty();
        }
        if (SECURE.matcher(name).find()) {
            return Optional.of(SECURE_JEONSE);
        }
        if (NOT_PUBLISHED.matcher(name).find()) {
            return Optional.empty();
        }
        if (NEWLYWED_NAME.matcher(name).find()) {
            return Optional.of(newlywed(name));
        }
        if (name.contains("청년")) {
            return Optional.of(YOUTH);
        }
        return Optional.empty();
    }

    static boolean isForSittingTenants(String announcementName) {
        return SITTING_TENANTS.matcher(announcementName).find();
    }

    private static PurchasedRentalProgram newlywed(String name) {
        if (JEONSE.matcher(name).find()) {
            return NEWLYWED_JEONSE;
        }
        return NEWLYWED;
    }
}
