package com.toadzip.backend.writeownership.controller;

import com.toadzip.backend.global.exception.ErrorResponse;
import com.toadzip.backend.global.exception.RequestTraceIdResolver;
import com.toadzip.backend.writeownership.exception.WriteOwnershipUnavailableException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class WriteOwnershipExceptionAdvice {

    // 클라이언트가 이 code로 수집·정제 실행 중임을 구분하므로 이름을 바꾸지 않는다.
    private static final String INGEST_ALREADY_RUNNING = "INGEST_ALREADY_RUNNING";

    @ExceptionHandler(WriteOwnershipUnavailableException.class)
    public ResponseEntity<ErrorResponse> handleWriteOwnershipUnavailable(
            WriteOwnershipUnavailableException exception,
            HttpServletRequest request
    ) {
        ErrorResponse errorResponse = new ErrorResponse(
                INGEST_ALREADY_RUNNING,
                exception.getMessage(),
                RequestTraceIdResolver.resolve(request)
        );
        return ResponseEntity.status(HttpStatus.CONFLICT).body(errorResponse);
    }
}
