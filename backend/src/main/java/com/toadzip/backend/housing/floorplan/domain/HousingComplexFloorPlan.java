package com.toadzip.backend.housing.floorplan.domain;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

import com.toadzip.backend.housing.domain.AgencyCode;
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
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * 단지에 보이는 평면도 한 장의 저장 형태. 기관 원천에서 언제든 다시 만들 수 있는 값이라 고치지 않고 단지마다 통째로 바꾼다.
 */
@Entity
@Table(name = "housing_complex_floor_plans", uniqueConstraints = @UniqueConstraint(
        name = "uk_housing_complex_floor_plans_type", columnNames = {"housing_complex_id", "type_name"}))
@NoArgsConstructor(access = PROTECTED)
public class HousingComplexFloorPlan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "housing_complex_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private HousingComplex housingComplex;

    @Column(nullable = false)
    private int displayOrder;

    @Column(nullable = false)
    private String typeName;

    @Column(precision = 8, scale = 2)
    private BigDecimal exclusiveArea;

    @Column(nullable = false, length = 1000)
    private String imageUrl;

    @Column(length = 1000)
    private String perspectiveImageUrl;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AgencyCode agency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private FloorPlanSourceKind sourceKind;

    @Column(nullable = false, length = 200)
    private String sourceKey;

    @Column(nullable = false, columnDefinition = "text")
    private String sourceName;

    private LocalDate publishedDate;

    @Column(nullable = false, length = 1000)
    private String sourceUrl;

    public static HousingComplexFloorPlan create(HousingComplex complex, int displayOrder, FloorPlan plan) {
        HousingComplexFloorPlan stored = new HousingComplexFloorPlan();
        stored.housingComplex = complex;
        stored.displayOrder = displayOrder;
        stored.typeName = plan.typeName();
        stored.exclusiveArea = plan.exclusiveArea();
        stored.imageUrl = plan.imageUrl();
        stored.perspectiveImageUrl = plan.perspectiveImageUrl();
        stored.agency = plan.source().agency();
        stored.sourceKind = plan.source().kind();
        stored.sourceKey = plan.source().key();
        stored.sourceName = plan.source().name();
        stored.publishedDate = plan.source().publishedDate();
        stored.sourceUrl = plan.source().url();
        return stored;
    }

    public long housingComplexId() {
        return housingComplex.getId();
    }

    public FloorPlan toFloorPlan() {
        return new FloorPlan(typeName, exclusiveArea, imageUrl, perspectiveImageUrl,
                new FloorPlanSource(agency, sourceKind, sourceKey, sourceName, publishedDate, sourceUrl));
    }
}
