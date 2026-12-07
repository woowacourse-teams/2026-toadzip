package com.toadzip.backend.announcement.domain;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

import com.toadzip.backend.housing.domain.HousingComplex;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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

/**
 * 공고문 공급표(정본)가 가리키는 공고 단지 하나. 이름은 같은 공고 안에서만 키이고, 공고를 넘어서는 단지 식별은 연결한 제품 단지뿐이다.
 * 기관 API가 알려 준 준비 단지는 {@link AgencyComplex}로 따로 둔다.
 */
@Getter
@Entity
@Table(name = "announcement_complexes", uniqueConstraints = @UniqueConstraint(
        name = "uk_announcement_complexes_name", columnNames = {"announcement_id", "source_complex_name"}))
@NoArgsConstructor(access = PROTECTED)
public class AnnouncementComplex {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = LAZY)
    @JoinColumn(name = "announcement_id", nullable = false)
    private Announcement announcement;

    @Column(nullable = false)
    private String sourceComplexName;

    @Column(length = 500)
    private String roadAddress;

    private Integer totalHouseholdCount;

    @ManyToOne(fetch = LAZY)
    @JoinColumn(name = "housing_complex_id")
    private HousingComplex housingComplex;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private ComplexLinkMethod linkMethod;

    private String linkedBy;

    private Instant linkedAt;

    @org.hibernate.annotations.CreationTimestamp
    @Column(nullable = false, updatable = false)
    @org.hibernate.annotations.ColumnDefault("CURRENT_TIMESTAMP")
    private Instant createdAt;

    /** 공고문 공급표(정본)가 가리킬 공고 단지. 이름이 필요하고 주소·세대수는 모르면 null이다. */
    public static AnnouncementComplex declare(Announcement announcement, String name, String roadAddress,
            Integer totalHouseholdCount) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("공고 단지 이름이 필요합니다.");
        }
        AnnouncementComplex complex = new AnnouncementComplex();
        complex.announcement = announcement;
        complex.sourceComplexName = name;
        complex.roadAddress = roadAddress;
        complex.totalHouseholdCount = totalHouseholdCount;
        return complex;
    }

    /** 준비 단지의 연결(방법·작업자·시각 포함)을 그대로 물려받는다(준비 데이터로 정본 시작). 연결이 없거나 휴지통 단지면 아무것도 하지 않는다. */
    public void inheritLink(AgencyComplex agency) {
        if (agency.linkedComplex() == null) {
            return;
        }
        housingComplex = agency.getHousingComplex();
        linkMethod = agency.getLinkMethod();
        linkedBy = agency.getLinkedBy();
        linkedAt = agency.getLinkedAt();
    }

    /**
     * PDF·공급 보정에서 관리자가 정한 단지로 연결한다. 자동·이관 연결과 같은 단지여도 관리자가 확인했으므로 관리자 연결이 된다.
     * 바뀐 것이 있으면 true다.
     */
    public boolean linkByAdmin(HousingComplex complex, String actor, Instant at) {
        if (complex == null) {
            throw new IllegalArgumentException("연결할 단지가 필요합니다.");
        }
        if (linkMethod == ComplexLinkMethod.ADMIN && housingComplex != null
                && Objects.equals(housingComplex.getId(), complex.getId())) {
            return false;
        }
        housingComplex = complex;
        linkMethod = ComplexLinkMethod.ADMIN;
        linkedBy = actor;
        linkedAt = at;
        return true;
    }

    /**
     * 관리자가 PDF·공급 보정에서 이 공고 단지의 모든 행을 단지 없이 저장했다. 연결을 풀고 관리자 결정(ADMIN)으로 남겨 정제가 다시 잇지
     * 않게 한다. 바뀐 것이 있으면 true다.
     */
    public boolean unlinkByAdmin(String actor, Instant at) {
        if (housingComplex == null && linkMethod == ComplexLinkMethod.ADMIN) {
            return false;
        }
        housingComplex = null;
        linkMethod = ComplexLinkMethod.ADMIN;
        linkedBy = actor;
        linkedAt = at;
        return true;
    }

    /** 연결된 제품 단지. 연결 단지가 휴지통에 있으면 미연결로 본다. */
    public HousingComplex linkedComplex() {
        if (housingComplex == null || housingComplex.isAdminDeleted()) {
            return null;
        }
        return housingComplex;
    }
}
