package com.toadzip.backend.announcement.domain;

import com.toadzip.backend.housing.domain.AgencyCode;
import java.util.Objects;

/**
 * 공고를 만든 원천의 키. 원천을 수집하는 기관과 그 원천 안의 ID로 이루어지고, 저장할 때는 원천 공고 식별자 문자열(접두사 + ID)로 쓴다.
 * 기관 원천의 접두사는 기관 코드 뒤에 `:`를 붙인 것이다(`LH:`, `SH:`, `GH:`).
 *
 * @param agency 원천을 수집한 기관. 관리자 등록 공고는 기관 원천이 없어 null이다.
 */
public record SourceKey(AgencyCode agency, String id) {

    /** 관리자 등록 공고. 공급정보 소유 마이그레이션의 기존 공고 채우기와 같이 `ADMIN_ENTRY-`로 판정한다. */
    private static final String ADMIN_ENTRY_PREFIX = "ADMIN_ENTRY-";
    private static final String ADMIN_ANNOUNCEMENT_ID_PREFIX = "ANNOUNCEMENT-";
    private static final String ADMIN_ENTRY_ORIGIN = "ADMIN_ENTRY";

    public SourceKey {
        if (agency != null && !agency.isCollected()) {
            throw new IllegalArgumentException("원천을 수집하지 않는 기관입니다: " + agency);
        }
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("원천 ID는 필수입니다.");
        }
    }

    /** 기관 원천의 키. id는 그 기관 원천 안의 공고 ID다(LH 공고 ID, SH 게시글 번호, GH 공고 번호). */
    public static SourceKey of(AgencyCode agency, String id) {
        return new SourceKey(Objects.requireNonNull(agency, "원천 기관은 필수입니다."), id);
    }

    /**
     * 관리자 등록 공고의 키. 기관 원천과 달리 `id()`는 입력 그대로가 아니라 `ANNOUNCEMENT-` + entryId다. `ADMIN_ENTRY-` 접두사는 단지·주택형
     * 관리자 식별자와 함께 쓰기 때문이다.
     */
    public static SourceKey adminAnnouncement(String entryId) {
        return new SourceKey(null, ADMIN_ANNOUNCEMENT_ID_PREFIX + entryId);
    }

    /** 저장된 원천 공고 식별자를 읽는다. `value()`로 되돌리면 같은 문자열이다. 알려진 원천 접두사가 없으면 거부한다. */
    public static SourceKey parse(String sourceAnnouncementIdentifier) {
        Objects.requireNonNull(sourceAnnouncementIdentifier, "원천 공고 식별자는 필수입니다.");
        if (sourceAnnouncementIdentifier.startsWith(ADMIN_ENTRY_PREFIX)) {
            return new SourceKey(null, sourceAnnouncementIdentifier.substring(ADMIN_ENTRY_PREFIX.length()));
        }
        return AgencyCode.collected().stream()
                .filter(agency -> sourceAnnouncementIdentifier.startsWith(prefix(agency)))
                .findFirst()
                .map(agency -> new SourceKey(agency, sourceAnnouncementIdentifier.substring(prefix(agency).length())))
                .orElseThrow(() -> new IllegalArgumentException(
                        "알 수 없는 원천 공고 식별자입니다: " + sourceAnnouncementIdentifier));
    }

    /** 저장하는 원천 공고 식별자 문자열. */
    public String value() {
        return agency == null ? ADMIN_ENTRY_PREFIX + id : prefix(agency) + id;
    }

    /** 이 키가 그 기관의 원천이면 원천 안의 ID, 아니면 null이다. */
    public String idOf(AgencyCode expected) {
        return agency == expected ? id : null;
    }

    /** 공고 값의 출처 코드. 기관 원천은 `{기관 코드}_SOURCE`, 관리자 등록 공고는 `ADMIN_ENTRY`다. */
    public String origin() {
        return agency == null ? ADMIN_ENTRY_ORIGIN : agency.name() + "_SOURCE";
    }

    private static String prefix(AgencyCode agency) {
        return agency.name() + ":";
    }
}
