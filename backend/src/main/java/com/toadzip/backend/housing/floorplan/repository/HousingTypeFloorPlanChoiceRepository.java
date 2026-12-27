package com.toadzip.backend.housing.floorplan.repository;

import com.toadzip.backend.housing.floorplan.domain.HousingTypeFloorPlanChoice;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface HousingTypeFloorPlanChoiceRepository extends JpaRepository<HousingTypeFloorPlanChoice, Long> {

    Optional<HousingTypeFloorPlanChoice> findByHousingTypeId(long housingTypeId);

    @Query("SELECT DISTINCT choice FROM HousingTypeFloorPlanChoice choice LEFT JOIN FETCH choice.imageUrls "
            + "WHERE choice.housingType.id IN :housingTypeIds")
    List<HousingTypeFloorPlanChoice> findAllOf(Collection<Long> housingTypeIds);

    /** 휴지통에 있는 주택형이 고른 그림은 뺀다. */
    @Query("SELECT type.housingComplex.id AS complexId, imageUrl AS imageUrl FROM HousingTypeFloorPlanChoice choice "
            + "JOIN choice.housingType type JOIN choice.imageUrls imageUrl WHERE type.adminDeleted = false")
    List<PickedImage> findPickedImages();

    interface PickedImage {

        long getComplexId();

        String getImageUrl();
    }
}
