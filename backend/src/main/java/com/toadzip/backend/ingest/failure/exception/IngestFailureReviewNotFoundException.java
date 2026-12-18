package com.toadzip.backend.ingest.failure.exception;

import com.toadzip.backend.global.exception.BusinessException;
import com.toadzip.backend.ingest.exception.IngestErrorCode;

public class IngestFailureReviewNotFoundException extends BusinessException {
    public IngestFailureReviewNotFoundException() {
        super(IngestErrorCode.INGEST_FAILURE_REVIEW_NOT_FOUND, "오류 기록을 찾을 수 없습니다. 목록을 새로 조회해 주세요.");
    }
}
