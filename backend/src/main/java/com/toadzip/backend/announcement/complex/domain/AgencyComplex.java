package com.toadzip.backend.announcement.complex.domain;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.housing.domain.HousingComplex;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.Objects;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * 기관(LH·GH) 공고 상세가 알려 준 준비 단지 하나. 정제가 기관 API 값으로 만들고 고치며, 공고문(PDF)으로 확정하는 공고 단지
 * ({@link AnnouncementComplex})와 다르다. 이름은 같은 공고 안에서만 키이고, 공고를 넘어서는 단지 식별은 연결한 제품 단지뿐이다.
 * 원천에서 사라진 준비 단지는 지우지 않고 원천에 없음으로 둔다. 관리자는 준비 단지의 연결을 바꾸지 않는다.
 */
@Getter
@Entity
@Table(name = "agency_complexes", uniqueConstraints = @UniqueConstraint(
        name = "uk_agency_complexes_name", columnNames = {"announcement_id", "source_complex_name"}))
@NoArgsConstructor(access = PROTECTED)
@EntityListeners(AuditingEntityListener.class)
public class AgencyComplex {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = LAZY)
    @JoinColumn(name = "announcement_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Announcement announcement;

    @Column(nullable = false)
    private String sourceComplexName;

    @Column(length = 500)
    private String roadAddress;

    private Integer totalHouseholdCount;

    @Column(nullable = false)
    @ColumnDefault("true")
    private boolean presentInSource;

    @ManyToOne(fetch = LAZY)
    @JoinColumn(name = "housing_complex_id")
    private HousingComplex housingComplex;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private ComplexLinkMethod linkMethod;

    private String linkedBy;

    private Instant linkedAt;

    @CreatedDate
    @Column(nullable = false, updatable = false)
    @ColumnDefault("CURRENT_TIMESTAMP")
    private Instant createdAt;

    public static AgencyComplex observe(Announcement announcement, String name, String roadAddress,
            Integer totalHouseholdCount) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("준비 단지 이름이 필요합니다.");
        }
        AgencyComplex complex = new AgencyComplex();
        complex.announcement = announcement;
        complex.sourceComplexName = name;
        complex.roadAddress = roadAddress;
        complex.totalHouseholdCount = totalHouseholdCount;
        complex.presentInSource = true;
        return complex;
    }

    /** 이번 원천의 주소·세대수로 갱신하고 원천에 있음으로 둔다. 바뀐 값이 있으면 true다. */
    public boolean observeAgain(String roadAddress, Integer totalHouseholdCount) {
        if (presentInSource && Objects.equals(this.roadAddress, roadAddress)
                && Objects.equals(this.totalHouseholdCount, totalHouseholdCount)) {
            return false;
        }
        this.roadAddress = roadAddress;
        this.totalHouseholdCount = totalHouseholdCount;
        presentInSource = true;
        return true;
    }

    public boolean markAbsentFromSource() {
        if (!presentInSource) {
            return false;
        }
        presentInSource = false;
        return true;
    }

    /**
     * 정제는 아직 연결이 없는 준비 단지만 연결한다. 이미 붙은 연결은 정제가 다시 계산하지 않는다. 관리자 연결(ADMIN)로 이관된 값은
     * 덮지 않는다.
     */
    public boolean linkBySource(HousingComplex complex, ComplexLinkMethod method, String actor, Instant at) {
        if (method == ComplexLinkMethod.ADMIN) {
            throw new IllegalArgumentException("준비 단지에는 관리자 연결을 두지 않습니다.");
        }
        if (housingComplex != null || linkMethod == ComplexLinkMethod.ADMIN || complex == null) {
            return false;
        }
        housingComplex = complex;
        linkMethod = method;
        linkedBy = actor;
        linkedAt = at;
        return true;
    }

    /**
     * 기관 원천(LH·GH 공고 상세)이 주소와 함께 알려 준 준비 단지인지. 이런 준비 단지의 이름은 기관이 공고에 적은 단지명이다.
     * 지난 공급 원천에만 나온 LH 단지는 주소가 없다.
     */
    public boolean namedBySource() {
        return roadAddress != null && !roadAddress.isBlank();
    }

    /** 연결된 제품 단지. 연결 단지가 휴지통에 있으면 미연결로 본다. */
    public HousingComplex linkedComplex() {
        if (housingComplex == null || housingComplex.isAdminDeleted()) {
            return null;
        }
        return housingComplex;
    }
}
