package com.toadzip.backend.announcement.domain;

import static com.toadzip.backend.announcement.domain.Announcement.validateNotBlank;
import static com.toadzip.backend.announcement.domain.Announcement.validateRequired;

import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 사람이 정하는 공고 기본정보 묶음. 관리자 등록은 이 값으로 확정된 공고를 만들고({@link Announcement#register}), 관리자 수정과 공고문
 * 보정은 이 값으로 기본정보를 바꾼다({@link Announcement#reviseByAdmin}). 공개 공고가 가져야 할 값이 모두 있어야 만들 수 있다.
 */
public record AnnouncementBasics(
        String name,
        RentalType supplyType,
        RecruitmentType recruitmentType,
        AgencyCode provider,
        LocalDate postedDate,
        LocalDate applicationStartDate,
        LocalDate applicationEndDate,
        LocalDate winnerAnnouncementDate,
        String originalUrl,
        List<ReceptionPlace> receptionPlaces
) {

    /** 공고 기본정보 검증은 여기 한 곳에서 한다(공고 생성도 이 묶음을 받는다). 접수처를 빼면 접수처가 없는 공고다. */
    public AnnouncementBasics {
        validateNotBlank(name, "공고명");
        validateRequired(supplyType, "공급유형");
        validateRequired(recruitmentType, "모집유형");
        validateRequired(provider, "공급기관");
        validateRequired(postedDate, "게시일");
        ApplicationSchedule.complete(applicationStartDate, applicationEndDate, winnerAnnouncementDate);
        validateNotBlank(originalUrl, "원문 URL");
        receptionPlaces = receptionPlaces == null ? List.of()
                : Collections.unmodifiableList(new ArrayList<>(receptionPlaces));
    }

    ApplicationSchedule schedule() {
        return ApplicationSchedule.complete(applicationStartDate, applicationEndDate, winnerAnnouncementDate);
    }
}
