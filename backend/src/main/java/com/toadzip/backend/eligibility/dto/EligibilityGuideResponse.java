package com.toadzip.backend.eligibility.dto;

import com.toadzip.backend.eligibility.domain.EligibilityAvailability;
import com.toadzip.backend.eligibility.domain.EligibilityGuide;
import com.toadzip.backend.eligibility.domain.EligibilityGuide.Applicant;
import com.toadzip.backend.eligibility.domain.EligibilityGuide.TargetApplicants;
import java.util.List;

/**
 * 로그인하지 않아도 보는 신청자격 안내. announcementId는 안내를 읽은 공고(정정공고가 있으면 최신 정정공고)다.
 * availability가 AVAILABLE이 아니면 목록은 모두 비어 있다.
 */
public record EligibilityGuideResponse(
        long announcementId, EligibilityAvailability availability, List<TargetApplicants> targets,
        List<Applicant> unlinked, List<String> others) {

    public static EligibilityGuideResponse of(long announcementId, EligibilityGuide guide) {
        return new EligibilityGuideResponse(
                announcementId, EligibilityAvailability.AVAILABLE, guide.targets(), guide.unlinked(), guide.others());
    }

    public static EligibilityGuideResponse unavailable(long announcementId, EligibilityAvailability availability) {
        return new EligibilityGuideResponse(announcementId, availability, List.of(), List.of(), List.of());
    }
}
