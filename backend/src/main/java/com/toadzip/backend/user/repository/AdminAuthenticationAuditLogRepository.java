package com.toadzip.backend.user.repository;

import com.toadzip.backend.user.domain.AdminAuthenticationAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AdminAuthenticationAuditLogRepository extends JpaRepository<AdminAuthenticationAuditLog, Long> {
}
