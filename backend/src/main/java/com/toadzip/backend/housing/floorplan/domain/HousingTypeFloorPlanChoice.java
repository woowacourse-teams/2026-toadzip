package com.toadzip.backend.housing.floorplan.domain;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

import com.toadzip.backend.housing.domain.HousingType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.util.HashSet;
import java.util.Set;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * 관리자가 주택형에 정한 평면도. 단지 평면도({@link HousingComplexFloorPlan})는 수집할 때마다 다시 만들므로 행이 아니라 그림 주소로
 * 가리킨다. 기관은 같은 집을 다시 모집할 때 대부분 같은 그림 주소를 쓴다. 그림이 하나도 없으면 맞는 평면도가 없다고 정한 것이다.
 */
@Entity
@Table(name = "housing_type_floor_plan_choices")
@NoArgsConstructor(access = PROTECTED)
public class HousingTypeFloorPlanChoice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "housing_type_id", nullable = false, unique = true)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private HousingType housingType;

    @ElementCollection
    @CollectionTable(name = "housing_type_floor_plan_choice_images",
            joinColumns = @JoinColumn(name = "choice_id", nullable = false))
    @Column(name = "image_url", nullable = false, length = 1000)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Set<String> imageUrls = new HashSet<>();

    public static HousingTypeFloorPlanChoice of(HousingType housingType) {
        HousingTypeFloorPlanChoice choice = new HousingTypeFloorPlanChoice();
        choice.housingType = housingType;
        return choice;
    }

    public void pick(Set<String> pickedImageUrls) {
        imageUrls.clear();
        imageUrls.addAll(pickedImageUrls);
    }

    public long housingTypeId() {
        return housingType.getId();
    }

    public Set<String> imageUrls() {
        return Set.copyOf(imageUrls);
    }
}
