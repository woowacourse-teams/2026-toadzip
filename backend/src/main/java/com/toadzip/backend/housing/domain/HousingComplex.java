package com.toadzip.backend.housing.domain;

import static lombok.AccessLevel.PROTECTED;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDate;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(
        name = "housing_complexes",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_housing_complex_source_identifier",
                columnNames = "source_complex_identifier"
        )
)
@NoArgsConstructor(access = PROTECTED)
@jakarta.persistence.EntityListeners(org.springframework.data.jpa.domain.support.AuditingEntityListener.class)
public class HousingComplex {

    @org.springframework.data.annotation.CreatedDate
    @Column(updatable = false)
    @org.hibernate.annotations.ColumnDefault("CURRENT_TIMESTAMP")
    private java.time.Instant createdAt;

    @jakarta.persistence.Version
    @org.hibernate.annotations.ColumnDefault("0")
    private long version;

    @Column(nullable = false)
    @org.hibernate.annotations.ColumnDefault("false")
    private boolean adminModified;

    @Column(nullable = false)
    @org.hibernate.annotations.ColumnDefault("false")
    private boolean adminDeleted;

    @Column(nullable = false)
    @org.hibernate.annotations.ColumnDefault("false")
    private boolean sourceReviewRequired;

    private java.time.Instant adminUpdatedAt;

    public void moveToTrash(java.time.Instant now) {
        adminDeleted = true;
        adminUpdatedAt = now;
    }

    public void restore(java.time.Instant now) {
        adminDeleted = false;
        adminUpdatedAt = now;
    }


    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String sourceComplexIdentifier;

    @Column(nullable = false)
    private String supplyType;

    @Embedded
    private Address address;

    // 공고에서 확인하지 못한 전체 세대수는 0과 구분해 비워 둔다.
    private Integer totalHouseholdCount;

    @Column(nullable = false)
    private String provider;

    @Column(nullable = true)
    private LocalDate completionDate;

    @Column(nullable = true)
    private String heatingType;

    @Column(nullable = true)
    private String housingType;

    @Column(nullable = true)
    private String corridorType;

    @Column(nullable = true)
    private Boolean elevatorInstalled;

    // 입주 전 단지는 마이홈에도 주차대수가 없어 관리자가 비워 둘 수 있다. 비어 있으면 공개 화면에 미확인으로 보인다.
    private Integer parkingSpaceCount;

    private String imageUrl;

    private Integer recentOneYearMoveOutCount;

    @Embedded
    private RentalPriceRange rentalPriceRange;

    private HousingComplex(
            String name,
            String sourceComplexIdentifier,
            String supplyType,
            Address address,
            Integer totalHouseholdCount,
            String provider,
            LocalDate completionDate,
            String heatingType,
            String housingType,
            String corridorType,
            Boolean elevatorInstalled,
            Integer parkingSpaceCount,
            String imageUrl,
            Integer recentOneYearMoveOutCount
    ) {
        validateNotBlank(name, "단지명");
        validateNotBlank(sourceComplexIdentifier, "원천 단지 식별자");
        validateNotBlank(supplyType, "공급유형");
        validateRequired(address, "주소");
        validateNonNegativeIfPresent(totalHouseholdCount, "전체 세대수");
        validateNotBlank(provider, "공급기관");
        validateNotBlankIfPresent(heatingType, "난방유형");
        validateNotBlankIfPresent(housingType, "주택유형");
        validateNotBlankIfPresent(corridorType, "복도유형");
        validateNonNegativeIfPresent(parkingSpaceCount, "주차대수");
        validateNonNegativeIfPresent(recentOneYearMoveOutCount, "최근 1년 퇴거자 수");
        this.name = name;
        this.sourceComplexIdentifier = sourceComplexIdentifier;
        this.supplyType = supplyType;
        this.address = address;
        this.totalHouseholdCount = totalHouseholdCount;
        this.provider = provider;
        this.completionDate = completionDate;
        this.heatingType = heatingType;
        this.housingType = housingType;
        this.corridorType = corridorType;
        this.elevatorInstalled = elevatorInstalled;
        this.parkingSpaceCount = parkingSpaceCount;
        this.imageUrl = imageUrl;
        this.recentOneYearMoveOutCount = recentOneYearMoveOutCount;
    }

    public static HousingComplex create(
            String name,
            String sourceComplexIdentifier,
            String supplyType,
            Address address,
            Integer totalHouseholdCount,
            String provider,
            LocalDate completionDate,
            String heatingType,
            String housingType,
            String corridorType,
            Boolean elevatorInstalled,
            Integer parkingSpaceCount,
            String imageUrl,
            Integer recentOneYearMoveOutCount
    ) {
        return new HousingComplex(
                name,
                sourceComplexIdentifier,
                supplyType,
                address,
                totalHouseholdCount,
                provider,
                completionDate,
                heatingType,
                housingType,
                corridorType,
                elevatorInstalled,
                parkingSpaceCount,
                imageUrl,
                recentOneYearMoveOutCount
        );
    }

    public static HousingComplex createFromMyHome(
            String name,
            String sourceComplexIdentifier,
            String supplyType,
            Address address,
            Integer totalHouseholdCount,
            String provider,
            LocalDate completionDate,
            String heatingType,
            String housingType,
            String corridorType,
            Boolean elevatorInstalled,
            int parkingSpaceCount
    ) {
        return new HousingComplex(
                name,
                sourceComplexIdentifier,
                supplyType,
                address,
                totalHouseholdCount,
                provider,
                completionDate,
                heatingType,
                housingType,
                corridorType,
                elevatorInstalled,
                parkingSpaceCount,
                null,
                null
        );
    }

    public boolean updateFromMyHome(
            String name,
            String supplyType,
            Address address,
            Integer totalHouseholdCount,
            String provider,
            LocalDate completionDate,
            String heatingType,
            String housingType,
            String corridorType,
            Boolean elevatorInstalled,
            int parkingSpaceCount
    ) {
        HousingComplex incoming = createFromMyHome(
                name,
                sourceComplexIdentifier,
                supplyType,
                address,
                totalHouseholdCount,
                provider,
                completionDate,
                heatingType,
                housingType,
                corridorType,
                elevatorInstalled,
                parkingSpaceCount
        );
        if (adminModified || adminDeleted) {
            if (adminModified && !hasSameMyHomeValues(incoming)) {
                sourceReviewRequired = true;
            }
            return false;
        }
        if (hasSameMyHomeValues(incoming)) {
            return false;
        }
        applyMyHomeValues(incoming);
        return true;
    }

    /**
     * 관리자가 먼저 등록한 단지에 마이홈 단지가 연결되면, 관리자가 비워 둔 값만 마이홈 값으로 채운다.
     * 단지명·주소·세대수처럼 관리자가 정한 값은 유지한다.
     */
    /** 관리자가 직접 등록한 단지의 원천 식별자 접두어. 마이홈 원천이 없는 입주 전 단지가 여기에 해당한다. */
    public static final String ADMIN_SOURCE_PREFIX = "ADMIN_ENTRY-HOUSING-COMPLEX-";

    public boolean isAdminRegistered() {
        return sourceComplexIdentifier.startsWith(ADMIN_SOURCE_PREFIX);
    }

    /**
     * 공고문 보정이 확인한 공고의 단지명으로 이름을 바꿀 수 있는지. 관리자가 직접 고치거나 등록한 단지의 이름은 관리자가 정한 이름이라
     * 덮지 않는다(사용자 결정: 관리자가 고친 값은 공고 값으로 덮지 않는다).
     */
    public boolean acceptsAnnouncementName() {
        return !adminModified && !adminDeleted && !isAdminRegistered();
    }

    /** 공고의 단지명으로 바꾼다. 관리자 수정으로 표시하지 않는다. 바뀌었으면 true다. */
    public boolean renameFromAnnouncement(String announcedName) {
        validateNotBlank(announcedName, "단지명");
        if (!acceptsAnnouncementName()) {
            throw new IllegalStateException("관리자가 정한 단지명은 공고 단지명으로 바꾸지 않는다.");
        }
        String stripped = announcedName.strip();
        if (name.equals(stripped)) {
            return false;
        }
        name = stripped;
        return true;
    }

    public boolean fillBlanksFromMyHome(LocalDate completionDate, String heatingType, String housingType,
            String corridorType, Boolean elevatorInstalled, Integer parkingSpaceCount) {
        boolean changed = false;
        if (this.completionDate == null && completionDate != null) { this.completionDate = completionDate; changed = true; }
        if (this.heatingType == null && heatingType != null) { this.heatingType = heatingType; changed = true; }
        if (this.housingType == null && housingType != null) { this.housingType = housingType; changed = true; }
        if (this.corridorType == null && corridorType != null) { this.corridorType = corridorType; changed = true; }
        if (this.elevatorInstalled == null && elevatorInstalled != null) { this.elevatorInstalled = elevatorInstalled; changed = true; }
        if (this.parkingSpaceCount == null && parkingSpaceCount != null) {
            validateNonNegative(parkingSpaceCount, "주차대수");
            this.parkingSpaceCount = parkingSpaceCount; changed = true;
        }
        return changed;
    }

    public void reviseByAdmin(HousingComplex incoming, java.time.Instant now) {
        if (adminDeleted) {
            throw new IllegalArgumentException("휴지통에서 복구한 뒤 수정해 주세요.");
        }
        applyMyHomeValues(incoming);
        imageUrl = incoming.imageUrl;
        recentOneYearMoveOutCount = incoming.recentOneYearMoveOutCount;
        adminModified = true;
        sourceReviewRequired = false;
        adminUpdatedAt = now;
    }

    public void adoptVerifiedMerge(Integer householdCount, String imageUrl, Integer moveOutCount) {
        validateNonNegativeIfPresent(householdCount, "확인된 전체 세대수");
        validateNonNegativeIfPresent(moveOutCount, "최근 1년 퇴거자 수");
        totalHouseholdCount = householdCount;
        this.imageUrl = imageUrl;
        recentOneYearMoveOutCount = moveOutCount;
    }

    public void noteHousingTypeRevisionByAdmin(java.time.Instant now) {
        if (adminDeleted) {
            throw new IllegalArgumentException("휴지통에서 복구한 뒤 수정해 주세요.");
        }
        adminUpdatedAt = now;
    }

    public boolean updateRentalPriceRange(RentalPriceRange incoming) {
        if (java.util.Objects.equals(rentalPriceRange, incoming)) {
            return false;
        }
        rentalPriceRange = incoming;
        return true;
    }

    private boolean hasSameMyHomeValues(HousingComplex incoming) {
        return name.equals(incoming.name)
                && supplyType.equals(incoming.supplyType)
                && address.hasSameValues(incoming.address)
                && java.util.Objects.equals(totalHouseholdCount, incoming.totalHouseholdCount)
                && provider.equals(incoming.provider)
                && java.util.Objects.equals(completionDate, incoming.completionDate)
                && java.util.Objects.equals(heatingType, incoming.heatingType)
                && java.util.Objects.equals(housingType, incoming.housingType)
                && java.util.Objects.equals(corridorType, incoming.corridorType)
                && java.util.Objects.equals(elevatorInstalled, incoming.elevatorInstalled)
                && java.util.Objects.equals(parkingSpaceCount, incoming.parkingSpaceCount);
    }

    private void applyMyHomeValues(HousingComplex incoming) {
        name = incoming.name;
        supplyType = incoming.supplyType;
        address = incoming.address;
        totalHouseholdCount = incoming.totalHouseholdCount;
        provider = incoming.provider;
        completionDate = incoming.completionDate;
        heatingType = incoming.heatingType;
        housingType = incoming.housingType;
        corridorType = incoming.corridorType;
        elevatorInstalled = incoming.elevatorInstalled;
        parkingSpaceCount = incoming.parkingSpaceCount;
    }

    private void validateNotBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + "은 필수다.");
        }
    }

    private void validateRequired(Object value, String fieldName) {
        if (value == null) {
            throw new IllegalArgumentException(fieldName + "은 필수다.");
        }
    }

    private void validateNotBlankIfPresent(String value, String fieldName) {
        if (value != null && value.isBlank()) {
            throw new IllegalArgumentException(fieldName + "은 비어 있을 수 없다.");
        }
    }

    private void validateNonNegative(int value, String fieldName) {
        if (value < 0) {
            throw new IllegalArgumentException(fieldName + "은 음수일 수 없다.");
        }
    }

    private void validateNonNegativeIfPresent(Integer value, String fieldName) {
        if (value != null && value < 0) {
            throw new IllegalArgumentException(fieldName + "은 음수일 수 없다.");
        }
    }
}
