package com.toadzip.backend.housing.domain;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

import com.toadzip.backend.datachange.exception.AdminDataTrashedException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Embedded;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.SQLRestriction;

@Getter
@Entity
@Table(
        name = "housing_types",
        indexes = @Index(name = "idx_housing_types_housing_complex_id", columnList = "housing_complex_id"),
        uniqueConstraints = @UniqueConstraint(
                name = "uk_housing_type_source_identifier",
                columnNames = "source_housing_type_identifier"
        )
)
@NoArgsConstructor(access = PROTECTED)
// 휴지통 주택형은 기본 조회에서 빠진다. 원천 동기화와 관리자 상세만 HousingTypeRepository의 포함 조회를 쓴다.
@SQLRestriction("admin_deleted = false")
public class HousingType {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "housing_complex_id", nullable = false)
    private HousingComplex housingComplex;

    @Column(length = 500)
    private String sourceHousingTypeIdentifier;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, precision = 10, scale = 4)
    private BigDecimal exclusiveArea;

    @Column(precision = 10, scale = 4)
    private BigDecimal supplyArea;

    @Column(nullable = true)
    private Integer totalHouseholdCount;

    @Column(nullable = true)
    private String floorPlanUrl;

    @Column(nullable = true)
    private Boolean duplex;

    @Column(nullable = true)
    private BigDecimal maintenanceFee;

    @Column(nullable = false)
    @ColumnDefault("false")
    private boolean adminModified;

    @Column(nullable = false)
    @ColumnDefault("false")
    private boolean adminDeleted;

    /** 관리자가 직접 바꾼 이름. 공고가 덮지 않는다. */
    @Column(nullable = false)
    @ColumnDefault("false")
    private boolean nameAdminModified;

    /** 관리자가 직접 바꾼 세대수. 공고가 덮지 않는다. */
    @Column(nullable = false)
    @ColumnDefault("false")
    private boolean householdCountAdminModified;

    /** 마지막으로 값을 반영한 공고의 게시 시각. 이보다 이른 공고는 값을 되돌리지 않는다. */
    private Instant announcementObservedAt;

    @Embedded
    private BasicRentalCondition basicRentalCondition;

    /** 기본 임대조건을 채운 곳. 마이홈 단지 정제면 MYHOME, PDF 보정이 공고 값으로 바꿨으면 ANNOUNCEMENT다. */
    @Column(length = 20)
    private String rentalConditionSource;

    private HousingType(
            HousingComplex housingComplex,
            String name,
            BigDecimal exclusiveArea,
            BigDecimal supplyArea,
            int totalHouseholdCount,
            String floorPlanUrl,
            boolean duplex,
            BigDecimal maintenanceFee
    ) {
        this(housingComplex, null, name, exclusiveArea, supplyArea);
        validateNonNegative(totalHouseholdCount, "전체 세대수");
        validateNotBlank(floorPlanUrl, "평면도");
        validateNonNegativeIfPresent(maintenanceFee, "관리비");
        this.totalHouseholdCount = totalHouseholdCount;
        this.floorPlanUrl = floorPlanUrl;
        this.duplex = duplex;
        this.maintenanceFee = maintenanceFee;
    }

    private HousingType(
            HousingComplex housingComplex,
            String sourceHousingTypeIdentifier,
            String name,
            BigDecimal exclusiveArea,
            BigDecimal supplyArea
    ) {
        validateRequired(housingComplex, "소속 단지");
        validateNotBlank(name, "주택형명");
        validateRequiredAmount(exclusiveArea, "전용면적");
        validateNonNegativeIfPresent(supplyArea, "공급면적");
        this.housingComplex = housingComplex;
        this.sourceHousingTypeIdentifier = sourceHousingTypeIdentifier;
        this.name = name;
        this.exclusiveArea = area(exclusiveArea);
        this.supplyArea = area(supplyArea);
    }

    /** 원천 식별자 없는 주택형. 운영 코드는 쓰지 않고 테스트 준비 데이터만 만든다. */
    static HousingType create(
            HousingComplex housingComplex,
            String name,
            BigDecimal exclusiveArea,
            BigDecimal supplyArea,
            int totalHouseholdCount,
            String floorPlanUrl,
            boolean duplex,
            BigDecimal maintenanceFee
    ) {
        return new HousingType(
                housingComplex,
                name,
                exclusiveArea,
                supplyArea,
                totalHouseholdCount,
                floorPlanUrl,
                duplex,
                maintenanceFee
        );
    }

    private static HousingType createWithSource(
            HousingComplex housingComplex,
            String sourceHousingTypeIdentifier,
            String name,
            BigDecimal exclusiveArea,
            BigDecimal supplyArea
    ) {
        validateNotBlankStatic(sourceHousingTypeIdentifier, "원천 주택형 식별자");
        housingComplex.requireOutOfTrash();
        return new HousingType(
                housingComplex,
                sourceHousingTypeIdentifier,
                name,
                exclusiveArea,
                supplyArea
        );
    }

    /**
     * 관리자가 단지 상세에서 직접 만든 주택형. 수집 원천이 없으므로 원천 식별자를 새로 만들고, 입력한 이름과 세대수는
     * 관리자 수정으로 보호해 공고가 덮지 않게 한다. 이름 불변식을 지키도록 {@link ComplexHousingTypes#createByAdmin}으로만 만든다.
     */
    static HousingType createByAdmin(
            HousingComplex housingComplex,
            String sourceHousingTypeIdentifier,
            String name,
            BigDecimal exclusiveArea,
            BigDecimal supplyArea,
            Integer householdCount
    ) {
        var type = createWithSource(housingComplex, sourceHousingTypeIdentifier, name, exclusiveArea, supplyArea);
        type.reviseByAdmin(name, exclusiveArea, householdCount);
        type.nameAdminModified = true;
        type.householdCountAdminModified = householdCount != null;
        return type;
    }

    /**
     * 관리자가 PDF 보정에서 공고문 값으로 만든 주택형. 공고 값이라 보호하지 않아 다음 공고가 이름·공급면적·세대수를 갱신한다. 이름
     * 불변식을 지키도록 {@link ComplexHousingTypes#createFromAnnouncement}로만 만든다.
     */
    static HousingType createFromAnnouncement(
            HousingComplex housingComplex,
            String sourceHousingTypeIdentifier,
            String name,
            BigDecimal exclusiveArea,
            BigDecimal supplyArea,
            Integer householdCount
    ) {
        var type = createWithSource(housingComplex, sourceHousingTypeIdentifier, name, exclusiveArea, supplyArea);
        if (householdCount != null) {
            type.validateNonNegative(householdCount, "전체 세대수");
        }
        type.totalHouseholdCount = householdCount;
        return type;
    }

    /** 관리자가 단지 상세나 PDF 보정에서 직접 만든 주택형의 원천 식별자 접두어 */
    public static final String ADMIN_SOURCE_PREFIX = "ADMIN_ENTRY-HOUSING-TYPE-";

    public boolean isAdminCreated() {
        return sourceHousingTypeIdentifier.startsWith(ADMIN_SOURCE_PREFIX);
    }

    /** 원천이 알려 준 주택형 세대수로 채운다. 관리자가 고친 주택형은 덮지 않는다. 바뀌었으면 true다. */
    public boolean enrichHouseholdCount(int totalHouseholdCount) {
        validateNonNegative(totalHouseholdCount, "주택형 세대수");
        if (adminModified) {
            return false;
        }
        if (Objects.equals(this.totalHouseholdCount, totalHouseholdCount)) {
            return false;
        }
        this.totalHouseholdCount = totalHouseholdCount;
        return true;
    }

    /**
     * 면적은 DB 열과 같은 소수 넷째 자리로 맞춘다. 새로 만든 주택형의 메모리 값(16.37)과 다시 읽은 값(16.3700)이 달라
     * 같은 주택형인데도 관리자 후보의 지문(token)이 달라지는 일을 막는다.
     */
    private static BigDecimal area(BigDecimal value) {
        return value == null ? null : value.setScale(4, RoundingMode.HALF_UP);
    }

    /** 복구한 뒤에도 LH 세대수 보강이 관리자 판단을 되돌리지 않도록 관리자 수정으로 함께 표시한다. */
    public void moveToTrash() {
        adminDeleted = true;
        adminModified = true;
    }

    /** 이름 불변식을 지키도록 {@link ComplexHousingTypes#restore}로만 복구한다. */
    void restore() {
        adminDeleted = false;
    }

    /** 전용면적을 exclusiveArea로 고치면 면적이 바뀌는지. 소수 자릿수만 다른 값(16.37과 16.3700)은 같은 면적이다. */
    public boolean changesExclusiveArea(BigDecimal exclusiveArea) {
        return this.exclusiveArea == null || this.exclusiveArea.compareTo(exclusiveArea) != 0;
    }

    /** 이름 불변식을 지키도록 관리자 수정은 {@link ComplexHousingTypes#revise}로만 한다. */
    void reviseByAdmin(String name, BigDecimal exclusiveArea, Integer householdCount) {
        requireOutOfTrash();
        validateNotBlank(name, "주택형명");
        validateRequiredAmount(exclusiveArea, "전용면적");
        if (householdCount != null) {
            validateNonNegative(householdCount, "전체 세대수");
        }
        // 공고가 쓰는 필드는 관리자가 실제로 바꾼 것만 보호한다. 다른 필드를 고쳤다고 공고 갱신이 멈추지 않게 한다.
        if (!this.name.equals(name)) { nameAdminModified = true; }
        if (!Objects.equals(this.totalHouseholdCount, householdCount)) { householdCountAdminModified = true; }
        this.name = name;
        this.exclusiveArea = area(exclusiveArea);
        this.totalHouseholdCount = householdCount;
        this.adminModified = true;
    }

    /** 공고가 주택형에 쓰는 값. 공고에 없는 값은 null이다. 기본 보증금·월 임대료는 PDF 보정이 고른 공급대상의 금액이다. */
    public record AnnouncementValues(String name, BigDecimal supplyArea, Integer householdCount, Long basicDeposit,
            Long basicMonthlyRent) {
        public AnnouncementValues(String name, BigDecimal supplyArea, Integer householdCount) {
            this(name, supplyArea, householdCount, null, null);
        }
    }

    public AnnouncementValues announcementValues() {
        return new AnnouncementValues(name, supplyArea, totalHouseholdCount,
                basicRentalCondition == null ? null : basicRentalCondition.deposit(),
                basicRentalCondition == null ? null : basicRentalCondition.monthlyRent());
    }

    /**
     * 게시 시각 postedAt인 공고 값을 반영한 뒤의 값. 공고에 없는 값과 관리자가 직접 바꾼 이름·세대수는 지금 값을 둔다.
     * 공급면적과 기본 임대조건은 관리자가 고치는 값이 아니라 보호하지 않는다(PDF 보정 검토 화면에서 관리자가 고른다).
     * 마지막으로 반영한 공고보다 이른 공고면 지금 값 그대로다.
     */
    public AnnouncementValues afterAnnouncement(AnnouncementValues incoming, Instant postedAt) {
        requireComplexOutOfTrash();
        var current = announcementValues();
        if (announcementObservedAt != null && postedAt.isBefore(announcementObservedAt)) {
            return current;
        }
        String nextName = current.name();
        if (!nameAdminModified && incoming.name() != null && !incoming.name().isBlank()) { nextName = incoming.name().strip(); }
        BigDecimal nextSupplyArea = current.supplyArea();
        if (incoming.supplyArea() != null) { nextSupplyArea = area(incoming.supplyArea()); }
        Integer nextCount = current.householdCount();
        if (!householdCountAdminModified && incoming.householdCount() != null) { nextCount = incoming.householdCount(); }
        Long nextDeposit = incoming.basicDeposit() != null ? incoming.basicDeposit() : current.basicDeposit();
        Long nextRent = incoming.basicMonthlyRent() != null ? incoming.basicMonthlyRent() : current.basicMonthlyRent();
        return new AnnouncementValues(nextName, nextSupplyArea, nextCount, nextDeposit, nextRent);
    }

    /** 공고 값을 반영하고 반영한 공고 게시 시각을 남긴다. 값이 바뀌었으면 true다. */
    public boolean observeAnnouncement(AnnouncementValues incoming, Instant postedAt) {
        validateNonNegativeIfPresent(incoming.supplyArea(), "공급면적");
        if (incoming.householdCount() != null) { validateNonNegative(incoming.householdCount(), "전체 세대수"); }
        if (incoming.basicDeposit() != null && incoming.basicDeposit() < 0
                || incoming.basicMonthlyRent() != null && incoming.basicMonthlyRent() < 0) {
            throw new IllegalArgumentException("기본 임대금액은 음수일 수 없습니다.");
        }
        var current = announcementValues();
        var next = afterAnnouncement(incoming, postedAt);
        boolean reconfirmed = reconfirmsAnnouncementRentalCondition(incoming, postedAt);
        if (announcementObservedAt == null || postedAt.isAfter(announcementObservedAt)) { announcementObservedAt = postedAt; }
        if (next.equals(current) && !reconfirmed) { return false; }
        name = next.name();
        supplyArea = next.supplyArea();
        totalHouseholdCount = next.householdCount();
        if (!Objects.equals(next.basicDeposit(), current.basicDeposit())
                || !Objects.equals(next.basicMonthlyRent(), current.basicMonthlyRent()) || reconfirmed) {
            // 공고 값으로 바꾸거나 다시 확인한 기본 임대조건의 날짜는 그 공고의 게시 시각이다.
            basicRentalCondition = new BasicRentalCondition(next.basicDeposit(), next.basicMonthlyRent(), postedAt);
            rentalConditionSource = "ANNOUNCEMENT";
        }
        return true;
    }

    /**
     * 공고문 출처 기본 임대조건과 같은 금액을 더 늦은 공고가 다시 낸 경우다. 금액이 없는 공고는 금액을 확인한 것이 아니라 제외한다.
     * 마이홈 출처 조건은 출처와 날짜를 그대로 둔다.
     */
    private boolean reconfirmsAnnouncementRentalCondition(AnnouncementValues incoming, Instant postedAt) {
        return "ANNOUNCEMENT".equals(rentalConditionSource) && basicRentalCondition != null
                && incoming.basicDeposit() != null && incoming.basicMonthlyRent() != null
                && incoming.basicDeposit().equals(basicRentalCondition.deposit())
                && incoming.basicMonthlyRent().equals(basicRentalCondition.monthlyRent())
                && postedAt.isAfter(basicRentalCondition.collectedAt())
                && (announcementObservedAt == null || !postedAt.isBefore(announcementObservedAt));
    }


    /** 휴지통 주택형이나 휴지통 단지의 주택형이면 거절한다. */
    public void requireOutOfTrash() {
        requireComplexOutOfTrash();
        if (adminDeleted) {
            throw new AdminDataTrashedException(name + ": 휴지통의 주택형입니다. 복구한 뒤 다시 시도해 주세요.");
        }
    }

    /** 휴지통 단지의 주택형이면 거절한다. 어느 주택형인지 알리도록 단지가 아니라 주택형이 거절한다. */
    private void requireComplexOutOfTrash() {
        if (housingComplex.isAdminDeleted()) {
            throw new AdminDataTrashedException(name + ": 휴지통 단지의 주택형입니다. 단지를 복구한 뒤 다시 시도해 주세요.");
        }
    }

    public boolean isDuplex() {
        return Boolean.TRUE.equals(duplex);
    }

    public boolean hasSupplementalInformation() {
        return totalHouseholdCount != null || floorPlanUrl != null || duplex != null || maintenanceFee != null;
    }

    private static void validateNotBlankStatic(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + "은 필수다.");
        }
    }

    private void validateRequired(Object value, String fieldName) {
        if (value == null) {
            throw new IllegalArgumentException(fieldName + "은 필수다.");
        }
    }

    private void validateNotBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + "은 필수다.");
        }
    }

    private void validateRequiredAmount(BigDecimal value, String fieldName) {
        validateRequired(value, fieldName);
        validateNonNegativeIfPresent(value, fieldName);
    }

    private void validateNonNegativeIfPresent(BigDecimal value, String fieldName) {
        if (value != null && value.signum() < 0) {
            throw new IllegalArgumentException(fieldName + "은 음수일 수 없다.");
        }
    }

    private void validateNonNegative(int value, String fieldName) {
        if (value < 0) {
            throw new IllegalArgumentException(fieldName + "은 음수일 수 없다.");
        }
    }
}
