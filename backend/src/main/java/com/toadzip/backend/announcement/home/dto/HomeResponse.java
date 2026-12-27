package com.toadzip.backend.announcement.home.dto;

import com.toadzip.backend.announcement.home.domain.HomeLease;
import com.toadzip.backend.announcement.home.domain.RecruitedHome;
import com.toadzip.backend.announcement.supply.domain.AnnouncementSupplyTarget;
import com.toadzip.backend.announcement.supply.domain.SupplyRowTarget;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

/** 공고의 주택목록에 있는 집 한 채. 동이 없으면 buildingDong이 null이고, 목록이 적지 않은 값도 null이다. */
public record HomeResponse(
        long housingComplexId,
        String buildingDong,
        String unitNumber,
        String unitTypeName,
        BigDecimal exclusiveArea,
        Integer roomCount,
        String floorLabel,
        Boolean elevatorInstalled,
        String genderLimit,
        List<Lease> leases) {

    public HomeResponse {
        leases = List.copyOf(leases);
    }

    /** 이 집을 가리키는 이름. 집마다 따로 신청하는 공고는 공급행의 이름이 이것이다. */
    public String name() {
        return RecruitedHome.Unit.name(buildingDong, unitNumber);
    }

    public static HomeResponse from(RecruitedHome home) {
        RecruitedHome.Unit unit = home.getUnit();
        return new HomeResponse(home.getBuilding().getId(), unit.buildingDong().isEmpty() ? null : unit.buildingDong(),
                unit.unitNumber(), unit.typeName(), unit.exclusiveArea(), unit.roomCount(), unit.floorLabel(),
                unit.elevatorInstalled(), unit.genderLimit(),
                home.getLeases().stream().sorted(Comparator.comparingInt((HomeLease lease) -> lease.getCell().getDisplayOrder())
                        .thenComparing(lease -> lease.getCell().getId())).map(Lease::from).toList());
    }

    /**
     * 공급대상 하나의 금액(원). target은 공급대상 이름이고 대상을 나누지 않은 목록이면 null이다. max·min은 보증금을 최대로 올렸을 때,
     * noDepositMonthlyRent는 보증금 없이 낼 때의 금액이다.
     */
    public record Lease(long supplyTargetId, String target, Long deposit, Long monthlyRent, Long maxConvertedDeposit,
            Long minConvertedMonthlyRent, Long noDepositMonthlyRent) {

        private static Lease from(HomeLease lease) {
            SupplyRowTarget cell = lease.getCell();
            HomeLease.Amounts amounts = lease.getAmounts();
            String label = cell.getTarget().getLabel();
            return new Lease(cell.getId(), AnnouncementSupplyTarget.EVERYONE.equals(label) ? null : label,
                    won(amounts.rentalDeposit()), won(amounts.monthlyRent()), won(amounts.maxConvertedDeposit()),
                    won(amounts.minConvertedMonthlyRent()), won(amounts.noDepositMonthlyRent()));
        }

        private static Long won(BigDecimal amount) {
            return amount == null ? null : amount.longValueExact();
        }
    }
}
