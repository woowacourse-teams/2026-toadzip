package com.toadzip.backend.announcement.home.domain;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.supply.domain.SupplyRow;
import com.toadzip.backend.housing.domain.HousingComplex;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * 모집 주택. 공고의 주택목록에 있는 집 한 채이고 다음 공고에서 다시 쓰지 않는다. 모집단위(공급행)에 속하며, 주택군 하나로 모집하면 모집단위
 * 하나에 여러 채가 든다. 면적과 금액은 이 집의 것이라 모집단위는 주택형에 잇지 않고 칸에 임대조건을 두지 않는다.
 */
@Getter
@Entity
@Table(name = "recruited_homes", uniqueConstraints = @UniqueConstraint(name = "uk_recruited_homes_home",
        columnNames = {"announcement_id", "housing_complex_id", "building_dong", "unit_number"}))
@NoArgsConstructor(access = PROTECTED)
public class RecruitedHome {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "announcement_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Announcement announcement;

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "supply_row_id", nullable = false)
    private SupplyRow supplyRow;

    /** 집이 있는 매입 건물. */
    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "housing_complex_id", nullable = false)
    private HousingComplex building;

    @Embedded
    private Unit unit;

    /** 주택군으로 묶어 신청받는 집인지. 아니면 신청자가 이 집에 따로 신청한다. */
    @Column(nullable = false)
    private boolean grouped;

    @ElementCollection
    @OnDelete(action = OnDeleteAction.CASCADE)
    @CollectionTable(name = "recruited_home_leases", joinColumns = @JoinColumn(name = "recruited_home_id"))
    private List<HomeLease> leases = new ArrayList<>();

    @Column(nullable = false)
    private int displayOrder;

    private RecruitedHome(SupplyRow supplyRow, HousingComplex building, Unit unit, boolean grouped, List<HomeLease> leases,
            int displayOrder) {
        this.announcement = supplyRow.getAnnouncement();
        this.supplyRow = supplyRow;
        this.building = building;
        this.unit = unit;
        this.grouped = grouped;
        this.leases.addAll(leases);
        this.displayOrder = displayOrder;
    }

    public static RecruitedHome create(SupplyRow supplyRow, HousingComplex building, Unit unit, boolean grouped,
            List<HomeLease> leases, int displayOrder) {
        if (supplyRow == null || building == null || unit == null) {
            throw new IllegalArgumentException("모집 주택은 모집단위와 건물, 호가 필요하다.");
        }
        if (supplyRow.getHousingType() != null) {
            throw new IllegalArgumentException("모집 주택이 있는 모집단위는 주택형에 잇지 않는다.");
        }
        Set<Long> cells = new HashSet<>();
        for (HomeLease lease : leases) {
            if (!lease.getCell().getSupplyRow().getId().equals(supplyRow.getId())) {
                throw new IllegalArgumentException("집의 금액은 그 집이 속한 모집단위의 공급대상이어야 한다.");
            }
            if (!cells.add(lease.getCell().getId())) {
                throw new IllegalArgumentException("한 집에서 공급대상 하나의 금액은 하나다.");
            }
        }
        return new RecruitedHome(supplyRow, building, unit, grouped, leases, displayOrder);
    }

    /**
     * 주택목록이 적은 집 한 채. 동이 없는 건물은 동이 빈 글자다. 공급형(`1형`)과 층(`3층`), 성별(`여성전용`)은 목록의 표기 그대로 두고, 적지
     * 않은 값은 null이다.
     */
    @Embeddable
    public record Unit(
            @Column(name = "building_dong", nullable = false, length = 50) String buildingDong,
            @Column(name = "unit_number", nullable = false, length = 50) String unitNumber,
            @Column(name = "unit_type_name", length = 100) String typeName,
            @Column(name = "exclusive_area", precision = 10, scale = 4) BigDecimal exclusiveArea,
            @Column(name = "room_count") Integer roomCount,
            @Column(name = "floor_label", length = 50) String floorLabel,
            @Column(name = "elevator_installed") Boolean elevatorInstalled,
            @Column(name = "gender_limit", length = 50) String genderLimit) {

        private static final BigDecimal AREA_LIMIT = new BigDecimal(1_000_000);

        public Unit {
            buildingDong = buildingDong == null ? "" : buildingDong.strip();
            if (unitNumber == null || unitNumber.isBlank()) {
                throw new IllegalArgumentException("호가 없는 집은 저장할 수 없다.");
            }
            unitNumber = unitNumber.strip();
            requireLength("동은", buildingDong, 50);
            requireLength("호는", unitNumber, 50);
            requireLength("공급형은", typeName, 100);
            requireLength("층은", floorLabel, 50);
            requireLength("성별은", genderLimit, 50);
            if (exclusiveArea != null && (exclusiveArea.signum() <= 0 || exclusiveArea.compareTo(AREA_LIMIT) >= 0)) {
                throw new IllegalArgumentException("전용면적은 0보다 크고 1,000,000㎡보다 작아야 한다.");
            }
            if (roomCount != null && roomCount < 0) {
                throw new IllegalArgumentException("방 수는 음수일 수 없다.");
            }
        }

        /** 집 이름. 동이 있는 건물만 동을 앞에 붙인다. */
        public static String name(String buildingDong, String unitNumber) {
            return buildingDong == null || buildingDong.isEmpty() ? unitNumber + "호" : buildingDong + "동 " + unitNumber + "호";
        }

        private static void requireLength(String name, String value, int limit) {
            if (value != null && value.length() > limit) {
                throw new IllegalArgumentException(name + " " + limit + "자 이하여야 한다.");
            }
        }
    }
}
