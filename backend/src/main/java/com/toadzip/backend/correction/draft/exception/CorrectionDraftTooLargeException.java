package com.toadzip.backend.correction.draft.exception;

import com.toadzip.backend.announcement.exception.AnnouncementErrorCode;
import com.toadzip.backend.global.exception.BusinessException;

public class CorrectionDraftTooLargeException extends BusinessException {
    public CorrectionDraftTooLargeException() {
        super(AnnouncementErrorCode.ANNOUNCEMENT_CORRECTION_DRAFT_TOO_LARGE, "초안이 너무 커서 저장하지 못했습니다. 2MB 이하만 저장할 수 있습니다.");
    }
}
