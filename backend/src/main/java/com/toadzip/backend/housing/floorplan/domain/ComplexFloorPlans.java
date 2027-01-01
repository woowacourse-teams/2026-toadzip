package com.toadzip.backend.housing.floorplan.domain;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 단지 하나의 평면도 묶음. 같은 단지가 여러 번 모집하면 공고마다 평면도가 올라오고 공공데이터에도 있을 수 있어, 무엇을 보일지와 단지
 * 주택형에 잇는 규칙을 갖는다.
 * 주택형 이름은 공고문 보정으로 바뀌므로 이은 결과는 저장하지 않고 읽을 때 정한다.
 */
public final class ComplexFloorPlans {

    private static final Comparator<FloorPlanSource> LATEST_FIRST = Comparator
            .comparing(FloorPlanSource::publishedDate, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(FloorPlanSource::key).reversed();
    private static final Comparator<FloorPlan> SMALLEST_FIRST = Comparator.comparing(
            FloorPlan::size, Comparator.nullsLast(Comparator.naturalOrder()));

    private final List<FloorPlan> plans;

    private ComplexFloorPlans(List<FloorPlan> plans) {
        this.plans = List.copyOf(plans);
    }

    /** 이미 고른 묶음. */
    public static ComplexFloorPlans of(List<FloorPlan> chosen) {
        return new ComplexFloorPlans(chosen);
    }

    /** 관리자가 숨긴 그림을 뺀 묶음. */
    public ComplexFloorPlans without(Set<String> hiddenImageUrls) {
        return new ComplexFloorPlans(plans.stream()
                .filter(plan -> !hiddenImageUrls.contains(plan.imageUrl())).toList());
    }

    /**
     * 모은 평면도에서 단지에 보일 것을 고른다. 게시일이 늦은 원천의 것을 쓰고, 이른 원천은 늦은 원천에 없는 형만 채운다.
     * 한 원천이 신청 대상마다 같은 그림을 되풀이해 올린 것은 한 장으로 묶는다. 작은 집부터 둔다.
     *
     * @param pickedImageUrls 관리자가 주택형에 이은 그림. 늦은 원천에 같은 형이 있어도 빠지지 않는다
     */
    public static ComplexFloorPlans choose(Collection<FloorPlan> collected, Set<String> pickedImageUrls) {
        Map<FloorPlanSource, List<FloorPlan>> bySource = collected.stream()
                .collect(Collectors.groupingBy(FloorPlan::source, LinkedHashMap::new, Collectors.toList()));
        List<List<FloorPlan>> latestFirst = bySource.keySet().stream().sorted(LATEST_FIRST)
                .map(source -> mergeSameDrawing(bySource.get(source))).toList();
        FloorPlanSelection selection = new FloorPlanSelection(latestFirst, pickedImageUrls);
        latestFirst.forEach(selection::add);
        return new ComplexFloorPlans(selection.chosen().stream().sorted(SMALLEST_FIRST).toList());
    }

    private static List<FloorPlan> mergeSameDrawing(List<FloorPlan> plans) {
        Map<Drawing, List<FloorPlan>> byDrawing = plans.stream()
                .collect(Collectors.groupingBy(Drawing::of, LinkedHashMap::new, Collectors.toList()));
        return byDrawing.values().stream().flatMap(same -> merge(same).stream()).toList();
    }

    private static List<FloorPlan> merge(List<FloorPlan> same) {
        if (same.size() == 1 || same.stream().anyMatch(plan -> plan.unitName().isEmpty())) {
            return same;
        }
        FloorPlan first = same.getFirst();
        String name = sharedName(same.stream().map(FloorPlan::unitName).flatMap(Optional::stream).distinct().toList());
        String perspective = same.stream().map(FloorPlan::perspectiveImageUrl).filter(Objects::nonNull)
                .findFirst().orElse(null);
        return List.of(new FloorPlan(name, first.exclusiveArea(), first.imageUrl(), perspective, first.source()));
    }

    /** 한 장에 여러 형을 그린 평면도의 이름. 기관이 그렇게 적을 때처럼 빗금으로 잇는다("36AH/36A"). */
    private static String sharedName(List<String> unitNames) {
        if (unitNames.size() == 1) {
            return unitNames.getFirst();
        }
        return unitNames.stream().map(name -> name.replaceAll("(형|타입)$", "")).collect(Collectors.joining("/"));
    }

    public List<FloorPlan> plans() {
        return plans;
    }

    /**
     * 화면에 보일 이름. 신청 대상은 금액을 가르는 기준이지 집의 모양이 아니어서 뺀다. 빼면 다른 평면도와 구분되지 않거나 주거약자용
     * 집이면 기관이 적은 그대로 쓴다.
     */
    public String nameOf(FloorPlan plan) {
        Optional<String> unitName = plan.unitName();
        boolean ambiguous = plans.stream().filter(other -> other.unitName().equals(unitName)).count() > 1;
        if (ambiguous || plan.isForAccessibleHome()) {
            return plan.typeName();
        }
        return unitName.orElse(plan.typeName());
    }

    /** 평면도로 볼 수 있는 단지 주택형. 관리자가 평면도를 정한 주택형은 그대로 따르고, 나머지는 이름과 면적으로 잇는다. */
    public List<Long> unitsOf(FloorPlan plan, Collection<Unit> units) {
        List<Long> automatic = automaticUnitsOf(plan, units);
        return units.stream().filter(unit -> isDrawnBy(plan, unit, automatic, units)).map(Unit::housingTypeId).toList();
    }

    /**
     * 사람이 이어야 할 것이 남았는지. 어느 주택형에도 잇지 못한 평면도와, 평면도가 없는데 관리자가 아직 정하지 않은 주택형이 함께 있을
     * 때다.
     */
    public boolean needsReview(Collection<Unit> units) {
        List<List<Long>> linked = plans.stream().map(plan -> unitsOf(plan, units)).toList();
        Set<Long> drawn = linked.stream().flatMap(List::stream).collect(Collectors.toSet());
        return linked.stream().anyMatch(List::isEmpty)
                && units.stream().anyMatch(unit -> !drawn.contains(unit.housingTypeId()) && !isDecided(unit));
    }

    /** 관리자가 고른 그림이 모두 없어진 주택형은 정하지 않은 것으로 돌아간다. 맞는 평면도가 없다고 정한 것은 그대로다. */
    public boolean isDecided(Unit unit) {
        if (unit.pickedImageUrls() == null) {
            return false;
        }
        return unit.pickedImageUrls().isEmpty()
                || plans.stream().anyMatch(plan -> unit.pickedImageUrls().contains(plan.imageUrl()));
    }

    private boolean isDrawnBy(FloorPlan plan, Unit unit, List<Long> automatic, Collection<Unit> units) {
        boolean ownPlan = automatic.contains(unit.housingTypeId());
        if (!isDecided(unit)) {
            return ownPlan;
        }
        return unit.pickedImageUrls().contains(plan.imageUrl())
                && (ownPlan || !hasOwnPlanDrawnAs(plan.imageUrl(), unit, units));
    }

    /** 면적이나 형이 다른 평면도들이 같은 그림을 쓸 때, 그 가운데 이 주택형의 것이 따로 있는지. */
    private boolean hasOwnPlanDrawnAs(String imageUrl, Unit unit, Collection<Unit> units) {
        return plans.stream().filter(plan -> plan.imageUrl().equals(imageUrl))
                .anyMatch(plan -> automaticUnitsOf(plan, units).contains(unit.housingTypeId()));
    }

    /**
     * 형 글자까지 같은 주택형을 먼저 찾는다. 없으면 평면도에 전용면적이 적혔을 때는 그 면적으로, 아니면 이름의 면적 숫자로 찾는다.
     * 면적으로는 그 면적의 주택형이 하나이고 형 글자가 어긋나지 않을 때만 잇는다. 그 밖에는 어느 집인지 알 수 없어 잇지 않는다.
     */
    private List<Long> automaticUnitsOf(FloorPlan plan, Collection<Unit> units) {
        Set<UnitCode> codes = UnitCode.read(plan.typeName());
        List<Long> sameCode = units.stream()
                .filter(unit -> unit.codes().stream().anyMatch(code -> code.hasSuffix() && codes.contains(code)))
                .map(Unit::housingTypeId).toList();
        if (!sameCode.isEmpty()) {
            return sameCode;
        }
        if (plan.exclusiveArea() != null) {
            return soleUnitOfWrittenArea(plan, codes, units);
        }
        return soleUnitOfNamedArea(codes, units);
    }

    /** 단지 주택형을 면적으로만 나눈 원천에서는 한 주택형이 여러 형("59AH", "59CH")을 품는다. 그 평면도를 모두 잇는다. */
    private static List<Long> soleUnitOfWrittenArea(FloorPlan plan, Set<UnitCode> codes, Collection<Unit> units) {
        List<Unit> sameArea = units.stream().filter(unit -> plan.hasArea(unit.exclusiveArea())).toList();
        if (sameArea.size() != 1 || lettersDiffer(codes, sameArea.getFirst())) {
            return List.of();
        }
        return List.of(sameArea.getFirst().housingTypeId());
    }

    /** 한 장에 같은 면적의 형을 여럿 적은 평면도("46A·B")도 그 면적의 주택형이 하나면 그 집을 그린 것이다. */
    private List<Long> soleUnitOfNamedArea(Set<UnitCode> codes, Collection<Unit> units) {
        Set<Integer> areas = codes.stream().map(UnitCode::area).collect(Collectors.toSet());
        if (areas.size() != 1) {
            return List.of();
        }
        int area = areas.iterator().next();
        List<Unit> sameArea = units.stream().filter(unit -> unit.exclusiveArea().intValue() == area).toList();
        boolean drawnByOtherPlan = plans.stream().flatMap(plan -> UnitCode.read(plan.typeName()).stream())
                .anyMatch(code -> code.area() == area && !codes.contains(code));
        if (sameArea.size() != 1 || drawnByOtherPlan || !mayBeSameUnit(codes, sameArea.getFirst())) {
            return List.of();
        }
        return List.of(sameArea.getFirst().housingTypeId());
    }

    /** 전용면적이 같으면 이름의 면적 숫자는 보지 않는다. 이름에 공급면적("36.4000")을 적는 공고가 있다. */
    private static boolean lettersDiffer(Set<UnitCode> codes, Unit unit) {
        return !codes.isEmpty() && !unit.codes().isEmpty()
                && codes.stream().noneMatch(code -> unit.codes().stream().anyMatch(code::mayShareLetter));
    }

    /** 형 글자가 서로 다르게 적힌 집은 면적이 같아도 다른 집이다. */
    private static boolean mayBeSameUnit(Set<UnitCode> codes, Unit unit) {
        return codes.isEmpty() || unit.codes().isEmpty()
                || codes.stream().anyMatch(code -> unit.codes().stream().anyMatch(code::mayBeSameUnit));
    }

    /** 그림이 같아도 적힌 면적이 다르면 다른 집이다. */
    private record Drawing(String imageUrl, BigDecimal exclusiveArea, Set<Integer> namedAreas) {

        private static Drawing of(FloorPlan plan) {
            return new Drawing(plan.imageUrl(), plan.exclusiveArea(),
                    UnitCode.read(plan.typeName()).stream().map(UnitCode::area).collect(Collectors.toSet()));
        }
    }

    /**
     * 평면도를 이을 단지 주택형.
     *
     * @param pickedImageUrls 관리자가 이 주택형에 정한 그림. 정하지 않았으면 null이고, 맞는 평면도가 없다고 정했으면 비어 있다
     */
    public record Unit(long housingTypeId, String name, BigDecimal exclusiveArea, Set<String> pickedImageUrls) {

        public Unit(long housingTypeId, String name, BigDecimal exclusiveArea) {
            this(housingTypeId, name, exclusiveArea, null);
        }

        private Set<UnitCode> codes() {
            return UnitCode.read(name);
        }
    }
}
