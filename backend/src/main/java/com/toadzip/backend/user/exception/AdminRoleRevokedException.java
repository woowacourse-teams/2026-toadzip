package com.toadzip.backend.user.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class AdminRoleRevokedException extends BusinessException {

    public AdminRoleRevokedException() {
        super(UserErrorCode.ACCESS_DENIED, "관리자 권한이 필요합니다.");
    }
}
