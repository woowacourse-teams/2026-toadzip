package com.toadzip.backend.user.service;

import com.toadzip.backend.user.domain.AdminAuthenticationAuditAction;
import com.toadzip.backend.user.domain.AdminAuthenticationAuditLog;
import com.toadzip.backend.user.domain.AdminAuthenticationAuditResult;
import com.toadzip.backend.user.repository.AdminAuthenticationAuditLogRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminAuthenticationAuditService {

    private final AdminAuthenticationAuditLogRepository auditLogRepository;
    private final Clock clock;

    @Transactional
    public void recordLoginSuccess(String loginIdentifier, String requestTraceId) {
        record(
                AdminAuthenticationAuditAction.LOGIN,
                AdminAuthenticationAuditResult.SUCCESS,
                loginIdentifier,
                requestTraceId
        );
    }

    @Transactional
    public void recordLogout(String loginIdentifier, String requestTraceId) {
        record(
                AdminAuthenticationAuditAction.LOGOUT,
                AdminAuthenticationAuditResult.SUCCESS,
                loginIdentifier,
                requestTraceId
        );
    }

    private void record(
            AdminAuthenticationAuditAction action,
            AdminAuthenticationAuditResult result,
            String loginIdentifier,
            String requestTraceId
    ) {
        AdminAuthenticationAuditLog auditLog = AdminAuthenticationAuditLog.create(
                action,
                result,
                loginIdentifier,
                requestTraceId,
                LocalDateTime.now(clock)
        );
        auditLogRepository.save(auditLog);
    }
}
