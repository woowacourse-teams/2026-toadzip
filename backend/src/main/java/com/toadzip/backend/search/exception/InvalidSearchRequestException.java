package com.toadzip.backend.search.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class InvalidSearchRequestException extends BusinessException {

    public InvalidSearchRequestException(String message) {
        super(SearchErrorCode.INVALID_SEARCH_REQUEST, message);
    }
}
