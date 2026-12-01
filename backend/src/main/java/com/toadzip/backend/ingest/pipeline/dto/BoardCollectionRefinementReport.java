package com.toadzip.backend.ingest.pipeline.dto;

import com.toadzip.backend.ingest.collection.dto.ExternalDataCollectionReport;
import com.toadzip.backend.ingest.domain.IngestStepReport;

/** 기관 게시판 수집·정제 단계의 결과. 수집 수치와 페이지마다 이어 한 정제 수치를 함께 보존한다. */
public record BoardCollectionRefinementReport(
        ExternalDataCollectionReport collection, IngestStepReport refinement
) implements IngestStepReport {

    @Override
    public int stepFailureCount() {
        return collection.stepFailureCount() + refinement.stepFailureCount();
    }

    @Override
    public int stepRateLimitedFailureCount() {
        return collection.stepRateLimitedFailureCount();
    }

    @Override
    public int stepWarningCount() {
        return collection.stepWarningCount() + refinement.stepWarningCount();
    }

    /**
     * 수집이나 정제 중 하나라도 통째로 실패하면 이 단계는 성공한 몫이 없다. 게시판 수집은 바뀐 글과 재수집 기한이 지난 글만 상세를
     * 다시 받아 대상이 몇 건뿐이라, 계속 실패하는 글 하나만 다시 시도해도 저장한 글이 없다. 그래서 성공한 요청이 있고 실패한 요청이
     * 한 건뿐이면 일부 실패로 둔다. 수집 보고서는 목록 실패와 상세 실패를 나눠 세지 않아, 뒤쪽 목록 페이지 하나만 읽지 못한 실행도
     * 여기에 든다. 성공한 요청이 없거나(첫 목록부터 실패) 두 건 이상 실패하면 통째 실패로 센다. 받다 실패한 글은 다음 실행에서
     * 다시 대상이 되어 쌓이므로 기관 상세 형식이 통째로 바뀌면 곧 두 건 이상 실패한다.
     */
    @Override
    public boolean stepFailedEntirely() {
        return collectionFailedEntirely() || refinement.stepFailedEntirely();
    }

    private boolean collectionFailedEntirely() {
        return collection.stepFailedEntirely()
                && (collection.successfulRequestCount() == 0 || collection.failedRequestCount() > 1);
    }
}
