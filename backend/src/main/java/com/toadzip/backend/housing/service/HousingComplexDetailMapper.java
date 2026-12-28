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
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.dto.response.CurrentAnnouncementHomesResponse;
import com.toadzip.backend.housing.dto.response.CurrentAnnouncementResponse;
import com.toadzip.backend.housing.dto.response.CurrentSupplyConditionResponse;
import com.toadzip.backend.housing.dto.response.HousingComplexAddressResponse;
import com.toadzip.backend.housing.dto.response.HousingComplexDetailResponse;
import com.toadzip.backend.housing.dto.response.HousingTypeDetailResponse;
import com.toadzip.backend.housing.maintenance.domain.MaintenanceFee;
import com.toadzip.backend.housing.maintenance.dto.response.ComplexMaintenanceResponse;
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
            Optional<MaintenanceFee> maintenanceFee,
            LocalDate today
    ) {
        Map<Long, List<CurrentSupplyConditionResponse>> conditionsByHousingType = groupSupplyConditions(
                supplyConditions
        );
        Map<Long, List<String>> targetsByAnnouncement = groupAnnouncementTargets(announcementTargets);
        List<HousingTypeDetailResponse> types = toHousingTypes(housingTypes, conditionsByHousingType,
                maintenanceFee);
        List<CurrentAmount> amounts = currentAmounts(types, homes, isJeonse(complex));
        AmountRange deposit = amountRange(amounts, CurrentAmount::deposit);
        AmountRange monthlyRent = amountRange(amounts, CurrentAmount::monthlyRent);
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
                homes,
                maintenanceFee.map(ComplexMaintenanceResponse::of).orElse(null)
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
     * 단지의 지금 금액. 현재 공급조건이나 지금 모집하는 집이 하나라도 있는 단지는 그 조건과 집의 금액만, 없는 단지는 주택형의 기본 임대조건이다.
     * 목록·지도의 금액 범위와 금액 필터({@code HousingTypePriceSql})와 같은 기준이다.
     */
    private List<CurrentAmount> currentAmounts(List<HousingTypeDetailResponse> types,
            List<CurrentAnnouncementHomesResponse> homes, boolean jeonse) {
        Stream<CurrentAmount> homeAmounts = homes.stream().flatMap(current -> current.homes().stream())
                .flatMap(home -> home.leases().stream())
                .map(lease -> new CurrentAmount(lease.deposit(), lease.monthlyRent()));
        List<CurrentAmount> supplied = Stream.concat(homeAmounts, types.stream()
                .flatMap(type -> type.currentSupplyConditions().stream())
                .map(condition -> suppliedAmount(condition, jeonse))).toList();
        if (!supplied.isEmpty() || !homes.isEmpty()) {
            return supplied;
        }
        return types.stream()
                .map(HousingTypeDetailResponse::basicRentalCondition)
                .filter(Objects::nonNull)
                .map(condition -> new CurrentAmount(condition.deposit(), condition.monthlyRent()))
                .toList();
    }

    /** 장기전세 공고는 월 임대료를 적지 않는다. 모르는 것이 아니라 내지 않는 것이라 0원으로 읽는다. */
    private CurrentAmount suppliedAmount(CurrentSupplyConditionResponse condition, boolean jeonse) {
        if (jeonse && condition.monthlyRent() == null) {
            return new CurrentAmount(condition.deposit(), 0L);
        }
        return new CurrentAmount(condition.deposit(), condition.monthlyRent());
    }

    private boolean isJeonse(ComplexDetailRow complex) {
        return complex.rentalType() != null
                && RentalType.fromStoredValue(complex.rentalType()) == RentalType.LONG_TERM_JEONSE;
    }

    private AmountRange amountRange(List<CurrentAmount> current, Function<CurrentAmount, Long> amount) {
        List<Long> amounts = current.stream()
                .filter(CurrentAmount::known)
                .map(amount)
                .filter(Objects::nonNull)
                .toList();
        if (amounts.isEmpty()) {
            return new AmountRange(null, null);
        }
        return new AmountRange(Collections.min(amounts), Collections.max(amounts));
    }

    private record CurrentAmount(Long deposit, Long monthlyRent) {

        /** 원천은 금액을 모를 때 보증금과 월 임대료를 모두 0으로 준다. */
        boolean known() {
            return isPositive(deposit) || isPositive(monthlyRent);
        }
    }

    private static boolean isPositive(Long amount) {
        return amount != null && amount > 0;
    }

    private record AmountRange(Long min, Long max) {
    }

    private List<HousingTypeDetailResponse> toHousingTypes(
            List<HousingTypeDetailRow> rows,
            Map<Long, List<CurrentSupplyConditionResponse>> conditionsByHousingType,
            Optional<MaintenanceFee> maintenanceFee
    ) {
        return rows.stream()
                .map(row -> toHousingType(row, conditionsByHousingType, maintenanceFee))
                .toList();
    }

    private HousingTypeDetailResponse toHousingType(
            HousingTypeDetailRow row,
            Map<Long, List<CurrentSupplyConditionResponse>> conditionsByHousingType,
            Optional<MaintenanceFee> maintenanceFee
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
                maintenanceFee.map(fee -> fee.commonFeeOf(row.exclusiveArea())).orElse(null),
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
