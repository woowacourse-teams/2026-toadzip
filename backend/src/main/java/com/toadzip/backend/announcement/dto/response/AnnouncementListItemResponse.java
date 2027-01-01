package com.toadzip.backend.announcement.dto.response;

import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.domain.RecruitmentType;
import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import com.toadzip.backend.housing.domain.RentalType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * supplyConfirmed가 false면 공고문으로 확인하기 전이라 모집수가 없고, 단지 수는 기관 준비 단지로 이어진 단지 수다.
 * calendarEvents는 신청해서 당첨을 확인하기까지의 일정이고, 상세의 캘린더 저장과 같은 규칙으로 고른다.
 * waitlistCount는 supplyHouseholdCount 가운데 예비입주자로 모집하는 수이고, 모집수나 공급표가 없으면 null이다.
 */
public record AnnouncementListItemResponse(
        long announcementId,
        AnnouncementPublicationType publicationType,
        ApplicationStatus applicationStatus,
        RentalType rentalType,
        RecruitmentType recruitmentType,
        String title,
        List<String> regionNames,
        LocalDate publishedAt,
        LocalDate applicationStartAt,
        LocalDate applicationEndAt,
        Integer dDay,
        LocalDate winnerAnnouncementAt,
        long viewCount,
        int supplyComplexCount,
        Integer supplyHouseholdCount,
        Integer waitlistCount,
        AgencyResponse agency,
        BigDecimal actualCompetitionRate,
        BigDecimal predictedCompetitionRate,
        String thumbnailImageUrl,
        List<ApplicationScheduleResponse> applicationSchedules,
        List<CalendarEventResponse> calendarEvents,
        boolean supplyConfirmed
) {

    public AnnouncementListItemResponse {
        regionNames = List.copyOf(regionNames);
        applicationSchedules = List.copyOf(applicationSchedules);
        calendarEvents = List.copyOf(calendarEvents);
    }
}
