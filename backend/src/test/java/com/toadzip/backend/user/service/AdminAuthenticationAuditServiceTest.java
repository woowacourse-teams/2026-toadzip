package com.toadzip.backend.user.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;

import com.toadzip.backend.user.domain.AdminAuthenticationAuditLog;
import com.toadzip.backend.user.repository.AdminAuthenticationAuditLogRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AdminAuthenticationAuditServiceTest {

    @Mock private AdminAuthenticationAuditLogRepository auditLogs;

    @Test
    void 감사_시각을_주입한_Clock의_서울_시각으로_남긴다() {
        Clock seoul = Clock.fixed(Instant.parse("2026-12-18T11:25:19Z"), ZoneId.of("Asia/Seoul"));

        new AdminAuthenticationAuditService(auditLogs, seoul).recordLoginSuccess("admin", "trace");

        ArgumentCaptor<AdminAuthenticationAuditLog> saved = ArgumentCaptor.forClass(AdminAuthenticationAuditLog.class);
        verify(auditLogs).save(saved.capture());
        assertEquals(LocalDateTime.of(2026, 12, 18, 20, 25, 19), saved.getValue().getOccurredAt());
    }
}
