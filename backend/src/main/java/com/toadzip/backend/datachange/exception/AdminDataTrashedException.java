package com.toadzip.backend.datachange.exception;

/** 휴지통에 있는 공고·단지·주택형을 바꾸거나 연결 대상으로 쓰려는 요청. 복구한 뒤에 다시 할 수 있다. */
public class AdminDataTrashedException extends AdminDataConflictException {
    public AdminDataTrashedException(String message) { super(DataChangeErrorCode.ADMIN_DATA_TRASHED, message); }
}
