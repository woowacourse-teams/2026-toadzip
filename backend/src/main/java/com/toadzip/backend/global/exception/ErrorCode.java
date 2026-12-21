package com.toadzip.backend.global.exception;

import org.springframework.http.HttpStatus;

/**
 * API 오류 응답의 HTTP 상태와 code. 프론트가 이 둘로 화면을 나누므로 도메인마다 enum으로 모아 계약을 한곳에서 본다.
 * 응답 code는 enum 상수 이름이다.
 */
public interface ErrorCode {

    HttpStatus status();

    String name();
}
