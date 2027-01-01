package com.toadzip.backend.housing.domain;

import static lombok.AccessLevel.PROTECTED;

import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import com.toadzip.backend.datachange.exception.AdminDataTrashedException;
import com.toadzip.backend.housing.persistence.AgencyCodeConverter;
import com.toadzip.backend.housing.persistence.RentalTypeConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.ColumnDefault;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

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
@EntityListeners(AuditingEntityListener.class)
public class HousingComplex {

    @CreatedDate
    @Column(updatable = false)
    @ColumnDefault("CURRENT_TIMESTAMP")
    private Instant createdAt;

    @Version
    @ColumnDefault("0")
    private long version;

    @Column(nullable = false)
    @ColumnDefault("false")
    private boolean adminModified;

    @Column(nullable = false)
    @ColumnDefault("false")
    private boolean adminDeleted;

    private Instant adminUpdatedAt;

    public void moveToTrash(Instant now) {
        adminDeleted = true;
        adminUpdatedAt = now;
    }

    public void restore(Instant now) {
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

    @Convert(converter = RentalTypeConverter.class)
    @Column(nullable = false)
    private RentalType supplyType;

    @Embedded
    private Address address;

    // 공고에서 확인하지 못한 전체 세대수는 0과 구분해 비워 둔다.
    private Integer totalHouseholdCount;

    @Convert(converter = AgencyCodeConverter.class)
    @Column(nullable = false)
    private AgencyCode provider;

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
            RentalType supplyType,
            Address address,
            Integer totalHouseholdCount,
            AgencyCode provider,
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
        validateRequired(supplyType, "공급유형");
        validateRequired(address, "주소");
        validateNonNegativeIfPresent(totalHouseholdCount, "전체 세대수");
        validateRequired(provider, "공급기관");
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
            RentalType supplyType,
            Address address,
            Integer totalHouseholdCount,
            AgencyCode provider,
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

    /** 관리자가 직접 등록한 단지의 원천 식별자 접두어. 마이홈 원천이 없는 입주 전 단지가 여기에 해당한다. */
    public static final String ADMIN_SOURCE_PREFIX = "ADMIN_ENTRY-HOUSING-COMPLEX-";

    /**
     * 자동 공개가 공고문으로 등록한 단지의 원천 식별자 접두어. 관리자가 정한 이름이 아니므로 관리자 등록 단지와 달리 기관이 알려 준
     * 단지명으로 이름을 바꿀 수 있다({@link #acceptsAnnouncementName}).
     */
    public static final String ANNOUNCEMENT_SOURCE_PREFIX = "ANNOUNCEMENT-HOUSING-COMPLEX-";

    private boolean isAdminRegistered() {
        return sourceComplexIdentifier.startsWith(ADMIN_SOURCE_PREFIX);
    }

    /**
     * 공고문 보정이 확인한 공고의 단지명으로 이름을 바꿀 수 있는지. 관리자가 직접 고치거나 등록한 단지의 이름은 관리자가 정한 이름이라
     * 덮지 않는다(사용자 결정: 관리자가 고친 값은 공고 값으로 덮지 않는다).
     */
    public boolean acceptsAnnouncementName() {
        return !adminModified && !adminDeleted && !isAdminRegistered();
    }

    /** 공고의 단지명으로 바꾼다. 관리자 수정으로 표시하지 않는다. 바뀌었으면 true다. 휴지통 단지와 관리자가 이름을 정한 단지는 거절한다. */
    public boolean renameFromAnnouncement(String announcedName) {
        validateNotBlank(announcedName, "단지명");
        requireOutOfTrash();
        if (!acceptsAnnouncementName()) {
            throw new AdminDataConflictException("관리자가 정한 단지명은 공고 단지명으로 바꾸지 않습니다.");
        }
        String stripped = announcedName.strip();
        if (name.equals(stripped)) {
            return false;
        }
        name = stripped;
        return true;
    }

    public void reviseByAdmin(HousingComplex incoming, Instant now) {
        requireOutOfTrash();
        applyValues(incoming);
        imageUrl = incoming.imageUrl;
        recentOneYearMoveOutCount = incoming.recentOneYearMoveOutCount;
        adminModified = true;
        adminUpdatedAt = now;
    }

    public void noteHousingTypeRevisionByAdmin(Instant now) {
        requireOutOfTrash();
        adminUpdatedAt = now;
    }

    /**
     * 휴지통 단지면 거절한다. 관리자가 단지나 그 주택형을 바꾸는 메서드가 먼저 부르고, 단지를 공고·비교 원천의 연결 대상으로 쓰는 흐름도
     * 연결 전에 부른다.
     */
    public void requireOutOfTrash() {
        if (adminDeleted) {
            throw new AdminDataTrashedException("휴지통의 단지입니다. 복구한 뒤 다시 시도해 주세요.");
        }
    }

    private void applyValues(HousingComplex incoming) {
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
            throw new AdminDataInvalidException(fieldName + "은 비어 있을 수 없다.");
        }
    }

    private void validateNonNegativeIfPresent(Integer value, String fieldName) {
        if (value != null && value < 0) {
            throw new IllegalArgumentException(fieldName + "은 음수일 수 없다.");
        }
    }
}
