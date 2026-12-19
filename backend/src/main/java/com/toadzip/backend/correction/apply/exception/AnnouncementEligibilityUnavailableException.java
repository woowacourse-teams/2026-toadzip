package com.toadzip.backend.correction.apply.exception;

import com.toadzip.backend.announcement.exception.AnnouncementErrorCode;
import com.toadzip.backend.global.exception.BusinessException;

/**
 * 미확정 공고를 공개하는 보정에서 신청자격을 함께 공개하지 못해 보정 적용까지 되돌렸다. 메시지는 신청자격을 만들지 못한 이유로 관리자에게
 * 그대로 보인다. 관리자는 신청자격 없이 공개를 골라 다시 적용할 수 있다.
 */
public class AnnouncementEligibilityUnavailableException extends BusinessException {

    public AnnouncementEligibilityUnavailableException(String message, Throwable cause) {
        super(AnnouncementErrorCode.ANNOUNCEMENT_ELIGIBILITY_UNAVAILABLE, message, cause);
    }
}
