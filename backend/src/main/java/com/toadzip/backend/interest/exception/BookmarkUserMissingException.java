package com.toadzip.backend.interest.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class BookmarkUserMissingException extends BusinessException {
    public BookmarkUserMissingException() {
        super(InterestErrorCode.UNAUTHORIZED, "로그인이 필요합니다.");
    }
}
