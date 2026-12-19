package com.toadzip.backend.correction.apply.repository;

import com.toadzip.backend.correction.apply.domain.SupplyCorrectionRecord;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SupplyCorrectionRecordRepository extends JpaRepository<SupplyCorrectionRecord, Long> {
    Optional<SupplyCorrectionRecord> findByOperationId(UUID operationId);
}
