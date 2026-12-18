package com.toadzip.backend.user.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class AdminUserNotFoundException extends BusinessException {

    public AdminUserNotFoundException() {
        super(UserErrorCode.USER_NOT_FOUND, "회원을 찾을 수 없습니다.");
    }
}
