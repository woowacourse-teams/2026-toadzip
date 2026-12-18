package com.toadzip.backend.announcement.domain;

/**
 * 공고 값의 출처. 공고가 따르는 원천 키의 종류로 정하고 저장하지 않는다. LH 원천 공고는 LH 공고 정제가, GH·SH 원천 공고는 GH·SH 공고 정제가
 * 이어받는다. 관리자 직접 등록 공고는 정제가 건드리지 않는다.
 */
public enum AnnouncementOrigin {
    LH_SOURCE,
    ADMIN_ENTRY,
    GH_SOURCE,
    SH_SOURCE;

    static AnnouncementOrigin of(SourceKey followedSource) {
        return switch (followedSource.kind()) {
            case LH -> LH_SOURCE;
            case ADMIN_ENTRY -> ADMIN_ENTRY;
            case GH -> GH_SOURCE;
            case SH -> SH_SOURCE;
        };
    }
}
