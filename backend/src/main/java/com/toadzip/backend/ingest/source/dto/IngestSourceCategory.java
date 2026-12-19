package com.toadzip.backend.ingest.source.dto;

import com.toadzip.backend.ingest.gh.collection.domain.GhAnnouncementBoard;
import com.toadzip.backend.ingest.sh.collection.repository.ShAnnouncementExternalRepository;

/** 관리자가 원천 데이터를 볼 때 고르는 원천 종류. */
public enum IngestSourceCategory {
    MYHOME_COMPLEX,
    LH_LEASE_CATALOG,
    MYHOME_ANNOUNCEMENT,
    LH_ANNOUNCEMENT_CATALOG,
    LH_ANNOUNCEMENT_DETAIL,
    SH_ANNOUNCEMENT(ShAnnouncementExternalRepository.LIST_URL),
    GH_ANNOUNCEMENT(GhAnnouncementBoard.SITE_URL);

    private final String siteUrl;

    IngestSourceCategory() {
        this(null);
    }

    IngestSourceCategory(String siteUrl) {
        this.siteUrl = siteUrl;
    }

    /** 게시판 원천의 사이트 주소. 설정한 API 주소로 받는 원천은 null이다. */
    public String siteUrl() {
        return siteUrl;
    }
}
