package com.toadzip.backend.eligibility.domain;

import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Requirement;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.RequirementKind;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.Unit;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 면적마다 다른 요건이 똑같이 걸리는 공급행 묶음. 공고문이 '(전용면적 60㎡ 이하) …120% 이하', '(전용면적 60㎡ 초과) …150% 이하'처럼 나눠
 * 적은 요건은 둘 다 만족하라는 뜻이 아니라 신청하는 집의 면적에 맞는 하나를 만족하라는 뜻이다.
 *
 * @param label 경로 이름에 붙일 면적. 묶음이 하나뿐이면 비어 있다
 * @param requirements 이 묶음에 걸리는 면적별 요건
 * @param undecided 공급행의 전용면적을 몰라 걸리는지 정하지 못한 면적별 요건
 * @param uncovered 판정하는 면적별 요건이 있는데 이 묶음의 면적에 걸리는 요건이 하나도 없는지. 기준이 없는 면적인지 읽지 못한 것인지 알 수 없다
 */
record AreaBand(String label, List<Unit> units, List<Requirement> requirements, List<Requirement> undecided,
        boolean uncovered) {

    private static final Pattern SCOPE = Pattern.compile("^\\((전용면적[^()]*)\\)");
    private static final Pattern BOUND = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(?:㎡|m2|m²|제곱미터)\\s*(이하|초과|미만|이상)");
    private static final String OTHER_AREA = "그 밖의 면적";
    private static final String UNKNOWN_AREA = "전용면적 확인 필요";
    private static final Pattern NAMED = Pattern.compile("(.+) \\((전용면적[^()]*|" + OTHER_AREA + ")\\)");
    private static final BigDecimal STEP = new BigDecimal("0.01");

    /** 면적별 요건에 따라 공급행을 나눈다. 면적별 요건이 없으면 모든 공급행이 한 묶음이다. */
    static List<AreaBand> split(List<Unit> units, List<Requirement> requirements) {
        List<Requirement> scoped = requirements.stream().filter(AreaBand::isScoped).toList();
        if (scoped.isEmpty()) {
            return List.of(new AreaBand("", units, List.of(), List.of(), false));
        }
        Map<List<Requirement>, List<Unit>> byRequirements = new LinkedHashMap<>();
        List<Unit> unknown = new ArrayList<>();
        for (Unit unit : units) {
            if (unit.exclusiveArea() == null || unit.exclusiveArea().signum() <= 0) {
                unknown.add(unit);
                continue;
            }
            List<Requirement> applied = scoped.stream().filter(requirement -> covers(requirement, unit.exclusiveArea()))
                    .toList();
            byRequirements.computeIfAbsent(applied, key -> new ArrayList<>()).add(unit);
        }
        boolean judged = scoped.stream().anyMatch(requirement -> requirement.kind() != RequirementKind.OTHER
                && requirement.kind() != RequirementKind.UNKNOWN);
        boolean single = byRequirements.size() + (unknown.isEmpty() ? 0 : 1) == 1;
        List<AreaBand> bands = new ArrayList<>();
        byRequirements.forEach((applied, covered) ->
                bands.add(new AreaBand(single ? "" : label(applied), covered, applied, List.of(),
                        judged && applied.isEmpty())));
        if (!unknown.isEmpty()) {
            bands.add(new AreaBand(single ? "" : UNKNOWN_AREA, unknown, List.of(), scoped, false));
        }
        return bands;
    }

    static boolean isScoped(Requirement requirement) {
        return !bounds(requirement).isEmpty();
    }

    /** 공급행이 없는 미리보기에서 면적별 요건을 모두 보이려고 쓰는, 면적 경계의 안팎 값. */
    static List<BigDecimal> samples(Stream<Requirement> requirements) {
        return requirements.flatMap(requirement -> bounds(requirement).stream()).map(Bound::area).distinct().sorted()
                .flatMap(area -> Stream.of(area.subtract(STEP), area, area.add(STEP))).toList();
    }

    String named(String pathLabel) {
        return label.isEmpty() ? pathLabel : pathLabel + " (" + label + ")";
    }

    /** 면적으로 나눈 경로의 이름을 경로 이름과 면적으로 되돌린다. 나누지 않은 경로는 면적이 비어 있다. */
    static NamedPath read(String pathLabel) {
        Matcher named = NAMED.matcher(pathLabel);
        return named.matches() ? new NamedPath(named.group(1), named.group(2)) : new NamedPath(pathLabel, "");
    }

    record NamedPath(String name, String area) {

        /** 안내에 적을, 이 경로로 신청하는 집. 면적으로 나누지 않은 경로는 비어 있다. */
        Optional<String> housing() {
            if (area.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(area.equals(UNKNOWN_AREA) ? "전용면적을 공고문에서 확인해야 하는 주택" : area + " 주택");
        }
    }

    private static String label(List<Requirement> applied) {
        if (applied.isEmpty()) {
            return OTHER_AREA;
        }
        return String.join(", ", applied.stream().map(requirement -> scope(requirement).orElseThrow()).distinct().toList());
    }

    private static boolean covers(Requirement requirement, BigDecimal area) {
        return bounds(requirement).stream().allMatch(bound -> bound.covers(area));
    }

    private static Optional<String> scope(Requirement requirement) {
        return scope(requirement.asWritten());
    }

    /** 문구 맨 앞에 적힌 면적: '(전용면적 60㎡ 이하) 해당 세대의 월평균소득이…'. */
    static Optional<String> scope(String written) {
        if (written == null) {
            return Optional.empty();
        }
        Matcher scope = SCOPE.matcher(written.strip());
        return scope.find() ? Optional.of(scope.group(1).strip()) : Optional.empty();
    }

    private static List<Bound> bounds(Requirement requirement) {
        return scope(requirement).map(text -> BOUND.matcher(text).results()
                .map(found -> new Bound(new BigDecimal(found.group(1)), found.group(2))).toList()).orElse(List.of());
    }

    private record Bound(BigDecimal area, String side) {
        private boolean covers(BigDecimal actual) {
            int compared = actual.compareTo(area);
            return switch (side) {
                case "이하" -> compared <= 0;
                case "미만" -> compared < 0;
                case "이상" -> compared >= 0;
                default -> compared > 0;
            };
        }
    }
}
