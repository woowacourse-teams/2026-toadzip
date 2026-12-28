package com.toadzip.backend.housing.floorplan.domain;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 원천을 늦은 것부터 받아 단지에 보일 평면도를 모은다. 원천마다 같은 집을 "36A"나 "36형"으로 다르게 적으므로, 면적이 같고 어느 한쪽에 형
 * 글자가 없으면 이미 있는 형으로 본다. 관리자가 고른 그림은 가장 늦은 원천의 것을 꼭 넣는다.
 */
final class FloorPlanSelection {

    private final Set<String> pickedImageUrls;
    private final Set<String> pickedNames;
    private final List<FloorPlan> chosen = new ArrayList<>();
    private final Set<UnitCode> covered = new HashSet<>();
    private final Set<String> names = new HashSet<>();
    private final Set<String> imageUrls = new HashSet<>();

    /** @param sources 늦은 원천부터 */
    FloorPlanSelection(Collection<List<FloorPlan>> sources, Set<String> pickedImageUrls) {
        this.pickedImageUrls = pickedImageUrls;
        this.pickedNames = pickedImageUrls.stream().map(imageUrl -> latestNames(imageUrl, sources))
                .flatMap(Set::stream).collect(Collectors.toSet());
    }

    private static Set<String> latestNames(String imageUrl, Collection<List<FloorPlan>> sources) {
        return sources.stream().map(plans -> plans.stream().filter(plan -> plan.imageUrl().equals(imageUrl))
                .map(FloorPlan::typeName).collect(Collectors.toSet()))
                .filter(names -> !names.isEmpty()).findFirst().orElse(Set.of());
    }

    void add(List<FloorPlan> plansOfSource) {
        List<FloorPlan> added = plansOfSource.stream().filter(this::isNeeded)
                .filter(plan -> names.add(plan.typeName())).toList();
        added.forEach(plan -> {
            covered.addAll(UnitCode.read(plan.typeName()));
            imageUrls.add(plan.imageUrl());
        });
        chosen.addAll(added);
    }

    List<FloorPlan> chosen() {
        return chosen;
    }

    /** 이름이 같고 그림이 다르면 관리자가 고른 그림을 남긴다. */
    private boolean isNeeded(FloorPlan plan) {
        if (isPicked(plan) && !imageUrls.contains(plan.imageUrl())) {
            return true;
        }
        return !pickedNames.contains(plan.typeName()) && !isCovered(plan) && !isRepeated(plan);
    }

    private boolean isPicked(FloorPlan plan) {
        return pickedImageUrls.contains(plan.imageUrl());
    }

    /** 고른 그림이 형을 모르는 이름으로 다시 나온 것. 아직 없는 형을 그렸다고 적혀 있으면 되풀이가 아니라 그 형의 평면도다. */
    private boolean isRepeated(FloorPlan plan) {
        return isPicked(plan) && UnitCode.read(plan.typeName()).isEmpty();
    }

    private boolean isCovered(FloorPlan plan) {
        Set<UnitCode> codes = UnitCode.read(plan.typeName());
        return !codes.isEmpty() && codes.stream().allMatch(code -> covered.stream().anyMatch(code::mayBeSameUnit));
    }
}
