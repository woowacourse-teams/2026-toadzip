package com.toadzip.backend.housing.repository;

import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import com.toadzip.backend.region.domain.RegionCode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

import com.toadzip.backend.announcement.domain.RecruitmentType;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;

public record HousingComplexFilterCondition(
        String keyword,
        String provinceCode,
        Set<RegionCode> regionCodes,
        Set<RentalType> rentalTypes,
        Set<ApplicationStatus> applicationStatuses,
        Set<AgencyCode> agencyCodes,
        Set<RecruitmentType> recruitmentTypes,
        BigDecimal minDeposit,
        BigDecimal maxDeposit,
        BigDecimal minMonthlyRent,
        BigDecimal maxMonthlyRent,
        BigDecimal minExclusiveArea,
        BigDecimal maxExclusiveArea,
        Integer builtYearFrom,
        Integer builtYearTo,
        Boolean hasElevator,
        Boolean hasActiveAnnouncement,
        LocalDate today
) {
    public HousingComplexFilterCondition {
        regionCodes = Set.copyOf(regionCodes);
        rentalTypes = Set.copyOf(rentalTypes);
        applicationStatuses = Set.copyOf(applicationStatuses);
        agencyCodes = Set.copyOf(agencyCodes);
        recruitmentTypes = Set.copyOf(recruitmentTypes);
    }
}
