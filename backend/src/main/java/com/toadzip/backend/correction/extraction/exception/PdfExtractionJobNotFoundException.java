package com.toadzip.backend.correction.extraction.exception;

import com.toadzip.backend.announcement.exception.AnnouncementErrorCode;
import com.toadzip.backend.global.exception.BusinessException;

/** 이 공고의 PDF 추출 작업이 아니거나 없는 작업이다. */
public class PdfExtractionJobNotFoundException extends BusinessException {

    public PdfExtractionJobNotFoundException() {
        super(AnnouncementErrorCode.ANNOUNCEMENT_PDF_EXTRACTION_JOB_NOT_FOUND, "PDF 추출 작업을 찾을 수 없습니다.");
    }
}
