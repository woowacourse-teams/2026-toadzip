package com.toadzip.backend.user.exception;

import com.toadzip.backend.global.exception.BusinessException;

public class SelfAdminRevokeException extends BusinessException {

    public SelfAdminRevokeException() {
        super(UserErrorCode.SELF_ADMIN_REVOKE, "자기 자신의 관리자 권한은 뺄 수 없습니다.");
    }
}
