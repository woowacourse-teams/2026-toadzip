package com.toadzip.backend.announcement.complex.domain;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.NONE;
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
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * 공고문 공급표(정본)가 가리키는 공고 단지 하나. 이름은 같은 공고 안에서만 키이고, 공고를 넘어서는 단지 식별은 연결한 제품 단지뿐이다.
 * 공고가 묶음 이름 하나로 건물 여러 곳의 집을 함께 모집하면(매입임대 주택군 '북구1') 제품 단지 여러 곳에 잇는다. 그때 이 공고 단지의
 * 모집단위는 어느 한 단지의 것이 아니므로 주택형에 잇지 않는다.
 * 기관 API가 알려 준 준비 단지는 {@link AgencyComplex}로 따로 둔다.
 */
@Getter
@Entity
@Table(name = "announcement_complexes", uniqueConstraints = @UniqueConstraint(
        name = "uk_announcement_complexes_name", columnNames = {"announcement_id", "source_complex_name"}))
@NoArgsConstructor(access = PROTECTED)
@EntityListeners(AuditingEntityListener.class)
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

    /** 연결의 원본. 휴지통 단지도 들어 있으므로 {@link #linkedComplexes}로 읽는다. */
    @Getter(NONE)
    @ManyToMany(fetch = LAZY)
    @JoinTable(name = "announcement_complex_links",
            joinColumns = @JoinColumn(name = "announcement_complex_id"),
            inverseJoinColumns = @JoinColumn(name = "housing_complex_id"),
            indexes = @Index(name = "idx_announcement_complex_links_complex", columnList = "housing_complex_id"))
    @OnDelete(action = OnDeleteAction.CASCADE)
    @OrderBy("id")
    private Set<HousingComplex> housingComplexes = new LinkedHashSet<>();

    /** 배포가 겹치는 동안 이전 버전이 읽는 값. 한 곳만 이었을 때만 같은 단지를 적고, 이 버전은 읽지 않는다. */
    @Getter(NONE)
    @ManyToOne(fetch = LAZY)
    @JoinColumn(name = "housing_complex_id")
    private HousingComplex previousVersionComplex;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private ComplexLinkMethod linkMethod;

    private String linkedBy;

    private Instant linkedAt;

    @CreatedDate
    @Column(nullable = false, updatable = false)
    @ColumnDefault("CURRENT_TIMESTAMP")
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

    /**
     * PDF·공급 보정에서 관리자가 정한 단지로 연결한다. 자동·이관 연결과 같은 단지여도 관리자가 확인했으므로 관리자 연결이 된다.
     * 전에 이은 단지는 남지 않는다. 바뀐 것이 있으면 true다.
     */
    public boolean linkByAdmin(Collection<HousingComplex> complexes, String actor, Instant at) {
        if (complexes.isEmpty()) {
            throw new IllegalArgumentException("연결할 단지가 필요합니다.");
        }
        complexes.forEach(HousingComplex::requireOutOfTrash);
        if (linkMethod == ComplexLinkMethod.ADMIN && ids(housingComplexes).equals(ids(complexes))) {
            return false;
        }
        replaceLinks(complexes, actor, at);
        return true;
    }

    /**
     * 관리자가 PDF·공급 보정에서 이 공고 단지의 모든 행을 단지 없이 저장했다. 연결을 풀고 관리자 결정(ADMIN)으로 남겨 정제가 다시 잇지
     * 않게 한다. 바뀐 것이 있으면 true다.
     */
    public boolean unlinkByAdmin(String actor, Instant at) {
        if (housingComplexes.isEmpty() && linkMethod == ComplexLinkMethod.ADMIN) {
            return false;
        }
        replaceLinks(List.of(), actor, at);
        return true;
    }

    /** 연결된 제품 단지를 ID 순서로. 휴지통에 있는 단지는 연결하지 않은 것으로 본다. */
    public List<HousingComplex> linkedComplexes() {
        return housingComplexes.stream().filter(complex -> !complex.isAdminDeleted())
                .sorted(Comparator.comparing(HousingComplex::getId)).toList();
    }

    /** 단지 한 곳에만 이었을 때 그 단지. 잇지 않았거나 여러 곳에 이었으면 null이다. */
    public HousingComplex soleComplex() {
        List<HousingComplex> linked = linkedComplexes();
        return housingComplexes.size() == 1 && !linked.isEmpty() ? linked.getFirst() : null;
    }

    /** 단지 여러 곳에 이었는지. 일부가 휴지통에 있어도 남은 한 단지의 공고 단지가 되지 않는다. */
    public boolean linksSeveralComplexes() {
        return housingComplexes.size() > 1;
    }

    /** 휴지통 단지까지 포함한 연결 단지 ID. 이력에 적는다. */
    public Set<Long> linkedComplexIds() {
        return ids(housingComplexes);
    }

    private void replaceLinks(Collection<HousingComplex> complexes, String actor, Instant at) {
        housingComplexes.clear();
        housingComplexes.addAll(complexes);
        previousVersionComplex = housingComplexes.size() == 1 ? housingComplexes.iterator().next() : null;
        linkMethod = ComplexLinkMethod.ADMIN;
        linkedBy = actor;
        linkedAt = at;
    }

    private static Set<Long> ids(Collection<HousingComplex> complexes) {
        return complexes.stream().map(HousingComplex::getId).collect(Collectors.toCollection(TreeSet::new));
    }
}
