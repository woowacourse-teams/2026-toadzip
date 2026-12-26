package com.toadzip.backend.announcement.home.dto;

import com.toadzip.backend.announcement.home.domain.RecruitedHome;
import com.toadzip.backend.housing.domain.BuildingType;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

/**
 * 주택목록 엑셀에서 읽은 값. 저장하지 않은 값이고, 관리자가 건물과 모집단위를 정해 저장을 요청한다. groups는 주택군 이름이고, 주택군 열이 없으면
 * 비어 있다(집마다 신청하는 공고). leaseColumns는 금액 열의 이름(`1순위`)이고, 금액이 한 벌이면 이름이 빈 글자다.
 */
public record HomeList(
        List<@Size(max = MAX_NAME_LENGTH, message = "255자 이하여야 합니다.") String> groups,
        List<@Size(max = MAX_NAME_LENGTH, message = "255자 이하여야 합니다.") String> leaseColumns,
        List<Building> buildings,
        @Size(max = MAX_HOMES, message = "2000채 이하여야 합니다.") List<Home> homes) {

    public static final int MAX_HOMES = 2_000;
    /** 주택군 이름은 공고 단지 이름이, 금액 열 이름은 공급대상이 된다. */
    public static final int MAX_NAME_LENGTH = 255;

    public HomeList {
        groups = List.copyOf(groups);
        leaseColumns = List.copyOf(leaseColumns);
        buildings = List.copyOf(buildings);
        homes = List.copyOf(homes);
    }

    /** 도로명주소 하나인 건물. address는 건물번호까지의 주소, name은 주소 뒤에 적힌 건물 이름이고 없으면 도로명과 건물번호다. */
    public record Building(String address, String name, BuildingType buildingType, Boolean hasElevator) {
    }

    /** group은 주택군 이름(없으면 null), building은 buildings의 순번이다. */
    public record Home(String group, int building, String buildingDong, String unitNumber, String unitTypeName,
            BigDecimal exclusiveArea, Integer roomCount, String floorLabel, Boolean elevatorInstalled, String genderLimit,
            List<Lease> leases) {

        public Home {
            leases = List.copyOf(leases);
        }

        /** 저장할 집. 저장할 수 없는 값이면 까닭을 담은 IllegalArgumentException을 던진다. */
        public RecruitedHome.Unit unit() {
            return new RecruitedHome.Unit(buildingDong, unitNumber, unitTypeName, exclusiveArea, roomCount, floorLabel,
                    elevatorInstalled, genderLimit);
        }
    }

    /** column은 leaseColumns의 순번이다. 금액을 하나도 적지 않은 열은 없다. */
    public record Lease(int column, BigDecimal rentalDeposit, BigDecimal monthlyRent, BigDecimal maxConvertedDeposit,
            BigDecimal minConvertedMonthlyRent, BigDecimal noDepositMonthlyRent) {
    }
}
