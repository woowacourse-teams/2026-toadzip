package com.toadzip.backend.announcement.home.domain;

import java.util.Locale;

/** 매입임대 공고에 첨부한 주택목록 파일. 기관은 모집하는 집의 주소·동·호·면적·금액을 엑셀로 붙인다. */
public final class HomeListFile {

    /** 집이 수백 채인 목록도 1MB를 넘지 않는다. */
    public static final long MAX_BYTES = 10L * 1024 * 1024;

    private HomeListFile() {
    }

    /** 파일 이름으로 주택목록인지 본다. 공고문과 문답은 한글·PDF라 엑셀은 주택목록뿐이다. */
    public static boolean isNamed(String fileName) {
        return fileName != null && fileName.strip().toLowerCase(Locale.ROOT).endsWith(".xlsx");
    }
}
