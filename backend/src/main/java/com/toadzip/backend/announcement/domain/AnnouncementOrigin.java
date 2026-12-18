package com.toadzip.backend.announcement.domain;

/**
 * 공고 값의 출처. LH 공고 ID가 붙은 공고는 LH 공고 정제가 이어받을 LH 원천 공고다. 관리자 직접 등록 공고는 정제가 건드리지 않는다.
 * GH·SH 원천 키 공고는 GH·SH 공고 정제가 만든 기관 원천 공고다. 나머지는 마이홈 공고 정제가 만든 과거 공고다. 저장하지 않고 원천 키와
 * LH 공고 ID로 정한다.
 */
public enum AnnouncementOrigin {
    LH_SOURCE,
    ADMIN_ENTRY,
    GH_SOURCE,
    SH_SOURCE,
    MYHOME_LEGACY;

    static AnnouncementOrigin of(SourceKey sourceKey, String lhPanId) {
        if (lhPanId != null) {
            return LH_SOURCE;
        }
        return switch (sourceKey.kind()) {
            case ADMIN_ENTRY -> ADMIN_ENTRY;
            case GH -> GH_SOURCE;
            case SH -> SH_SOURCE;
            // LH 원천 키여도 LH 공고 ID가 떨어진 공고는 LH 정제가 이어받지 않으므로 과거 공고로 본다.
            case LH, MYHOME -> MYHOME_LEGACY;
        };
    }
}
