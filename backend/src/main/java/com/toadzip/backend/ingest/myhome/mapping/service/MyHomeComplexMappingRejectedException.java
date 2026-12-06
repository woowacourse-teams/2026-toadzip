package com.toadzip.backend.ingest.myhome.mapping.service;

import com.toadzip.backend.ingest.myhome.mapping.domain.MyHomeComplexMappingFailureReason;

class MyHomeComplexMappingRejectedException extends RuntimeException {

    private final MyHomeComplexMappingFailureReason reason;

    MyHomeComplexMappingRejectedException(MyHomeComplexMappingFailureReason reason, String detail) {
        super(detail);
        this.reason = reason;
    }

    MyHomeComplexMappingFailureReason reason() {
        return reason;
    }
}
