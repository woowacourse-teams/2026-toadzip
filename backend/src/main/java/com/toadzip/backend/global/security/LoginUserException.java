package com.toadzip.backend.global.security;

import org.springframework.http.HttpStatus;

public class LoginUserException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    private LoginUserException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    static LoginUserException missing() {
        return new LoginUserException(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "로그인이 필요합니다.");
    }

    static LoginUserException notMember() {
        return new LoginUserException(HttpStatus.FORBIDDEN, "FORBIDDEN", "회원 계정으로만 이용할 수 있습니다.");
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
