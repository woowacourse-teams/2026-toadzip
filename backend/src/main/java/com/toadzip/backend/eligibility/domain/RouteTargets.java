package com.toadzip.backend.eligibility.domain;

import static com.toadzip.backend.eligibility.domain.AnnouncementLabels.compact;
import static com.toadzip.backend.eligibility.domain.AnnouncementLabels.displayName;
import static com.toadzip.backend.eligibility.domain.AnnouncementLabels.vulnerableHousing;

import com.toadzip.backend.announcement.supply.domain.AnnouncementSupplyTarget;
import com.toadzip.backend.announcement.supply.domain.SupplyTargetGroup;
import com.toadzip.backend.eligibility.domain.AnnouncementLabels.VulnerableHousing;
import com.toadzip.backend.eligibility.domain.EligibilityContent.SupplyTarget;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Group;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Route;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.Target;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.Unit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 신청자격 경로가 공고 공급표의 어느 공급대상을 가리키는지 판단한다. 워커가 이은 대상 키, 대상 이름, 공급대상 분류 순으로 맞추고,
 * 초안에 둘 경로를 고르며, 어느 경로도 가리키지 않는 공급대상을 찾는다.
 */
final class RouteTargets {
    /** 별도 신청자격 없이 공통 요건만 갖추면 되는 대상 표기(공백을 뗀 값). */
    private static final Set<String> GENERAL_TARGETS = Set.of("일반", "일반공급", "일반공급대상");
    private static final Pattern TARGET_SEPARATOR = Pattern.compile("[·ㆍ・,/]");
    private static final Pattern TARGET_SUFFIX = Pattern.compile("(?:가족|가구|계층)$");

    private final List<Unit> units;
    /** 추출 결과의 경로. 다른 경로가 키로 가리킨 대상을 이름·분류로 잇지 않으려고 본다. */
    private final List<Route> extractedRoutes;

    RouteTargets(List<Unit> units, List<Route> extractedRoutes) {
        this.units = units;
        this.extractedRoutes = extractedRoutes;
    }

    /**
     * 초안에 둘 경로와, 검토 안내에 알릴 경로 이름. unmatched는 어느 공급대상과도 잇지 못한 경로, openOnly는 대상 구분이 없는 행에만
     * 이어지고 대상을 나눈 행에는 잇지 못한 경로다.
     */
    record LinkedRoutes(List<Route> routes, List<String> unmatched, List<String> openOnly) {}

    /**
     * 추출 결과의 경로를 초안에 둘 경로로 고른다. 경로가 없으면(공급대상 구분이 없는 공고) 공통 요건(common)의 자격만 담아 공급표의
     * 모든 대상을 잇는 경로 하나로 본다.
     */
    LinkedRoutes routes(Group common) {
        List<Route> routes = new ArrayList<>();
        List<String> unmatched = new ArrayList<>();
        List<String> openOnly = new ArrayList<>();
        boolean anyOpen = units.stream().anyMatch(RouteTargets::open);
        boolean anyDivided = units.stream().anyMatch(unit -> !open(unit));
        for (Route route : extractedRoutes) {
            boolean unkeyed = route.supplyTargets().isEmpty() && route.supplyTargetKeys().isEmpty();
            if (unkeyed && !anyOpen && route.name() == null) {
                unmatched.add(noticeName(route));
                continue;
            }
            // 워커가 대상을 맞추지 못한 경로는 대상 구분이 없는 행과 경로 이름이 맞는 대상에만 이어진다. 둘 다 없으면 빠진 연결을 알린다.
            if (unkeyed && anyDivided && units.stream().filter(unit -> !open(unit))
                    .flatMap(unit -> unit.targets().stream()).noneMatch(target -> wants(route, target))) {
                openOnly.add(noticeName(route));
            }
            routes.add(route);
        }
        if (extractedRoutes.isEmpty()) {
            List<SupplyTarget> all = units.stream().flatMap(unit -> unit.targets().stream())
                    .map(Target::reference).distinct().toList();
            routes.add(new Route(null, List.of(), all,
                    new Group(common.evidencePath(), List.of(), common.qualifications())));
        }
        return new LinkedRoutes(List.copyOf(routes), unmatched, openOnly);
    }

    /** 검토 안내에 쓸 경로 이름. 이름 없이 추출된 경로도 안내에 'null'로 보이지 않게 한다. */
    private static String noticeName(Route route) {
        if (route.name() == null) {
            return "이름 없는 경로";
        }
        return route.name();
    }

    /** 공급표가 대상을 나누지 않은 공급행. 신청자격을 갖춘 누구나 신청할 수 있는 행으로 본다. */
    static boolean open(Unit unit) {
        return unit.targets().stream().allMatch(Target::everyone);
    }

    /** 별도 신청자격 없이 공통 요건만 갖추면 되는 대상(표기 '일반' 등)인지. */
    static boolean general(Target target) {
        return GENERAL_TARGETS.contains(compact(target.label()));
    }

    /** 모집수가 있거나 모르는 공급대상 가운데 어느 경로도 가리키지 않는 대상. 같은 표기라도 신청 조건이 다르면 따로 센다. */
    List<Target> uncoveredTargets(List<Route> routes) {
        Map<String, Target> uncovered = new LinkedHashMap<>();
        units.stream().flatMap(unit -> unit.targets().stream())
                .filter(target -> target.supplyHouseholdCount() == null || target.supplyHouseholdCount() > 0)
                .filter(target -> !target.everyone() && routes.stream().noneMatch(route -> wants(route, target)))
                .forEach(target -> uncovered.putIfAbsent(target.key(), target));
        return List.copyOf(uncovered.values());
    }

    /**
     * 경로가 이 공급대상을 가리키는지. 워커가 이은 공급표 대상 키 가운데 하나라도 이 공고 공급표에 있으면 (표기, 신청 조건) 자연 키가
     * 같은 대상만 가리킨다. 같은 표기라도 신청 조건이 다르면 다른 대상이다. 키가 없거나 어느 키도 공급표에 없는 경로는 대상 이름으로
     * 맞춘다: 이전 워커의 추출, 보정에서 관리자가 표기·조건을 고친 대상이 그렇다.
     * 이름이 공급표의 어느 대상과도 맞지 않으면 분류({@link SupplyTargetGroup#linked})로 맞춘다(공급표 '신혼부부 예비신혼부부
     * 한부모가족' ↔ 경로 '신혼부부'). 이름이 맞는 대상이 있으면 분류로 넓히지 않는다(청년 소득(○) 경로를 청년 소득(×)에 잇지 않는다).
     * 이름·분류로 맞출 때도 다른 경로가 키로 가리킨 대상은 그 경로의 대상이라 잇지 않는다. 키 일부만 공급표에 있는 경로는 남은 키의
     * 대상을 이름으로도 잇지 않는다(그 대상은 공통 요건 경로를 받고 관리자에게 안내된다).
     */
    boolean wants(Route route, Target target) {
        if (keyed(route)) {
            return pointed(route, target);
        }
        if (extractedRoutes.stream().filter(this::keyed).anyMatch(other -> pointed(other, target))) {
            return false;
        }
        if (named(route)) {
            return sameTarget(targetNames(route), target.label());
        }
        return SupplyTargetGroup.linked(route.groups(), target.groups());
    }

    /**
     * 경로의 사람들이 이 주택형에 신청할 수 있는지. 공고가 주거약자용을 공급대상 이름이 아니라 주택형 이름에만 적으면('55AS (주거약자)')
     * 두 주택형의 대상이 같아 {@link #wants}로는 갈리지 않는다. 그런 공고에서 주거약자용 주택형은 주거약자용 경로만, 나머지 주택형은
     * 나머지 경로만 신청한다. 이 경로의 사람들이 그 주택형에 신청할 다른 경로(신혼부부 ↔ 주거약자용 신혼부부)를 뽑지 못했으면 빼지 않는다.
     * 빼면 신청할 수 있는 사람이 자기 경로를 찾지 못한다. 대상 이름이 이미 주거약자용을 나눴으면 그 이름을 따른다.
     */
    boolean accepts(Unit unit, Route route) {
        VulnerableHousing housing = vulnerableHousing(unit.typeLabel());
        if (housing == VulnerableHousing.UNKNOWN || vulnerable(route) == (housing == VulnerableHousing.ONLY)
                || dividedByTarget(unit) || units.stream().noneMatch(other -> !dividedByTarget(other)
                        && vulnerableHousing(other.typeLabel()) == VulnerableHousing.ONLY)) {
            return true;
        }
        List<Route> counterparts = extractedRoutes.stream().filter(other -> vulnerable(other) != vulnerable(route))
                .filter(other -> open(unit) || unit.targets().stream().anyMatch(target -> wants(other, target))).toList();
        return !covered(route, counterparts);
    }

    private static boolean dividedByTarget(Unit unit) {
        return unit.targets().stream().anyMatch(target -> target.groups().contains(SupplyTargetGroup.HOUSING_VULNERABLE));
    }

    /** 경로의 사람들이 모두 다른 경로(others)로 신청하는지. 분류가 주거약자뿐인 경로는 누구인지 나누지 않은 것이라 모두의 짝이다. */
    private static boolean covered(Route route, List<Route> others) {
        Set<SupplyTargetGroup> people = people(route);
        if (others.stream().anyMatch(other -> vulnerable(other) && people(other).isEmpty())) {
            return true;
        }
        if (people.isEmpty()) {
            return vulnerable(route) && !others.isEmpty();
        }
        return others.stream().flatMap(other -> people(other).stream()).collect(Collectors.toSet()).containsAll(people);
    }

    /** 주거약자 구분을 뺀 경로의 분류. */
    private static Set<SupplyTargetGroup> people(Route route) {
        return route.groups().stream().filter(group -> group != SupplyTargetGroup.HOUSING_VULNERABLE)
                .collect(Collectors.toSet());
    }

    private static boolean vulnerable(Route route) {
        return route.groups().contains(SupplyTargetGroup.HOUSING_VULNERABLE);
    }

    /** '주거약자용 신혼부부'처럼 주거약자이면서 다른 분류에도 드는 사람만 신청하는 경로인지. */
    static boolean vulnerableAmong(Route route) {
        return vulnerable(route) && !people(route).isEmpty();
    }

    /** 키가 없는 경로의 이름이 이 공고 공급표의 어느 대상과 맞는지. */
    private boolean named(Route route) {
        List<String> names = targetNames(route);
        return units.stream().flatMap(unit -> unit.targets().stream())
                .anyMatch(target -> sameTarget(names, target.label()));
    }

    private static boolean pointed(Route route, Target target) {
        return route.supplyTargetKeys().stream().anyMatch(wanted -> key(wanted).equals(target.key()));
    }

    private boolean keyed(Route route) {
        return route.supplyTargetKeys().stream().anyMatch(wanted -> units.stream()
                .flatMap(unit -> unit.targets().stream()).anyMatch(target -> key(wanted).equals(target.key())));
    }

    private static String key(SupplyTarget target) {
        return AnnouncementSupplyTarget.key(target.label(), target.applicationCondition());
    }

    /** 키가 없는 경로를 이을 공급대상 이름. 워커가 맞춘 이름이 없으면 경로 이름(목차 기호를 뗀)으로 맞춘다. */
    private static List<String> targetNames(Route route) {
        if (!route.supplyTargets().isEmpty() || route.name() == null) {
            return route.supplyTargets();
        }
        return List.of(displayName(route.name()));
    }

    /**
     * 워커가 공고문 공급표로 맞춘 이름과 수집·보정으로 저장한 이름은 표기가 다를 수 있다(공백, '신혼부부·한부모가족' ↔ '신혼부부·한부모').
     * 공백을 무시해 같거나, · 로 묶은 대상의 한 이름이 같으면(끝의 '가족'·'가구'·'계층'은 떼고 비교) 같은 대상으로 본다.
     * 앞머리만 같은 이름(신혼부부 ↔ 예비신혼부부)이나 괄호로 나눈 다른 대상(가군(일반) ↔ 가군(우선))은 잇지 않는다.
     */
    private static boolean sameTarget(Collection<String> wanted, String stored) {
        Set<String> keys = targetKeys(stored);
        return wanted.stream().anyMatch(name -> targetKeys(name).stream().anyMatch(keys::contains));
    }

    private static Set<String> targetKeys(String name) {
        Set<String> keys = new LinkedHashSet<>();
        if (name == null || name.isBlank()) {
            return keys;
        }
        keys.add(compact(name));
        for (String part : TARGET_SEPARATOR.split(displayName(name))) {
            String key = compact(part);
            if (!key.isEmpty()) {
                keys.add(key);
                String core = TARGET_SUFFIX.matcher(key).replaceFirst("");
                if (core.length() >= 2) {
                    keys.add(core);
                }
            }
        }
        return keys;
    }
}
