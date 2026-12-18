package com.toadzip.backend.region.controller;

import com.toadzip.backend.global.exception.ErrorResponse;
import com.toadzip.backend.global.exception.RequestTraceIdResolver;
import com.toadzip.backend.region.exception.InvalidRegionCodeException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class RegionExceptionAdvice {

    @ExceptionHandler(InvalidRegionCodeException.class)
    public ResponseEntity<ErrorResponse> handleInvalidRegionCode(
            InvalidRegionCodeException exception,
            HttpServletRequest request
    ) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ErrorResponse("INVALID_REGION_CODE", exception.getMessage(),
                        RequestTraceIdResolver.resolve(request)));
    }
}
