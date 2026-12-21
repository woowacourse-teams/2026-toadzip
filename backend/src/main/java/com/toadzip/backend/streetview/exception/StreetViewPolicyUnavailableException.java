package com.toadzip.backend.streetview.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class StreetViewPolicyUnavailableException extends BusinessException {
    public StreetViewPolicyUnavailableException() {
        super(StreetViewErrorCode.STREET_VIEW_POLICY_UNAVAILABLE, "거리뷰 제공 정책을 확인할 수 없습니다.");
    }
}
