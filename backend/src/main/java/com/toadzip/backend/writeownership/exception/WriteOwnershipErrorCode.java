package com.toadzip.backend.writeownership.exception;

import com.toadzip.backend.global.exception.ErrorCode;
import org.springframework.http.HttpStatus;

public enum WriteOwnershipErrorCode implements ErrorCode {
    /** 클라이언트가 이 code로 수집·정제 실행 중임을 구분하므로 이름을 바꾸지 않는다. */
    INGEST_ALREADY_RUNNING(HttpStatus.CONFLICT);

    private final HttpStatus status;

    WriteOwnershipErrorCode(HttpStatus status) {
        this.status = status;
    }

    @Override
    public HttpStatus status() {
        return status;
    }
}
