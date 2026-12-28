package com.toadzip.backend.housing.floorplan.repository;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toSet;

import com.toadzip.backend.housing.floorplan.domain.HiddenFloorPlan;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HiddenFloorPlanRepository extends JpaRepository<HiddenFloorPlan, Long> {

    List<HiddenFloorPlan> findAllByHousingComplexIdOrderById(long housingComplexId);

    default Set<String> findImageUrls(long housingComplexId) {
        return findAllByHousingComplexIdOrderById(housingComplexId).stream()
                .map(HiddenFloorPlan::getImageUrl).collect(toSet());
    }

    /** 숨긴 평면도가 있는 단지마다 그 그림 주소. */
    default Map<Long, Set<String>> findImageUrlsByComplex() {
        return findAll().stream().collect(groupingBy(HiddenFloorPlan::housingComplexId,
                mapping(HiddenFloorPlan::getImageUrl, toSet())));
    }
}
