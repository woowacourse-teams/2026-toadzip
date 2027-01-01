package com.toadzip.backend.housing.floorplan.domain;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

import com.toadzip.backend.housing.domain.HousingComplex;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/** 관리자가 단지에 보이지 않기로 한 평면도. 단지 평면도는 수집할 때마다 다시 만들므로 그림 주소로 가리킨다. */
@Entity
@Table(name = "hidden_floor_plans", uniqueConstraints = @UniqueConstraint(
        name = "uk_hidden_floor_plans_image", columnNames = {"housing_complex_id", "image_url"}))
@NoArgsConstructor(access = PROTECTED)
public class HiddenFloorPlan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "housing_complex_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private HousingComplex housingComplex;

    @Getter
    @Column(nullable = false, length = 1000)
    private String imageUrl;

    /** 숨길 때의 이름. 원천에서 사라진 뒤에도 무엇을 숨겼는지 보인다. */
    @Getter
    @Column(nullable = false)
    private String typeName;

    public static HiddenFloorPlan of(HousingComplex complex, FloorPlan plan) {
        HiddenFloorPlan hidden = new HiddenFloorPlan();
        hidden.housingComplex = complex;
        hidden.imageUrl = plan.imageUrl();
        hidden.typeName = plan.typeName();
        return hidden;
    }

    public long housingComplexId() {
        return housingComplex.getId();
    }
}
