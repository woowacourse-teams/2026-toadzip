package com.toadzip.backend.global.security;

import com.toadzip.backend.global.exception.BusinessException;

public class LoginUserException extends BusinessException {

    private LoginUserException(SecurityErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    static LoginUserException missing() {
        return new LoginUserException(SecurityErrorCode.AUTHENTICATION_REQUIRED, "로그인이 필요합니다.");
    }

    static LoginUserException notMember() {
        return new LoginUserException(SecurityErrorCode.FORBIDDEN, "회원 계정으로만 이용할 수 있습니다.");
    }
}
