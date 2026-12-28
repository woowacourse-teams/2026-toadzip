package com.toadzip.backend.announcement.service;

import com.toadzip.backend.announcement.attachment.domain.AnnouncementAttachment;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.ReceptionPlace;
import com.toadzip.backend.announcement.domain.RecruitmentType;
import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.announcement.dto.response.AgencyResponse;
import com.toadzip.backend.announcement.dto.response.AnnouncementAttachmentResponse;
import com.toadzip.backend.announcement.dto.response.AnnouncementDetailResponse;
import com.toadzip.backend.announcement.dto.response.AnnouncementListItemResponse;
import com.toadzip.backend.announcement.dto.response.AnnouncementRevisionResponse;
import com.toadzip.backend.announcement.dto.response.AnnouncementScheduleResponse;
import com.toadzip.backend.announcement.dto.response.ApplicationScheduleResponse;
import com.toadzip.backend.announcement.dto.response.CalendarEventResponse;
import com.toadzip.backend.announcement.dto.response.CompetitionResponse;
import com.toadzip.backend.announcement.dto.response.HousingTypeResponse;
import com.toadzip.backend.announcement.dto.response.ReceptionPlaceResponse;
import com.toadzip.backend.announcement.dto.response.SupplyComplexResponse;
import com.toadzip.backend.announcement.dto.response.SupplyRowResponse;
import com.toadzip.backend.announcement.dto.response.SupplyTargetResponse;
import com.toadzip.backend.announcement.home.dto.HomeResponse;
import com.toadzip.backend.announcement.home.service.RecruitedHomes;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementApplicationSchedule;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementCalendar;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementSchedule;
import com.toadzip.backend.announcement.schedule.domain.ApplicationProgress;
import com.toadzip.backend.announcement.schedule.domain.ScheduleType;
import com.toadzip.backend.announcement.supply.domain.ApplicantLabels;
import com.toadzip.backend.announcement.supply.domain.LeaseTerms;
import com.toadzip.backend.announcement.supply.domain.SupplyQuota;
import com.toadzip.backend.announcement.supply.domain.SupplySheet;
import com.toadzip.backend.announcement.supply.service.AnnouncementSupplies;
import com.toadzip.backend.announcement.supply.service.AnnouncementSupplies.AnnouncementSupply;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.domain.HousingTypeNames;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.maintenance.domain.MaintenanceFee;
import com.toadzip.backend.region.repository.RegionCodeResolver;
import com.toadzip.backend.region.repository.RegionSearchResult;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
final class AnnouncementResponseMapper {

    private final RegionCodeResolver regionCodeResolver;

    AnnouncementResponseMapper(RegionCodeResolver regionCodeResolver) {
        this.regionCodeResolver = regionCodeResolver;
    }

    /**
     * linkedComplexes는 공고별 연결 단지(공고↔단지 연결 규칙)다. 단지 수·대표 이미지는 연결 단지로 정하고, 지역은 연결 단지의 지역에
     * 아직 이어지지 않은 단지의 지역(unlinkedRegions)을 더한다. supplies는 공고별 공급
     * ({@link AnnouncementSupplies})이고, 정본을 확정하기 전 공고는 공급이 비어 있다. progresses는 공고별 진행 상황(접수 상태·D-Day·
     * 보일 접수 기간)이고, applicationSchedules는 응답에 보여 줄 접수 일정 목록이다.
     */
    List<AnnouncementListItemResponse> toListItemResponses(
            List<Announcement> announcements,
            Map<Long, AnnouncementSupply> supplies,
            Map<Long, List<HousingComplex>> linkedComplexes,
            Map<Long, List<RegionSearchResult>> unlinkedRegions,
            List<AnnouncementApplicationSchedule> applicationSchedules,
            List<AnnouncementSchedule> schedules,
            Map<Long, ApplicationProgress> progresses
    ) {
        return announcements.stream()
                .map(announcement -> toListItem(
                        announcement,
                        supplies.get(announcement.getId()),
                        linkedComplexes.getOrDefault(announcement.getId(), List.of()),
                        unlinkedRegions.getOrDefault(announcement.getId(), List.of()),
                        applicationSchedules.stream().filter(schedule ->
                                schedule.getAnnouncement().getId().equals(announcement.getId())).toList(),
                        schedules.stream().filter(schedule ->
                                schedule.getAnnouncement().getId().equals(announcement.getId())).toList(),
                        progresses.get(announcement.getId())
                ))
                .toList();
    }

    AnnouncementDetailResponse toDetailResponse(
            Announcement announcement,
            List<AnnouncementSchedule> schedules,
            List<AnnouncementAttachment> attachments,
            AnnouncementSupply supply,
            Map<Long, List<HomeResponse>> homesByRow,
            List<HousingComplex> linkedComplexes,
            Map<Long, MaintenanceFee> maintenanceFees,
            List<RegionSearchResult> unlinkedRegions,
            List<AnnouncementApplicationSchedule> applicationSchedules,
            ApplicationProgress progress
    ) {
        ListAggregate aggregate = aggregate(linkedComplexes, unlinkedRegions, recruitmentCount(announcement, supply.sheet()));
        SupplyComposition supplyComposition = composeSupplyRows(supply.sheet(), homesByRow, maintenanceFees,
                announcement.getSupplyType());
        return new AnnouncementDetailResponse(
                announcement.getId(),
                announcement.getStatus(),
                announcement.getCorrectionCancellationReason(),
                progress.status(),
                announcement.getSupplyType(),
                announcement.getRecruitmentType(),
                announcement.getName(),
                aggregate.regionNames(),
                agencyResponse(announcement.getProvider()),
                announcement.getPostedDate(),
                announcement.getApplicationStartDate(),
                announcement.getApplicationEndDate(),
                progress.dDay(),
                announcement.getWinnerAnnouncementDate(),
                announcement.getViewCount(),
                supplyComposition.targets(),
                aggregate.supplyComplexCount(),
                aggregate.supplyHouseholdCount(),
                announcement.getOriginalUrl(),
                announcement.getReceptionPlaces().stream().map(this::receptionPlaceResponse).toList(),
                schedules.stream().map(this::scheduleResponse).toList(),
                attachments.stream().map(this::attachmentResponse).toList(),
                supplyComposition.supplyRows(),
                new CompetitionResponse(
                        announcement.getActualCompetitionRate(),
                        announcement.getPredictedCompetitionRate()
                ),
                applicationSchedules.stream().map(this::applicationScheduleResponse).toList(),
                revisionResponse(announcement),
                supply.confirmed()
        );
    }

    private AnnouncementListItemResponse toListItem(
            Announcement announcement,
            AnnouncementSupply supply,
            List<HousingComplex> linkedComplexes,
            List<RegionSearchResult> unlinkedRegions,
            List<AnnouncementApplicationSchedule> applicationSchedules,
            List<AnnouncementSchedule> schedules,
            ApplicationProgress progress
    ) {
        ListAggregate aggregate = aggregate(linkedComplexes, unlinkedRegions, recruitmentCount(announcement, supply.sheet()));
        return new AnnouncementListItemResponse(
                announcement.getId(),
                announcement.getStatus(),
                progress.status(),
                announcement.getSupplyType(),
                announcement.getRecruitmentType(),
                announcement.getName(),
                aggregate.regionNames(),
                announcement.getPostedDate(),
                progress.startDate(),
                progress.endDate(),
                progress.dDay(),
                resultAnnouncementDate(announcement, schedules),
                announcement.getViewCount(),
                aggregate.supplyComplexCount(),
                aggregate.supplyHouseholdCount(),
                supply.sheet().waitlistCount(announcement.getRecruitmentType() == RecruitmentType.WAITLIST,
                        aggregate.supplyHouseholdCount()),
                agencyResponse(announcement.getProvider()),
                announcement.getActualCompetitionRate(),
                announcement.getPredictedCompetitionRate(),
                aggregate.thumbnailImageUrl(),
                applicationSchedules.stream().map(this::applicationScheduleResponse).toList(),
                AnnouncementCalendar.of(announcement, schedules, applicationSchedules).untilWinner().stream()
                        .map(CalendarEventResponse::from).toList(),
                supply.confirmed()
        );
    }

    // 당첨자 발표 일정이 공고의 발표일보다 늦게 잡혀 있으면 그 일정을 결과 발표일로 본다.
    private LocalDate resultAnnouncementDate(Announcement announcement, List<AnnouncementSchedule> schedules) {
        LocalDate result = announcement.getWinnerAnnouncementDate();
        for (AnnouncementSchedule schedule : schedules) {
            if (schedule.getScheduleType() != ScheduleType.WINNER_ANNOUNCEMENT) {
                continue;
            }
            LocalDate scheduled = schedule.getEndAt().toLocalDate();
            if (result == null || scheduled.isAfter(result)) {
                result = scheduled;
            }
        }
        return result;
    }

    private ApplicationScheduleResponse applicationScheduleResponse(AnnouncementApplicationSchedule schedule) {
        Long complexId = null;
        String complexName = null;
        if (schedule.getHousingComplex() != null) {
            complexId = schedule.getHousingComplex().getId();
            complexName = schedule.getHousingComplex().getName();
        }
        return new ApplicationScheduleResponse(schedule.getId(), complexId, complexName, schedule.getSupplyRank(),
                schedule.getState(), schedule.getCondition(), schedule.getStartDate(), schedule.getEndDate(),
                schedule.getStartTime(), schedule.getEndTime(), schedule.getSourceUrl(), schedule.getSourcePage());
    }

    private AnnouncementRevisionResponse revisionResponse(Announcement announcement) {
        if (announcement.getRevisionEvidenceUrl() == null) {
            return null;
        }
        SourceKey previousSource = announcement.previousFollowedSource();
        return new AnnouncementRevisionResponse(announcement.getPreviousAnnouncement().getId(),
                previousSource == null ? null : previousSource.value(), announcement.followedSource().value(),
                announcement.getRevisionEvidenceUrl());
    }

    private AgencyResponse agencyResponse(AgencyCode agencyCode) {
        return new AgencyResponse(agencyCode, agencyCode.displayName());
    }

    private ReceptionPlaceResponse receptionPlaceResponse(ReceptionPlace receptionPlace) {
        return new ReceptionPlaceResponse(
                receptionPlace.getName(),
                receptionPlace.getMethod(),
                receptionPlace.getAddress(),
                receptionPlace.getContact(),
                receptionPlace.getUrl(),
                receptionPlace.getGuidance()
        );
    }

    private AnnouncementScheduleResponse scheduleResponse(AnnouncementSchedule schedule) {
        return new AnnouncementScheduleResponse(
                schedule.getId(),
                schedule.getScheduleType(),
                schedule.getName(),
                schedule.getStartAt(),
                schedule.getEndAt(),
                schedule.getComplexName()
        );
    }

    private AnnouncementAttachmentResponse attachmentResponse(AnnouncementAttachment attachment) {
        return new AnnouncementAttachmentResponse(
                attachment.getId(),
                attachment.getFileName(),
                attachment.getFileType(),
                attachment.getFileUrl()
        );
    }

    private SupplyComposition composeSupplyRows(SupplySheet sheet, Map<Long, List<HomeResponse>> homesByRow,
            Map<Long, MaintenanceFee> maintenanceFees, RentalType supplyType) {
        List<SupplyRowResponse> responses = new ArrayList<>();
        Set<String> targets = new LinkedHashSet<>();
        for (SupplySheet.Row row : sheet.rows()) {
            List<HomeResponse> homes = homesByRow.getOrDefault(row.id(), List.of());
            // 대상 구분이 없는 표의 '전체' 칸은 대상이 아니다. 금액이나 따로 센 수가 있을 때만 그 값을 보이려고 남긴다.
            List<SupplySheet.Cell> cells = sheet.cells(row.id()).stream()
                    .filter(cell -> !cell.everyone() || carriesValues(cell, sheet) || carriesHomeLeases(cell, homes))
                    .toList();
            List<SupplyTargetResponse> targetResponses = cells.stream()
                    .map(cell -> supplyTargetResponse(cell, sheet))
                    .toList();
            responses.add(supplyRowResponse(row, sheet, targetResponses, homes, maintenanceFees));
            cells.stream().filter(cell -> !cell.everyone()).map(SupplySheet.Cell::label).forEach(targets::add);
        }
        if (targets.isEmpty()) {
            targets.addAll(applicantsFromTypeNames(sheet.rows(), supplyType));
        }
        return new SupplyComposition(List.copyOf(responses), List.copyOf(targets));
    }

    /**
     * 공급대상을 '전체' 하나로 두고 신청 대상을 형명 끝에 적은 공급표('29'와 '29 (주거약자)'를 따로 둔 행)의 신청 대상. 같은 단지에서
     * 신청형 키({@link HousingTypeNames#key})가 같은 행끼리 {@link ApplicantLabels}로 읽는다. 어느 행에도 표기가 없으면 비어 있다.
     */
    private static Set<String> applicantsFromTypeNames(List<SupplySheet.Row> rows, RentalType supplyType) {
        Set<String> applicants = new LinkedHashSet<>();
        if (rows.stream().allMatch(row -> HousingTypeNames.applicant(typeName(row)).isEmpty())) {
            return applicants;
        }
        Map<List<String>, List<String>> siblings = new LinkedHashMap<>();
        for (SupplySheet.Row row : rows) {
            siblings.computeIfAbsent(sameTypeKey(row), key -> new ArrayList<>()).add(typeName(row));
        }
        boolean generalSupply = supplyType == RentalType.NATIONAL_RENTAL || supplyType == RentalType.PERMANENT_RENTAL;
        for (SupplySheet.Row row : rows) {
            String label = ApplicantLabels.of(typeName(row), siblings.get(sameTypeKey(row)), supplyType);
            if (!label.isEmpty()) {
                applicants.add(label);
            } else if (generalSupply) {
                // 표기 없는 짝 없는 줄('37')은 국민·영구임대의 일반공급이다.
                applicants.add(ApplicantLabels.GENERAL);
            } else {
                // 표기 없는 줄이 누구의 것인지 모르면 일부 대상만 보이지 않고 '공고문 확인'으로 둔다.
                return new LinkedHashSet<>();
            }
        }
        return applicants;
    }

    private static List<String> sameTypeKey(SupplySheet.Row row) {
        String place = row.complex() != null ? "c:" + row.complex().getId() : "n:" + row.sourceComplexName();
        return List.of(place, HousingTypeNames.key(typeName(row)));
    }

    private static String typeName(SupplySheet.Row row) {
        return row.displayTypeName() != null ? row.displayTypeName() : row.sourceHousingTypeName();
    }

    private SupplyRowResponse supplyRowResponse(
            SupplySheet.Row row,
            SupplySheet sheet,
            List<SupplyTargetResponse> targetResponses,
            List<HomeResponse> homes,
            Map<Long, MaintenanceFee> maintenanceFees
    ) {
        return new SupplyRowResponse(
                row.id(),
                row.sourceComplexName(),
                row.sourceHousingTypeName(),
                supplyComplexResponse(row.complex()),
                housingTypeResponse(row.housingType()),
                row.expectedMoveInMonth(),
                row.supplyCategory().toSupplyType(),
                sheet.rowCount(row.id(), SupplyQuota.Kind.WINNER),
                targetResponses,
                sheet.sharedAcrossRows(row.id(), SupplyQuota.Kind.WINNER)
                        .map(quota -> new SupplyRowResponse.SharedRecruitment(quota.id(), quota.count()))
                        .orElse(null),
                row.exclusiveArea(), row.supplyArea(), row.adminModified(), row.displayTypeName(),
                row.complexes().stream().map(this::supplyComplexResponse).toList(),
                homes,
                homes.isEmpty() ? null : RecruitedHomes.grouped(homes),
                maintenanceFeeOf(row, maintenanceFees)
        );
    }

    /** 단지 한 곳에서 한 가지 면적으로 모집하는 행에만 있다. */
    private static Long maintenanceFeeOf(SupplySheet.Row row, Map<Long, MaintenanceFee> maintenanceFees) {
        if (row.complex() == null || row.exclusiveArea() == null) {
            return null;
        }
        return Optional.ofNullable(maintenanceFees.get(row.complex().getId()))
                .map(fee -> fee.commonFeeOf(row.exclusiveArea())).orElse(null);
    }

    private SupplyComplexResponse supplyComplexResponse(HousingComplex housingComplex) {
        if (housingComplex == null) {
            return null;
        }
        return new SupplyComplexResponse(
                housingComplex.getId(),
                housingComplex.getName(),
                housingComplex.getAddress().getRoadAddress(),
                housingComplex.getAddress().getLatitude(),
                housingComplex.getAddress().getLongitude(),
                housingComplex.getTotalHouseholdCount(),
                housingComplex.getImageUrl()
        );
    }

    private HousingTypeResponse housingTypeResponse(HousingType housingType) {
        if (housingType == null) {
            return null;
        }
        return new HousingTypeResponse(
                housingType.getId(),
                housingType.getName(),
                housingType.getExclusiveArea(),
                housingType.getSupplyArea(),
                housingType.getFloorPlanUrl(),
                null
        );
    }

    private SupplyTargetResponse supplyTargetResponse(SupplySheet.Cell cell, SupplySheet sheet) {
        LeaseTerms.Amounts amounts = sheet.lease(cell).map(SupplySheet.Lease::amounts)
                .orElse(new LeaseTerms.Amounts(null, null, null));
        return new SupplyTargetResponse(
                cell.id(),
                cell.label(),
                null,
                sheet.ownCount(cell, SupplyQuota.Kind.WINNER),
                sheet.ownCount(cell, SupplyQuota.Kind.RESERVE),
                exactLong(amounts.rentalDeposit()),
                exactLong(amounts.monthlyRent()),
                exactLong(amounts.convertedDeposit()),
                blankToNull(cell.applicationCondition()),
                sharedCount(sheet, cell, SupplyQuota.Kind.WINNER),
                sharedCount(sheet, cell, SupplyQuota.Kind.RESERVE)
        );
    }

    private SupplyTargetResponse.SharedCount sharedCount(SupplySheet sheet, SupplySheet.Cell cell, SupplyQuota.Kind kind) {
        return sheet.sharedInRow(cell, kind)
                .map(shared -> new SupplyTargetResponse.SharedCount(shared.count(), shared.members().stream()
                        .map(SupplySheet.Cell::label).toList()))
                .orElse(null);
    }

    private static boolean carriesValues(SupplySheet.Cell cell, SupplySheet sheet) {
        return sheet.lease(cell).isPresent() || sheet.ownCount(cell, SupplyQuota.Kind.RESERVE) != null
                || sheet.ownCount(cell, SupplyQuota.Kind.WINNER) != null && sheet.cells(cell.rowId()).size() > 1;
    }

    private static boolean carriesHomeLeases(SupplySheet.Cell cell, List<HomeResponse> homes) {
        return homes.stream().flatMap(home -> home.leases().stream()).anyMatch(lease -> lease.supplyTargetId() == cell.id());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private Long exactLong(BigDecimal amount) {
        if (amount == null) {
            return null;
        }
        return amount.longValueExact();
    }

    /** 매입임대는 신청하는 곳마다 수를 따로 적는다. 관리자가 한 곳이라도 비워 두면 아는 수만 더해 전체처럼 보이지 않게 모른다고 한다. */
    private static Integer recruitmentCount(Announcement announcement, SupplySheet sheet) {
        if (announcement.getSupplyType() == RentalType.PURCHASED_RENTAL && !sheet.countsEveryRow()) {
            return null;
        }
        return sheet.recruitmentTotal(announcement.getRecruitmentType() == RecruitmentType.WAITLIST);
    }

    private ListAggregate aggregate(List<HousingComplex> linkedComplexes, List<RegionSearchResult> unlinkedRegions,
            Integer recruitmentCount) {
        Set<String> regionNames = new LinkedHashSet<>();
        String thumbnailImageUrl = null;
        for (HousingComplex housingComplex : linkedComplexes) {
            Address address = housingComplex.getAddress();
            addRegionName(regionNames, address.getProvinceCode(), address.getCityCountyDistrictCode());
            if (thumbnailImageUrl == null && housingComplex.getImageUrl() != null) {
                thumbnailImageUrl = housingComplex.getImageUrl();
            }
        }
        unlinkedRegions.forEach(region ->
                addRegionName(regionNames, region.regionCode().substring(0, 2), region.districtCode()));
        return new ListAggregate(
                List.copyOf(regionNames),
                linkedComplexes.size(),
                recruitmentCount,
                thumbnailImageUrl
        );
    }

    private void addRegionName(Set<String> regionNames, String provinceCode, String cityCountyDistrictCode) {
        regionCodeResolver.resolve(provinceCode, cityCountyDistrictCode).ifPresent(regionNames::add);
    }

    private record ListAggregate(
            List<String> regionNames,
            int supplyComplexCount,
            Integer supplyHouseholdCount,
            String thumbnailImageUrl
    ) {
    }

    private record SupplyComposition(List<SupplyRowResponse> supplyRows, List<String> targets) {
    }
}
