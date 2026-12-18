package com.toadzip.backend.announcement.domain;

import com.toadzip.backend.housing.domain.RentalType;
import java.time.LocalDate;
import java.util.List;

/**
 * 기관 원천 하나가 이번 정제에서 알려 준 공고 값이다. 원천만 보고 만들고 기존 공고 값을 넣지 않는다. 원천에 없는 값은 null(모름)이다. 그 값을
 * 공고에 어떻게 반영할지(모르면 기존 값 유지, 사람이 정한 공고면 덮지 않고 원천 검토로 표시, 확인된 일정은 덮지 않음)는
 * {@link Announcement#observeSource}가 정하고, 규칙은 기관마다 같다.
 *
 * @param schedule 원천이 일정을 읽는 기관이면 읽은 일정이고, 일정을 주지 않는 원천이면 null이다.
 * @param correctionReason 원천이 준 정정·취소 사유. 없으면 null이다.
 * @param fingerprintValues 원천 지문을 만드는 값. 이번 정제가 본 원천 값(스냅숏 밖 LH 일정 행 포함)이고, 공고 값으로 채운 값은 넣지 않는다.
 *     {@link Announcement#observeSource}가 원천 값을 반영한 뒤 지문으로 남긴다.
 */
public record AgencyAnnouncementSnapshot(
        String name,
        LocalDate postedDate,
        String originalUrl,
        RentalType supplyType,
        RecruitmentType recruitmentType,
        Schedule schedule,
        String correctionReason,
        List<String> fingerprintValues
) {

    public AgencyAnnouncementSnapshot {
        fingerprintValues = List.copyOf(fingerprintValues);
    }

    /** 원천이 읽은 접수 기간과 당첨자 발표일. 읽지 못한 값은 null이다. 시작일이 종료일보다 늦은 기간은 읽지 못한 것으로 본다. */
    public record Schedule(LocalDate applicationStartDate, LocalDate applicationEndDate,
            LocalDate winnerAnnouncementDate) {

        public Schedule {
            if (applicationStartDate == null || applicationEndDate == null
                    || applicationEndDate.isBefore(applicationStartDate)) {
                applicationStartDate = null;
                applicationEndDate = null;
            }
        }
    }
}
