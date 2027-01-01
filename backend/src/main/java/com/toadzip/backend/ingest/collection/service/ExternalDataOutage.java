package com.toadzip.backend.ingest.collection.service;

import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;

public final class ExternalDataOutage {

    private ExternalDataOutage() {
    }

    /** 연결 장애·서버 오류·호출 제한은 요청한 대상의 문제가 아니므로, 대상에 실패를 남기지 않고 다음 실행에서 바로 다시 받는다. */
    public static boolean causedBy(RuntimeException exception) {
        Throwable cause = exception;
        if (exception instanceof ExternalDataCallFailureException failure) {
            cause = failure.getCause();
        }
        return cause instanceof ExternalDataRequestException request
                && (request.isRetryable() || request.isRateLimited());
    }
}
