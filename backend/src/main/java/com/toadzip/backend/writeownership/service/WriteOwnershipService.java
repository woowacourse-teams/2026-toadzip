package com.toadzip.backend.writeownership.service;

import com.toadzip.backend.writeownership.exception.WriteOwnershipUnavailableException;
import com.toadzip.backend.writeownership.repository.WriteOwnershipLock;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Service;

@Service
public class WriteOwnershipService {

    private final WriteOwnershipLock executionLock;

    public WriteOwnershipService(WriteOwnershipLock executionLock) {
        this.executionLock = executionLock;
    }

    public Execution acquire() {
        var lease = executionLock.tryAcquire().orElseThrow(() -> new WriteOwnershipUnavailableException(
                "다른 데이터 수집·정제 작업이 이미 실행 중입니다."
        ));
        return new Execution(lease, WriteOwnershipScope.open(lease));
    }

    public static final class Execution implements AutoCloseable {

        private final WriteOwnershipLock.Lease lease;
        private final WriteOwnershipScope scope;
        private final AtomicBoolean closed = new AtomicBoolean();

        private Execution(WriteOwnershipLock.Lease lease, WriteOwnershipScope scope) {
            this.lease = lease;
            this.scope = scope;
        }

        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            try {
                scope.close();
            }
            finally {
                lease.close();
            }
        }
    }
}
