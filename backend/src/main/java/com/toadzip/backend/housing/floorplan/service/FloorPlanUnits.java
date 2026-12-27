package com.toadzip.backend.housing.floorplan.service;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toMap;

import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.floorplan.domain.ComplexFloorPlans.Unit;
import com.toadzip.backend.housing.floorplan.domain.HousingTypeFloorPlanChoice;
import com.toadzip.backend.housing.floorplan.repository.HousingTypeFloorPlanChoiceRepository;
import com.toadzip.backend.housing.repository.HousingTypeRepository;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 단지 주택형에 관리자가 정한 평면도를 붙여, 평면도를 이을 단위로 읽는다. 휴지통 주택형은 빠진다. */
@Component
@RequiredArgsConstructor
class FloorPlanUnits {

    private final HousingTypeRepository housingTypes;
    private final HousingTypeFloorPlanChoiceRepository choices;

    /** 작은 집부터 둔다. */
    List<Unit> of(long complexId) {
        return of(Set.of(complexId)).getOrDefault(complexId, List.of());
    }

    Map<Long, List<Unit>> of(Collection<Long> complexIds) {
        List<HousingType> types = housingTypes.findAllByHousingComplexIdIn(complexIds);
        Map<Long, Set<String>> picked = choices.findAllOf(types.stream().map(HousingType::getId).toList()).stream()
                .collect(toMap(HousingTypeFloorPlanChoice::housingTypeId, HousingTypeFloorPlanChoice::imageUrls));
        return types.stream()
                .sorted(Comparator.comparing(HousingType::getExclusiveArea).thenComparing(HousingType::getId))
                .collect(groupingBy(type -> type.getHousingComplex().getId(), mapping(type -> new Unit(type.getId(),
                        type.getName(), type.getExclusiveArea(), picked.get(type.getId())), toList())));
    }
}
