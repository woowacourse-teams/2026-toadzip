package com.toadzip.backend.datachange.controller;

import com.toadzip.backend.global.exception.ErrorResponse;
import com.toadzip.backend.global.exception.RequestTraceIdResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

// Exception까지 잡는 GlobalExceptionAdvice보다 먼저 실행돼야 한다.
@Order(0)
// 대상 컨트롤러는 @AdminManagementApi로 표시한다. admin이 각 기능의 컨트롤러를 알지 않게 한다.
@RestControllerAdvice(annotations = AdminManagementApi.class)
public class AdminManagementValidationAdvice {
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> invalid(IllegalArgumentException exception, HttpServletRequest request) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse("INVALID_REQUEST", exception.getMessage(), RequestTraceIdResolver.resolve(request)));
    }
}
