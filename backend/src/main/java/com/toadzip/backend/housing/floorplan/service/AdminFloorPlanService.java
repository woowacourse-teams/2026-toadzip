package com.toadzip.backend.housing.floorplan.service;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toSet;

import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.exception.AdminHousingComplexNotFoundException;
import com.toadzip.backend.housing.floorplan.domain.ComplexFloorPlans;
import com.toadzip.backend.housing.floorplan.domain.ComplexFloorPlans.Unit;
import com.toadzip.backend.housing.floorplan.domain.FloorPlan;
import com.toadzip.backend.housing.floorplan.domain.HiddenFloorPlan;
import com.toadzip.backend.housing.floorplan.domain.HousingComplexFloorPlan;
import com.toadzip.backend.housing.floorplan.domain.HousingTypeFloorPlanChoice;
import com.toadzip.backend.housing.floorplan.dto.request.HiddenFloorPlansRequest;
import com.toadzip.backend.housing.floorplan.dto.request.HousingTypeFloorPlansRequest;
import com.toadzip.backend.housing.floorplan.dto.response.AdminComplexFloorPlansResponse;
import com.toadzip.backend.housing.floorplan.repository.HiddenFloorPlanRepository;
import com.toadzip.backend.housing.floorplan.repository.HousingComplexFloorPlanRepository;
import com.toadzip.backend.housing.floorplan.repository.HousingTypeFloorPlanChoiceRepository;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.housing.repository.HousingTypeRepository;
import com.toadzip.backend.housing.service.ComplexChangeHistory;
import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 자동으로 잇지 못했거나 잘못 이은 평면도를 관리자가 주택형마다 정하고, 이 단지의 것이 아닌 평면도를 숨긴다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminFloorPlanService {

    private final HousingComplexRepository complexes;
    private final HousingTypeRepository housingTypes;
    private final HousingComplexFloorPlanRepository floorPlans;
    private final HousingTypeFloorPlanChoiceRepository choices;
    private final HiddenFloorPlanRepository hiddenFloorPlans;
    private final FloorPlanUnits units;
    private final ComplexChangeHistory history;
    private final Clock clock;

    public AdminComplexFloorPlansResponse get(long complexId) {
        return response(complexes.findById(complexId).orElseThrow(AdminHousingComplexNotFoundException::new));
    }

    /** 사람이 이어야 할 평면도가 남은 단지. */
    public Set<Long> findComplexIdsToReview() {
        Map<Long, List<FloorPlan>> plans = floorPlans.findAllByOrderByHousingComplexIdAscDisplayOrderAsc().stream()
                .collect(groupingBy(HousingComplexFloorPlan::housingComplexId,
                        mapping(HousingComplexFloorPlan::toFloorPlan, toList())));
        Map<Long, List<Unit>> unitsByComplex = units.of(plans.keySet());
        Map<Long, Set<String>> hidden = hiddenFloorPlans.findImageUrlsByComplex();
        return plans.keySet().stream().filter(id -> ComplexFloorPlans.of(plans.get(id))
                .without(hidden.getOrDefault(id, Set.of())).needsReview(unitsByComplex.getOrDefault(id, List.of()))).collect(toSet());
    }

    @Transactional
    public AdminComplexFloorPlansResponse decide(
            long complexId, long housingTypeId, HousingTypeFloorPlansRequest request, String actor
    ) {
        HousingComplex complex = lock(complexId, request.version());
        HousingType housingType = housingTypeOf(complexId, housingTypeId);
        requireShown(complexId, request.imageUrls());
        ChoiceValue before = valueOf(housingType);
        HousingTypeFloorPlanChoice choice = choices.findByHousingTypeId(housingTypeId)
                .orElseGet(() -> HousingTypeFloorPlanChoice.of(housingType));
        choice.pick(request.imageUrls());
        choices.saveAndFlush(choice);
        return recordChange(complex, housingType, before, actor);
    }

    /** 관리자가 정한 것을 없애고 이름과 면적으로 잇는 규칙에 다시 맡긴다. */
    @Transactional
    public AdminComplexFloorPlansResponse followRule(long complexId, long housingTypeId, long version, String actor) {
        HousingComplex complex = lock(complexId, version);
        HousingType housingType = housingTypeOf(complexId, housingTypeId);
        ChoiceValue before = valueOf(housingType);
        choices.findByHousingTypeId(housingTypeId).ifPresent(choices::delete);
        choices.flush();
        return recordChange(complex, housingType, before, actor);
    }

    /** 숨긴 그림은 바로 보이지 않고 다음 수집에서도 고르지 않는다. */
    @Transactional
    public AdminComplexFloorPlansResponse hide(long complexId, HiddenFloorPlansRequest request, String actor) {
        HousingComplex complex = lock(complexId, request.version());
        List<HiddenFloorPlan> before = hiddenFloorPlans.findAllByHousingComplexIdOrderById(complexId);
        Set<String> added = new HashSet<>(request.imageUrls());
        before.forEach(plan -> added.remove(plan.getImageUrl()));
        requireShown(complexId, added);
        List<HiddenFloorPlan> hidden = added.stream().map(imageUrl -> HiddenFloorPlan.of(complex,
                shownAs(complexId, imageUrl))).toList();
        hiddenFloorPlans.deleteAll(before.stream()
                .filter(plan -> !request.imageUrls().contains(plan.getImageUrl())).toList());
        hiddenFloorPlans.saveAllAndFlush(hidden);
        complex.noteHousingTypeRevisionByAdmin(clock.instant());
        complexes.flush();
        history.record(complexId, "HIDE_FLOOR_PLANS", actor, HiddenValue.of(before),
                HiddenValue.of(hiddenFloorPlans.findAllByHousingComplexIdOrderById(complexId)));
        return response(complex);
    }

    private FloorPlan shownAs(long complexId, String imageUrl) {
        return plansOf(complexId).plans().stream().filter(plan -> plan.imageUrl().equals(imageUrl))
                .findFirst().orElseThrow();
    }

    private AdminComplexFloorPlansResponse recordChange(
            HousingComplex complex, HousingType housingType, ChoiceValue before, String actor
    ) {
        complex.noteHousingTypeRevisionByAdmin(clock.instant());
        complexes.flush();
        history.record(complex.getId(), "LINK_FLOOR_PLANS", actor, before, valueOf(housingType));
        return response(complex);
    }

    private HousingComplex lock(long complexId, long version) {
        HousingComplex complex = complexes.findByIdForUpdate(complexId)
                .orElseThrow(AdminHousingComplexNotFoundException::new);
        if (complex.getVersion() != version) {
            throw new AdminDataConflictException("다른 작업에서 변경한 단지입니다. 새로 조회한 뒤 다시 수정해 주세요.");
        }
        return complex;
    }

    private HousingType housingTypeOf(long complexId, long housingTypeId) {
        return housingTypes.findAllByHousingComplexIdIn(Set.of(complexId)).stream()
                .filter(type -> type.getId() == housingTypeId).findFirst()
                .orElseThrow(() -> new AdminDataConflictException("이 단지에 속한 주택형이 없습니다. 새로 조회해 주세요."));
    }

    private void requireShown(long complexId, Set<String> imageUrls) {
        Set<String> shown = plansOf(complexId).plans().stream().map(FloorPlan::imageUrl).collect(toSet());
        if (!shown.containsAll(imageUrls)) {
            throw new AdminDataConflictException("그 사이 단지의 평면도가 바뀌었습니다. 새로 조회한 뒤 다시 골라 주세요.");
        }
    }

    private AdminComplexFloorPlansResponse response(HousingComplex complex) {
        return AdminComplexFloorPlansResponse.of(complex.getId(), complex.getVersion(), plansOf(complex.getId()),
                units.of(complex.getId()), hiddenFloorPlans.findAllByHousingComplexIdOrderById(complex.getId()));
    }

    private ComplexFloorPlans plansOf(long complexId) {
        return ComplexFloorPlans.of(floorPlans.findAllByHousingComplexIdOrderByDisplayOrder(complexId).stream()
                .map(HousingComplexFloorPlan::toFloorPlan).toList()).without(hiddenFloorPlans.findImageUrls(complexId));
    }

    private ChoiceValue valueOf(HousingType housingType) {
        return choices.findByHousingTypeId(housingType.getId())
                .map(choice -> new ChoiceValue(housingType.getName(), true,
                        choice.imageUrls().stream().sorted().toList()))
                .orElseGet(() -> new ChoiceValue(housingType.getName(), false, List.of()));
    }

    /** 변경 이력에 남기는 값. */
    private record ChoiceValue(String housingTypeName, boolean floorPlanDecided, List<String> floorPlanImageUrls) {
    }

    /** 변경 이력에 남기는 값. */
    private record HiddenValue(List<String> hiddenFloorPlanImageUrls) {

        private static HiddenValue of(List<HiddenFloorPlan> hidden) {
            return new HiddenValue(hidden.stream().map(HiddenFloorPlan::getImageUrl).sorted().toList());
        }
    }
}
