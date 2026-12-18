package com.toadzip.backend.feedback.exception;

import com.toadzip.backend.global.exception.BusinessException;
import com.toadzip.backend.global.exception.ErrorResponse.ValidationError;
import java.util.List;

public class FeedbackTargetNotFoundException extends BusinessException {

    private static final String TARGET_NOT_FOUND = "의견을 남길 공고나 단지를 찾을 수 없습니다.";

    public FeedbackTargetNotFoundException() {
        super(FeedbackErrorCode.VALIDATION_FAILED, "요청값이 올바르지 않습니다.");
    }

    @Override
    public List<ValidationError> errors() {
        return List.of(new ValidationError("relatedId", TARGET_NOT_FOUND));
    }
}
