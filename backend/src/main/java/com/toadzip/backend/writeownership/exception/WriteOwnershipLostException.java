package com.toadzip.backend.writeownership.exception;

public class WriteOwnershipLostException extends RuntimeException {

    public WriteOwnershipLostException() {
        super("데이터 수집·정제 실행의 소유권을 잃어 작업을 중단했습니다.");
    }

    public WriteOwnershipLostException(Throwable cause) {
        super("데이터 수집·정제 실행의 소유권을 확인할 수 없어 작업을 중단했습니다.", cause);
    }
}
