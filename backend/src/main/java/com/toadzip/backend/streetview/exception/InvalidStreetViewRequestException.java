package com.toadzip.backend.streetview.exception;

import com.toadzip.backend.global.exception.BusinessException;
import com.toadzip.backend.global.exception.ErrorResponse.ValidationError;
import java.util.List;

public class InvalidStreetViewRequestException extends BusinessException {

    private final String field;
    private final String reason;

    public InvalidStreetViewRequestException(String field, String reason) {
        super(StreetViewErrorCode.VALIDATION_FAILED, "요청값이 올바르지 않습니다.");
        this.field = field;
        this.reason = reason;
    }

    @Override
    public List<ValidationError> errors() {
        return List.of(new ValidationError(field, reason));
    }
}
