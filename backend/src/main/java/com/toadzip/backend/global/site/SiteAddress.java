package com.toadzip.backend.global.site;

/** 밖으로 내보내는 문서(검색 페이지, 캘린더 파일)에 적는 서비스의 대표 주소. */
public final class SiteAddress {

    public static final String ORIGIN = "https://bokduckbang.com";
    public static final String HOST = "bokduckbang.com";

    private SiteAddress() {
    }

    public static String announcement(long announcementId) {
        return ORIGIN + "/announcements/" + announcementId;
    }
}
