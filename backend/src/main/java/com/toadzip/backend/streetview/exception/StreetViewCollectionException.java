package com.toadzip.backend.streetview.exception;

import com.toadzip.backend.global.exception.BusinessException;
import org.springframework.http.HttpHeaders;

public class StreetViewCollectionException extends BusinessException {

    public enum Reason { RATE_LIMIT, PAYLOAD_TOO_LARGE, CAPACITY, ATTEMPT_CONFLICT }

    private final Reason reason;

    public StreetViewCollectionException(Reason reason) {
        super(errorCodeOf(reason), "거리뷰 실행 결과를 접수할 수 없습니다.");
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }

    /** 접수 한도·용량 초과는 다시 시도할 시점(초)을 알려 준다. */
    @Override
    public HttpHeaders headers() {
        HttpHeaders headers = new HttpHeaders();
        switch (reason) {
            case RATE_LIMIT -> headers.set(HttpHeaders.RETRY_AFTER, "1");
            case CAPACITY -> headers.set(HttpHeaders.RETRY_AFTER, "60");
            case PAYLOAD_TOO_LARGE, ATTEMPT_CONFLICT -> { }
        }
        return headers;
    }

    private static StreetViewErrorCode errorCodeOf(Reason reason) {
        return switch (reason) {
            case RATE_LIMIT -> StreetViewErrorCode.STREET_VIEW_EVENT_RATE_LIMITED;
            case PAYLOAD_TOO_LARGE -> StreetViewErrorCode.STREET_VIEW_EVENT_PAYLOAD_TOO_LARGE;
            case CAPACITY -> StreetViewErrorCode.STREET_VIEW_EVENT_COLLECTION_UNAVAILABLE;
            case ATTEMPT_CONFLICT -> StreetViewErrorCode.STREET_VIEW_EVENT_ATTEMPT_CONFLICT;
        };
    }
}
