package com.toadzip.backend.housing.service;

import com.toadzip.backend.announcement.schedule.domain.AnnouncementDDay;
import com.toadzip.backend.housing.dto.response.BasicRentalConditionResponse;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

import com.toadzip.backend.announcement.home.dto.HomeResponse;
import com.toadzip.backend.housing.dto.response.CurrentAnnouncementHomesResponse;
import com.toadzip.backend.housing.dto.response.CurrentAnnouncementResponse;
import com.toadzip.backend.housing.dto.response.CurrentSupplyConditionResponse;
import com.toadzip.backend.housing.dto.response.HousingComplexAddressResponse;
import com.toadzip.backend.housing.dto.response.HousingComplexDetailResponse;
import com.toadzip.backend.housing.dto.response.HousingTypeDetailResponse;
import com.toadzip.backend.housing.repository.ComplexDetailRow;
import com.toadzip.backend.housing.repository.CurrentAnnouncementRow;
import com.toadzip.backend.housing.repository.CurrentAnnouncementTargetRow;
import com.toadzip.backend.housing.repository.CurrentSupplyConditionRow;
import com.toadzip.backend.housing.repository.HousingTypeDetailRow;
import com.toadzip.backend.region.repository.RegionCodeResolver;

@Component
class HousingComplexDetailMapper {

    private final HousingComplexCodeMapper codeMapper;

    private final RegionCodeResolver regionCodeResolver;

    public HousingComplexDetailMapper(
            HousingComplexCodeMapper codeMapper,
            RegionCodeResolver regionCodeResolver
    ) {
        this.codeMapper = codeMapper;
        this.regionCodeResolver = regionCodeResolver;
    }

    public HousingComplexDetailResponse toResponse(
            ComplexDetailRow complex,
            List<HousingTypeDetailRow> housingTypes,
            List<CurrentSupplyConditionRow> supplyConditions,
            List<CurrentAnnouncementRow> announcements,
            List<CurrentAnnouncementTargetRow> announcementTargets,
            List<CurrentAnnouncementHomesResponse> homes,
            Set<Long> unconfirmedAnnouncementIds,
            LocalDate today
    ) {
        Map<Long, List<CurrentSupplyConditionResponse>> conditionsByHousingType = groupSupplyConditions(
                supplyConditions
        );
        Map<Long, List<String>> targetsByAnnouncement = groupAnnouncementTargets(announcementTargets);
        List<HousingTypeDetailResponse> types = toHousingTypes(housingTypes, conditionsByHousingType);
        AmountRange deposit = currentAmountRange(types, homes, CurrentSupplyConditionResponse::deposit,
                BasicRentalConditionResponse::deposit, HomeResponse.Lease::deposit);
        AmountRange monthlyRent = currentAmountRange(types, homes, CurrentSupplyConditionResponse::monthlyRent,
                BasicRentalConditionResponse::monthlyRent, HomeResponse.Lease::monthlyRent);
        return new HousingComplexDetailResponse(
                complex.complexId(),
                complex.name(),
                codeMapper.toRentalType(complex.rentalType()),
                codeMapper.toAgency(complex.agencyCode()),
                toAddress(complex),
                complex.completionDate(),
                codeMapper.toBuildingType(complex.buildingType()),
                complex.hasElevator(),
                codeMapper.toHeatingType(complex.heatingType()),
                codeMapper.toCorridorType(complex.corridorType()),
                complex.moveOutCountLastYear(),
                complex.totalHouseholdCount(),
                complex.totalParkingCount(),
                deposit.min(),
                deposit.max(),
                monthlyRent.min(),
                monthlyRent.max(),
                toImages(complex.imageUrl()),
                null,
                types,
                toAnnouncements(announcements, targetsByAnnouncement, unconfirmedAnnouncementIds, today),
                homes
        );
    }

    private Map<Long, List<CurrentSupplyConditionResponse>> groupSupplyConditions(
            List<CurrentSupplyConditionRow> rows
    ) {
        Map<Long, List<CurrentSupplyConditionResponse>> grouped = new LinkedHashMap<>();
        for (CurrentSupplyConditionRow row : rows) {
            grouped.computeIfAbsent(row.housingTypeId(), ignored -> new ArrayList<>())
                    .add(toSupplyCondition(row));
        }
        return grouped;
    }

    private CurrentSupplyConditionResponse toSupplyCondition(CurrentSupplyConditionRow row) {
        return new CurrentSupplyConditionResponse(
                row.target(),
                toLongExact(row.deposit()),
                toLongExact(row.monthlyRent()),
                toLongExact(row.convertibleDeposit()),
                row.postedDate(),
                row.supplyConfirmed()
        );
    }

    private Map<Long, List<String>> groupAnnouncementTargets(List<CurrentAnnouncementTargetRow> rows) {
        Map<Long, List<String>> grouped = new LinkedHashMap<>();
        for (CurrentAnnouncementTargetRow row : rows) {
            grouped.computeIfAbsent(row.announcementId(), ignored -> new ArrayList<>())
                    .add(row.target());
        }
        return grouped;
    }

    private HousingComplexAddressResponse toAddress(ComplexDetailRow complex) {
        String regionName = regionCodeResolver.resolve(
                complex.provinceCode(),
                complex.cityCountyDistrictCode()
        ).orElseThrow(() -> new IllegalStateException("저장된 단지 지역코드를 해석할 수 없다."));
        return new HousingComplexAddressResponse(
                regionName,
                complex.roadAddress(),
                complex.latitude(),
                complex.longitude()
        );
    }

    private List<String> toImages(String imageUrl) {
        if (imageUrl == null) {
            return List.of();
        }
        return List.of(imageUrl);
    }

    /**
     * 단지의 금액 범위. 현재 공급조건이 있는 주택형은 그 조건들의 금액, 없는 주택형은 기본 임대조건이 지금 금액이고, 지금 모집하는 집은 그
     * 집의 금액이다. 목록·지도의 금액 범위와 금액 필터({@code HousingTypePriceSql})와 같은 기준이다.
     */
    private AmountRange currentAmountRange(
            List<HousingTypeDetailResponse> types,
            List<CurrentAnnouncementHomesResponse> homes,
            Function<CurrentSupplyConditionResponse, Long> supplyAmount,
            Function<BasicRentalConditionResponse, Long> basicAmount,
            Function<HomeResponse.Lease, Long> homeAmount
    ) {
        Stream<Long> homeAmounts = homes.stream().flatMap(current -> current.homes().stream())
                .flatMap(home -> home.leases().stream()).map(homeAmount);
        List<Long> amounts = Stream.concat(types.stream().flatMap(type -> currentAmounts(type, supplyAmount, basicAmount)), homeAmounts)
                .filter(Objects::nonNull)
                .toList();
        if (amounts.isEmpty()) {
            return new AmountRange(null, null);
        }
        return new AmountRange(Collections.min(amounts), Collections.max(amounts));
    }

    private Stream<Long> currentAmounts(
            HousingTypeDetailResponse type,
            Function<CurrentSupplyConditionResponse, Long> supplyAmount,
            Function<BasicRentalConditionResponse, Long> basicAmount
    ) {
        if (type.currentSupplyConditions().isEmpty()) {
            return Stream.ofNullable(type.basicRentalCondition()).map(basicAmount);
        }
        return type.currentSupplyConditions().stream().map(supplyAmount);
    }

    private record AmountRange(Long min, Long max) {
    }

    private List<HousingTypeDetailResponse> toHousingTypes(
            List<HousingTypeDetailRow> rows,
            Map<Long, List<CurrentSupplyConditionResponse>> conditionsByHousingType
    ) {
        return rows.stream()
                .map(row -> toHousingType(row, conditionsByHousingType))
                .toList();
    }

    private HousingTypeDetailResponse toHousingType(
            HousingTypeDetailRow row,
            Map<Long, List<CurrentSupplyConditionResponse>> conditionsByHousingType
    ) {
        List<CurrentSupplyConditionResponse> conditions = conditionsByHousingType.getOrDefault(
                row.housingTypeId(),
                List.of()
        );
        return new HousingTypeDetailResponse(
                row.housingTypeId(),
                row.name(),
                row.exclusiveArea(),
                row.supplyArea(),
                row.floorPlanImageUrl(),
                null,
                row.isDuplex(),
                toLongExact(row.maintenanceFee()),
                row.totalHouseholdCount(),
                toBasicRentalCondition(row),
                conditions
        );
    }

    private BasicRentalConditionResponse toBasicRentalCondition(
            HousingTypeDetailRow row
    ) {
        if (row.rentalConditionCollectedAt() == null) {
            return null;
        }
        // PDF 보정이 공고 값으로 바꾼 조건은 출처가 공고문이고 날짜는 공고 게시일이다. 마이홈 링크는 마이홈 조건에만 둔다.
        boolean announcement = "ANNOUNCEMENT".equals(row.rentalConditionSource());
        return new BasicRentalConditionResponse(
                row.basicDeposit(), row.basicMonthlyRent(), announcement ? "ANNOUNCEMENT" : "MYHOME",
                announcement ? null : MyHomeRentalHouseUrl.fromSourceIdentifier(row.sourceHousingTypeIdentifier()),
                row.rentalConditionCollectedAt());
    }

    private List<CurrentAnnouncementResponse> toAnnouncements(
            List<CurrentAnnouncementRow> rows,
            Map<Long, List<String>> targetsByAnnouncement,
            Set<Long> unconfirmedAnnouncementIds,
            LocalDate today
    ) {
        return rows.stream()
                .map(row -> toAnnouncement(row, targetsByAnnouncement,
                        !unconfirmedAnnouncementIds.contains(row.announcementId()), today))
                .toList();
    }

    private CurrentAnnouncementResponse toAnnouncement(
            CurrentAnnouncementRow row,
            Map<Long, List<String>> targetsByAnnouncement,
            boolean supplyConfirmed,
            LocalDate today
    ) {
        return new CurrentAnnouncementResponse(
                row.announcementId(),
                row.title(),
                codeMapper.toPublicationType(row.publicationType()),
                row.applicationStatus(),
                targetsByAnnouncement.getOrDefault(row.announcementId(), List.of()),
                row.applicationStartAt(),
                row.applicationEndAt(),
                dDay(row, today),
                row.actualCompetitionRate(),
                supplyConfirmed
        );
    }

    private Integer dDay(CurrentAnnouncementRow row, LocalDate today) {
        return AnnouncementDDay.of(row.applicationStatus(), today,
                row.applicationStartAt(), row.confirmedApplicationEndDate());
    }

    private Long toLongExact(BigDecimal value) {
        if (value == null) {
            return null;
        }
        return value.longValueExact();
    }
}
