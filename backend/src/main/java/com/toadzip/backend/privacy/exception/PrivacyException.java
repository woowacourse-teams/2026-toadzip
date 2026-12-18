package com.toadzip.backend.privacy.exception;

import com.toadzip.backend.global.exception.BusinessException;
import org.springframework.http.HttpHeaders;

public class PrivacyException extends BusinessException {

    public PrivacyException(PrivacyErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    @Override
    public HttpHeaders headers() {
        return noStoreHeaders();
    }
}
