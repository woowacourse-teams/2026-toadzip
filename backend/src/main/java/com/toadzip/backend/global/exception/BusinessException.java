package com.toadzip.backend.global.exception;

import com.toadzip.backend.global.exception.ErrorResponse.ValidationError;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;

/**
 * API 오류 응답으로 바뀌는 예외. {@link GlobalExceptionAdvice}가 오류 코드의 상태·code와 예외 메시지로 응답한다.
 * 메시지는 사용자에게 그대로 보인다.
 */
public abstract class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;

    protected BusinessException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    protected BusinessException(ErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    /** 응답의 필드별 오류. 요청값 검증처럼 어느 칸이 틀렸는지 알려야 할 때만 채운다. */
    public List<ValidationError> errors() {
        return List.of();
    }

    /** 응답에 더할 헤더. */
    public HttpHeaders headers() {
        return HttpHeaders.EMPTY;
    }

    /** 개인 정보가 담긴 오류 응답을 브라우저·프록시가 저장하지 않게 하는 헤더. */
    protected static HttpHeaders noStoreHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setCacheControl(CacheControl.noStore());
        return headers;
    }
}
