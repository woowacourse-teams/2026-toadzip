package com.toadzip.backend.housing.floorplan.repository;

import com.toadzip.backend.housing.floorplan.domain.HousingComplexFloorPlan;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface HousingComplexFloorPlanRepository extends JpaRepository<HousingComplexFloorPlan, Long> {

    List<HousingComplexFloorPlan> findAllByHousingComplexIdOrderByDisplayOrder(long housingComplexId);

    List<HousingComplexFloorPlan> findAllByOrderByHousingComplexIdAscDisplayOrderAsc();

    @Modifying(clearAutomatically = true)
    @Query("DELETE FROM HousingComplexFloorPlan plan WHERE plan.housingComplex.id IN :complexIds")
    void deleteAllOf(Collection<Long> complexIds);
}
