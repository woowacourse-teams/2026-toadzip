package com.toadzip.backend.announcement.domain;

import java.util.Arrays;
import java.util.Objects;

/**
 * 공고를 만든 원천의 키. 원천 종류와 그 원천 안의 ID로 이루어지고, 저장할 때는 원천 공고 식별자 문자열(종류 접두사 + ID)로 쓴다.
 */
public record SourceKey(Kind kind, String id) {

    public enum Kind {
        LH("LH:"),
        GH("GH:"),
        SH("SH:"),
        /** 관리자 등록 공고. 공급정보 소유 마이그레이션의 기존 공고 채우기와 같이 `ADMIN_ENTRY-`로 판정한다. */
        ADMIN_ENTRY("ADMIN_ENTRY-");

        private final String prefix;

        Kind(String prefix) {
            this.prefix = prefix;
        }
    }

    private static final String ADMIN_ANNOUNCEMENT_ID_PREFIX = "ANNOUNCEMENT-";

    public SourceKey {
        Objects.requireNonNull(kind, "원천 종류는 필수입니다.");
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("원천 ID는 필수입니다.");
        }
    }

    public static SourceKey lh(String panId) {
        return new SourceKey(Kind.LH, panId);
    }

    public static SourceKey gh(String pbancNo) {
        return new SourceKey(Kind.GH, pbancNo);
    }

    public static SourceKey sh(String seq) {
        return new SourceKey(Kind.SH, seq);
    }

    /**
     * 관리자 등록 공고의 키. 다른 원천과 달리 `id()`는 입력 그대로가 아니라 `ANNOUNCEMENT-` + entryId다. `ADMIN_ENTRY-` 종류는 단지·주택형
     * 관리자 식별자와 접두사를 함께 쓰기 때문이다.
     */
    public static SourceKey adminAnnouncement(String entryId) {
        return new SourceKey(Kind.ADMIN_ENTRY, ADMIN_ANNOUNCEMENT_ID_PREFIX + entryId);
    }

    /** 저장된 원천 공고 식별자를 읽는다. `value()`로 되돌리면 같은 문자열이다. 알려진 원천 접두사가 없으면 거부한다. */
    public static SourceKey parse(String sourceAnnouncementIdentifier) {
        Objects.requireNonNull(sourceAnnouncementIdentifier, "원천 공고 식별자는 필수입니다.");
        Kind kind = Arrays.stream(Kind.values())
                .filter(candidate -> sourceAnnouncementIdentifier.startsWith(candidate.prefix))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "알 수 없는 원천 공고 식별자입니다: " + sourceAnnouncementIdentifier));
        return new SourceKey(kind, sourceAnnouncementIdentifier.substring(kind.prefix.length()));
    }

    /** 저장하는 원천 공고 식별자 문자열. */
    public String value() {
        return kind.prefix + id;
    }

    /** 이 키가 그 종류의 원천이면 원천 안의 ID, 아니면 null이다. */
    public String idOf(Kind expected) {
        return kind == expected ? id : null;
    }
}
