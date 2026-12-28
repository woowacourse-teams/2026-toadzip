package com.toadzip.backend.admin.dto;

import com.toadzip.backend.user.domain.AdminRole;

/** sessionTimeoutSeconds는 마지막 요청 뒤 로그인이 유지되는 초다. 0 이하면 시간이 지나도 풀리지 않는다. */
public record AdminSessionResponse(String loginIdentifier, AdminRole role, int sessionTimeoutSeconds) {

    public static AdminSessionResponse from(String loginIdentifier, int sessionTimeoutSeconds) {
        return new AdminSessionResponse(loginIdentifier, AdminRole.ADMIN, sessionTimeoutSeconds);
    }
}
