package com.toadzip.backend.interest.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class BookmarkTargetUnavailableException extends BusinessException {
    public BookmarkTargetUnavailableException() {
        super(InterestErrorCode.BOOKMARK_TARGET_UNAVAILABLE, "저장할 대상을 찾을 수 없습니다.");
    }
}
