package com.toadzip.backend.announcement.query.domain;

import java.util.List;

/** 공고의 공급정보를 확정하기까지 어디에 있는지 나타내는 단계 값이다. 값은 저장하지 않고 조회 때 계산한다. */
public final class AnnouncementProcessingStage {
    public static final String PDF_MISSING = "PDF_MISSING";
    public static final String NOT_EXTRACTED = "NOT_EXTRACTED";
    public static final String EXTRACTING = "EXTRACTING";
    public static final String EXTRACTION_FAILED = "EXTRACTION_FAILED";
    public static final String REVIEW_PENDING = "REVIEW_PENDING";
    /** 매입임대 공고의 주택목록을 아직 확인하지 않았다. 매입임대는 공고문 PDF가 아니라 주택목록으로 확정한다. */
    public static final String HOME_LIST_PENDING = "HOME_LIST_PENDING";
    public static final String CONFIRMED = "CONFIRMED";
    public static final List<String> VALUES = List.of(PDF_MISSING, NOT_EXTRACTED, EXTRACTING,
            EXTRACTION_FAILED, REVIEW_PENDING, HOME_LIST_PENDING, CONFIRMED);
    /** 단계 필터 요청값의 허용 형식이다. 빈 값은 필터 없음이다. */
    public static final String FILTER_PATTERN = "|" + PDF_MISSING + "|" + NOT_EXTRACTED + "|" + EXTRACTING
            + "|" + EXTRACTION_FAILED + "|" + REVIEW_PENDING + "|" + HOME_LIST_PENDING + "|" + CONFIRMED;

    private AnnouncementProcessingStage() { }
}
