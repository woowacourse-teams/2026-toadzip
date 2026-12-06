package com.toadzip.backend.writeownership.service;

import com.toadzip.backend.writeownership.repository.WriteOwnershipLock.Lease;
import com.toadzip.backend.writeownership.repository.WriteOwnershipRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class WriteOwnershipGuard {

    private final WriteOwnershipRepository ownershipRepository;

    public WriteOwnershipGuard(WriteOwnershipRepository ownershipRepository) {
        this.ownershipRepository = ownershipRepository;
    }

    public void verifyWrite() {
        WriteOwnershipScope.current().ifPresent(this::verifyWrite);
    }

    private void verifyWrite(Lease lease) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("실행 소유권은 쓰기 트랜잭션 안에서 확인해야 합니다.");
        }
        boolean alreadyVerified = TransactionSynchronizationManager.getSynchronizations().stream()
                .anyMatch(synchronization -> synchronization instanceof OwnershipSynchronization ownership
                        && ownership.lease() == lease);
        if (alreadyVerified) {
            return;
        }
        lease.verifyHeld();
        ownershipRepository.lockAndVerify(lease.ownerId(), lease.generation());
        TransactionSynchronizationManager.registerSynchronization(new OwnershipSynchronization(lease));
    }

    private record OwnershipSynchronization(Lease lease) implements TransactionSynchronization {

        @Override
        public void beforeCommit(boolean readOnly) {
            lease.verifyHeld();
        }
    }
}
