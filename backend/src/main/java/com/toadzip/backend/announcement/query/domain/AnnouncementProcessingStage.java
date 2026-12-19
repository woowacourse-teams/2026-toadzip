package com.toadzip.backend.announcement.query.domain;

import java.util.List;

/** 공고가 공고문 PDF 처리 흐름의 어디에 있는지 나타내는 단계 값이다. 값은 저장하지 않고 조회 때 계산한다. */
public final class AnnouncementProcessingStage {
    public static final String PDF_MISSING = "PDF_MISSING";
    public static final String NOT_EXTRACTED = "NOT_EXTRACTED";
    public static final String EXTRACTING = "EXTRACTING";
    public static final String EXTRACTION_FAILED = "EXTRACTION_FAILED";
    public static final String REVIEW_PENDING = "REVIEW_PENDING";
    public static final String CONFIRMED = "CONFIRMED";
    public static final List<String> VALUES = List.of(PDF_MISSING, NOT_EXTRACTED, EXTRACTING,
            EXTRACTION_FAILED, REVIEW_PENDING, CONFIRMED);
    /** 단계 필터 요청값의 허용 형식이다. 빈 값은 필터 없음이다. */
    public static final String FILTER_PATTERN = "|" + PDF_MISSING + "|" + NOT_EXTRACTED + "|" + EXTRACTING
            + "|" + EXTRACTION_FAILED + "|" + REVIEW_PENDING + "|" + CONFIRMED;

    private AnnouncementProcessingStage() { }
}
