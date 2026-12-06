package com.toadzip.backend.writeownership.service;

import com.toadzip.backend.writeownership.repository.WriteOwnershipLock.Lease;
import java.util.Optional;

/** 지금 스레드가 잡고 있는 쓰기 소유권. 수집·정제 실행과 관리자 보정이 같은 범위를 쓴다. */
public final class WriteOwnershipScope implements AutoCloseable {

    private static final ThreadLocal<Lease> CURRENT = new ThreadLocal<>();

    private final Lease previous;

    private WriteOwnershipScope(Lease lease) {
        previous = CURRENT.get();
        set(lease);
    }

    /** lease가 없으면 소유권 밖의 범위를 연다. 작업 스레드에 소유권 없는 상태를 그대로 넘길 때 쓴다. */
    public static WriteOwnershipScope open(Lease lease) {
        return new WriteOwnershipScope(lease);
    }

    public static Optional<Lease> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    /** 쓰기 소유권을 잡았으면 아직 잡고 있는지 확인한다. 소유권 밖의 호출은 확인하지 않는다. */
    public static void verifyHeld() {
        current().ifPresent(Lease::verifyHeld);
    }

    private static void set(Lease lease) {
        if (lease == null) {
            CURRENT.remove();
            return;
        }
        CURRENT.set(lease);
    }

    @Override
    public void close() {
        set(previous);
    }
}
