package com.toadzip.backend.location.exception;

import com.toadzip.backend.global.exception.BusinessException;

/** 관리자 주소 검색 실패. unavailable이면 키·외부 API 문제, 아니면 검색어 문제다. */
public class AddressLookupException extends BusinessException {

    private final boolean unavailable;

    public AddressLookupException(String message, boolean unavailable) {
        super(unavailable ? LocationErrorCode.ADDRESS_LOOKUP_UNAVAILABLE : LocationErrorCode.INVALID_ADDRESS_KEYWORD, message);
        this.unavailable = unavailable;
    }

    public boolean isUnavailable() {
        return unavailable;
    }
}
