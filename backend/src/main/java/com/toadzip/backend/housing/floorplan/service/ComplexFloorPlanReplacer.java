package com.toadzip.backend.housing.floorplan.service;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toSet;

import com.toadzip.backend.housing.floorplan.domain.ComplexFloorPlans;
import com.toadzip.backend.housing.floorplan.domain.FloorPlan;
import com.toadzip.backend.housing.floorplan.domain.HousingComplexFloorPlan;
import com.toadzip.backend.housing.floorplan.repository.HiddenFloorPlanRepository;
import com.toadzip.backend.housing.floorplan.repository.HousingComplexFloorPlanRepository;
import com.toadzip.backend.housing.floorplan.repository.HousingTypeFloorPlanChoiceRepository;
import com.toadzip.backend.housing.floorplan.repository.HousingTypeFloorPlanChoiceRepository.PickedImage;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.writeownership.service.WriteOwnershipGuard;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 기관 원천에서 모은 평면도 전체로 단지 평면도를 다시 만든다. 달라진 단지만 쓰고, 이어진 원천이 없어진 단지는 비운다. */
@Service
@RequiredArgsConstructor
public class ComplexFloorPlanReplacer {

    private final HousingComplexFloorPlanRepository floorPlans;
    private final HousingTypeFloorPlanChoiceRepository choices;
    private final HiddenFloorPlanRepository hiddenFloorPlans;
    private final HousingComplexRepository complexes;
    private final WriteOwnershipGuard ownership;

    /**
     * @param collected 단지 ID마다 원천들에서 모은 평면도 전부. 어느 것을 보일지는 관리자가 잇거나 숨긴 것과 함께
     *                  {@link ComplexFloorPlans}가 고른다.
     */
    @Transactional
    public Result replaceAll(Map<Long, List<FloorPlan>> collected) {
        ownership.verifyWrite();
        Map<Long, List<FloorPlan>> stored = floorPlans.findAllByOrderByHousingComplexIdAscDisplayOrderAsc().stream()
                .collect(groupingBy(HousingComplexFloorPlan::housingComplexId,
                        mapping(HousingComplexFloorPlan::toFloorPlan, toList())));
        Map<Long, Set<String>> picked = choices.findPickedImages().stream()
                .collect(groupingBy(PickedImage::getComplexId, mapping(PickedImage::getImageUrl, toSet())));
        Map<Long, Set<String>> hidden = hiddenFloorPlans.findImageUrlsByComplex();
        Map<Long, List<FloorPlan>> chosen = new HashMap<>();
        collected.forEach((complexId, plans) -> chosen.put(complexId, ComplexFloorPlans.choose(
                ComplexFloorPlans.of(plans).without(hidden.getOrDefault(complexId, Set.of())).plans(),
                picked.getOrDefault(complexId, Set.of())).plans()));
        Set<Long> changed = new HashSet<>(stored.keySet());
        changed.addAll(chosen.keySet());
        changed.removeIf(id -> stored.getOrDefault(id, List.of()).equals(chosen.getOrDefault(id, List.of())));
        if (!changed.isEmpty()) {
            floorPlans.deleteAllOf(changed);
            changed.forEach(id -> save(id, chosen.getOrDefault(id, List.of())));
        }
        return new Result(chosen.size(), chosen.values().stream().mapToInt(List::size).sum(), changed.size());
    }

    private void save(long complexId, List<FloorPlan> plans) {
        List<HousingComplexFloorPlan> rows = new ArrayList<>();
        for (int order = 0; order < plans.size(); order++) {
            rows.add(HousingComplexFloorPlan.create(complexes.getReferenceById(complexId), order, plans.get(order)));
        }
        floorPlans.saveAll(rows);
    }

    /** 평면도가 있는 단지 수, 평면도 수, 이번에 바뀐 단지 수. */
    public record Result(int complexCount, int floorPlanCount, int changedComplexCount) {
    }
}
