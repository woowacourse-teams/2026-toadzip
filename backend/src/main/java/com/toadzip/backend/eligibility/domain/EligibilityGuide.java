package com.toadzip.backend.eligibility.domain;

import static com.toadzip.backend.eligibility.domain.AnnouncementLabels.vulnerableHousing;
import static com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.UNLINKED_ITEM;

import com.toadzip.backend.eligibility.domain.AnnouncementLabels.VulnerableHousing;
import com.toadzip.backend.eligibility.domain.EligibilityContent.ApplicationOption;
import com.toadzip.backend.eligibility.domain.EligibilityContent.EligibilityPath;
import com.toadzip.backend.eligibility.domain.EligibilityContent.Evidence;
import com.toadzip.backend.eligibility.domain.EligibilityContent.Guidance;
import com.toadzip.backend.eligibility.domain.EligibilityContent.GuidanceKind;
import com.toadzip.backend.eligibility.domain.EligibilityContent.GuidanceTarget;
import com.toadzip.backend.eligibility.domain.EligibilityContent.PhysicalHousing;
import com.toadzip.backend.eligibility.domain.EligibilityContent.ProfileCheck;
import com.toadzip.backend.eligibility.domain.EligibilityContent.Qualification;
import com.toadzip.backend.eligibility.domain.EligibilityContent.SupplyTarget;
import com.toadzip.backend.eligibility.domain.EligibilityContent.SupplyUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 공개한 신청자격을 누구나 읽을 수 있는 말로 풀어 쓴 안내. 회원 입력과 견주거나 판정하지 않는다.
 * others는 공고 전체에 걸린 확인 항목이고 공급대상마다 되풀이하지 않는다. unlinked는 공고문에는 있지만 공급표의 어느 대상인지
 * 확인하지 못한 사람들이다. 이름과 확인 항목만 있다.
 */
public record EligibilityGuide(List<TargetApplicants> targets, List<Applicant> unlinked, List<String> others) {
    /** 대상별로 갈리지 않는 신청자격의 경로 이름. 누구를 부르는 이름이 아니라서 보이지 않는다. */
    static final String WHOLE_ANNOUNCEMENT = "신청자격";
    private static final String CONDITIONAL_NOTE = " (일부 사람에게만 걸리는 조건이에요. 공고문에서 확인해 주세요)";

    public EligibilityGuide {
        targets = List.copyOf(targets);
        unlinked = List.copyOf(unlinked);
        others = List.copyOf(others);
    }

    /**
     * 공급대상에 신청할 수 있는 사람들. supplyTargets는 공고 공급표의 대상을 가리키는 자연 키이고, 신청할 수 있는 사람이 똑같은
     * 대상은 한 항목에 모은다. 비어 있으면 대상을 정하지 않은 신청자격이라 여러 대상의 사람들이 섞여 있을 수 있다.
     */
    public record TargetApplicants(List<SupplyTarget> supplyTargets, List<Applicant> applicants) {
        public TargetApplicants {
            supplyTargets = List.copyOf(supplyTargets);
            applicants = List.copyOf(applicants);
        }
    }

    /**
     * 같은 조건으로 신청하는 사람들. names는 그 사람들을 부르는 이름(청년, 국가유공자 등)이고 하나에만 해당하면 된다. 공고가
     * 신청자격을 대상별로 나누지 않으면 비어 있다.
     * who는 나이·가족·주택처럼 어떤 사람인지, limits는 소득·자산·자동차의 상한, others는 판정하지 않아 공고문 문구 그대로 두는 조건이다.
     * who·limits·others는 모두 갖춰야 한다. page는 공고문에서 이 조건이 적힌 쪽이다.
     * unresolved는 신청 대상의 이름만 알고 누가 해당하는지는 정리하지 못했다는 뜻이다. 밝히지 않으면 누구나 신청할 수 있다고 읽힌다.
     */
    public record Applicant(List<String> names, List<String> who, List<Limit> limits, List<String> others, Integer page,
            boolean unresolved) {
        public Applicant {
            names = List.copyOf(names);
            who = List.copyOf(who);
            limits = List.copyOf(limits);
            others = List.copyOf(others);
        }

        private Applicant withNames(List<String> merged) {
            return new Applicant(merged, who, limits, others, page, unresolved);
        }

        private Applicant withWho(Stream<String> replaced) {
            return new Applicant(names, replaced.toList(), limits, others, page, unresolved);
        }

        /** 이름과 쪽만 다르고 조건이 같은지 가리는 키. */
        private List<Object> conditions() {
            return List.of(who, limits, others, unresolved);
        }
    }

    /** 숫자 상한 하나. text만 읽어도 뜻이 통하고, details는 더 궁금할 때 보는 설명이다. */
    public record Limit(String name, String text, List<String> details) {
        public Limit {
            details = List.copyOf(details);
        }
    }

    /** 공개한 신청자격 내용을 공급대상마다 풀어 쓴다. 순서는 공고문에서 읽은 순서다. */
    public static EligibilityGuide of(EligibilityContent content, Map<Long, IncomeStandard> standards,
            Map<String, String> regionNames) {
        Reader reader = new Reader(content, new PlainCondition(standards, regionNames));
        Map<List<SupplyTarget>, Set<String>> pathsByTarget = new LinkedHashMap<>();
        for (ApplicationOption option : content.options()) {
            List<List<SupplyTarget>> keys = option.supplyTargets().stream().map(List::of).toList();
            if (keys.isEmpty()) {
                keys = List.of(List.of());
            }
            keys.forEach(key ->
                    pathsByTarget.computeIfAbsent(key, ignored -> new LinkedHashSet<>()).add(option.pathId()));
        }
        Map<List<Applicant>, List<SupplyTarget>> targetsByApplicants = new LinkedHashMap<>();
        pathsByTarget.forEach((target, paths) ->
                targetsByApplicants.computeIfAbsent(reader.applicants(paths, target), ignored -> new ArrayList<>())
                        .addAll(target));
        return new EligibilityGuide(targetsByApplicants.entrySet().stream()
                .map(entry -> new TargetApplicants(entry.getValue(), entry.getKey())).toList(),
                reader.unlinked(), reader.announcementWide());
    }

    private static final class Reader {
        private final EligibilityContent content;
        private final PlainCondition plain;
        private final Map<String, EligibilityPath> paths;
        private final Map<String, Qualification> qualifications;
        private final Map<String, Evidence> evidences;
        private final Map<String, SupplyUnit> units;

        private Reader(EligibilityContent content, PlainCondition plain) {
            this.content = content;
            this.plain = plain;
            this.paths = byId(content.paths(), EligibilityPath::id);
            this.qualifications = byId(content.qualifications(), Qualification::id);
            this.evidences = byId(content.evidences(), Evidence::id);
            this.units = byId(content.supplyUnits(), SupplyUnit::id);
        }

        /** 법정 자격마다 나뉜 경로처럼 조건이 똑같은 경로는 이름만 모아 한 사람들로 보인다. */
        private List<Applicant> applicants(Set<String> pathIds, List<SupplyTarget> targets) {
            Map<List<Object>, Applicant> merged = new LinkedHashMap<>();
            for (EligibilityPath path : paths.values()) {
                if (pathIds.contains(path.id())) {
                    Applicant written = applicant(path, targets);
                    Applicant applicant = written.withWho(
                            Stream.concat(written.who().stream(), housingNote(path, targets).stream()));
                    merged.merge(applicant.conditions(), applicant, (first, next) -> first.withNames(
                            Stream.concat(first.names().stream(), next.names().stream()).distinct().toList()));
                }
            }
            return List.copyOf(merged.values());
        }

        /** 한 대상의 주택형 가운데 주거약자용이 섞여 있으면 이 경로가 어느 쪽에 신청하는지. 이름이 같은 대상이라 말하지 않으면 알 수 없다. */
        private Optional<String> housingNote(EligibilityPath path, List<SupplyTarget> targets) {
            Set<VulnerableHousing> offered = housings(targets, option -> true);
            if (!offered.containsAll(Set.of(VulnerableHousing.ONLY, VulnerableHousing.NONE))) {
                return Optional.empty();
            }
            Set<VulnerableHousing> applied = housings(targets, option -> option.pathId().equals(path.id()));
            if (applied.equals(Set.of(VulnerableHousing.ONLY))) {
                return Optional.of("주거약자용 주택형만 신청 가능");
            }
            return applied.contains(VulnerableHousing.NONE) && !applied.contains(VulnerableHousing.ONLY)
                    ? Optional.of("주거약자용 주택형은 신청 불가") : Optional.empty();
        }

        private Set<VulnerableHousing> housings(List<SupplyTarget> targets, Predicate<ApplicationOption> scope) {
            return content.options().stream().filter(scope)
                    .filter(option -> targets.isEmpty() ? option.supplyTargets().isEmpty()
                            : option.supplyTargets().containsAll(targets))
                    .map(option -> vulnerableHousing(typeLabel(units.get(option.supplyUnitId()))))
                    .collect(Collectors.toSet());
        }

        /** 단지 이름을 뺀 주택형 이름. 주택형 연결이 없는 단위만 단지 이름이 붙은 이름을 쓴다. */
        private static String typeLabel(SupplyUnit unit) {
            return unit.housingTypes().stream().map(PhysicalHousing::typeLabel).findFirst().orElse(unit.label());
        }

        private Applicant applicant(EligibilityPath path, List<SupplyTarget> targets) {
            Map<Boolean, List<ProfileCheck>> checks = Stream
                    .concat(path.checks().stream(), content.commonChecks().stream())
                    .collect(Collectors.partitioningBy(check -> check.appliesWhen() == null || check.acceptsOutside()));
            Predicate<GuidanceTarget> onPath = target -> path.id().equals(target.pathId());
            AreaBand.NamedPath label = AreaBand.read(path.label());
            List<String> names = label.name().equals(WHOLE_ANNOUNCEMENT) ? List.of() : List.of(plain.name(label.name()));
            // 국가유공자처럼 이름이 곧 자격이면 '…에 해당하는지' 항목은 이름과 같은 말이라 뺀다. 그 이름이 공급대상 이름을 되풀이할 뿐이고
            // 다른 항목도 없으면 누가 해당하는지 모르는 것이다.
            Map<Boolean, List<String>> items = items(onPath).collect(
                    Collectors.partitioningBy(item -> item.startsWith(ExtractedEligibilityDraft.MEMBERSHIP_CHECK)));
            boolean unresolved = items.get(false).isEmpty() && targets.stream()
                    .map(target -> ExtractedEligibilityDraft.membershipCheck(target.label()))
                    .anyMatch(items.get(true)::contains);
            // 일부에게만 걸리는 조건을 누구나 갖출 조건으로 적으면 신청할 수 있는 사람이 자신을 뺀다.
            Stream<String> conditional = checks.get(false).stream().map(check -> check.label() + CONDITIONAL_NOTE);
            // 면적은 이름마다 되풀이하지 않고 신청하는 집의 조건으로 한 번만 적는다.
            List<String> who = Stream.concat(label.housing().stream(), plain.who(checks.get(true)).stream()).toList();
            return new Applicant(names, who, plain.limits(checks.get(true)),
                    Stream.concat(conditional, items.get(false).stream()).distinct().toList(),
                    page(path, guidances(onPath)), unresolved);
        }

        private List<String> announcementWide() {
            return announcementItems().filter(item -> !UNLINKED_ITEM.matcher(item).matches()).toList();
        }

        /** 공고 전체 목록에 '경로 이름' 대상으로 섞여 있는 항목을 경로마다 모은다. */
        private List<Applicant> unlinked() {
            Map<String, List<String>> itemsByRoute = new LinkedHashMap<>();
            announcementItems().map(UNLINKED_ITEM::matcher).filter(Matcher::matches).forEach(item ->
                    itemsByRoute.computeIfAbsent(item.group("route"), ignored -> new ArrayList<>())
                            .add(item.group("item")));
            return itemsByRoute.entrySet().stream().map(entry -> new Applicant(List.of(plain.name(entry.getKey())),
                    List.of(), List.of(), entry.getValue().stream().map(plain::readable).distinct().toList(),
                    null, false))
                    .toList();
        }

        private Stream<String> announcementItems() {
            return items(target -> target.pathId() == null);
        }

        /** 이 범위에 걸린 확인 항목. 어느 주택에만 걸린 항목은 그 주택 이름을 앞에 적는다. */
        private Stream<String> items(Predicate<GuidanceTarget> scope) {
            return guidances(scope).stream().flatMap(guidance -> guidance.targets().stream().filter(scope)
                    .flatMap(target -> written(guidance).map(this::readable).map(item -> unitPrefix(target) + item)))
                    .distinct();
        }

        /** 이름이 앞에 붙은 항목은 이름을 뗀 뒤에 풀어 쓴다({@link #unlinked}). 먼저 풀면 누구의 자격인지 잃을 수 있다. */
        private String readable(String item) {
            return UNLINKED_ITEM.matcher(item).matches() ? item : plain.readable(item);
        }

        /** 관리자는 확인할 자격을 항목 없이 본문으로만 적을 수 있다. 자동 초안의 항목 없는 확인 안내는 내용이 없어 뺀다. */
        private static Stream<String> written(Guidance guidance) {
            return guidance.items().isEmpty() && guidance.kind() == GuidanceKind.REQUIRED_QUALIFICATION
                    ? Stream.of(guidance.body()) : guidance.items().stream();
        }

        private String unitPrefix(GuidanceTarget target) {
            return target.supplyUnitId() == null ? "" : units.get(target.supplyUnitId()).label() + ": ";
        }

        /** 신청자가 확인할 항목 가운데 이 범위에 걸린 것. 신청을 막는 이력과 접수 절차 안내는 신청자격이 아니라 넣지 않는다. */
        private List<Guidance> guidances(Predicate<GuidanceTarget> scope) {
            return content.guidances().stream()
                    .filter(guidance -> guidance.kind() == GuidanceKind.REQUIRED_CHECK
                            || guidance.kind() == GuidanceKind.REQUIRED_QUALIFICATION)
                    .filter(guidance -> guidance.targets().stream().anyMatch(scope)).toList();
        }

        /** 이 경로의 조건이 적힌 첫 쪽. 경로의 조건이 없으면 법정 자격, 확인 항목, 공통 조건의 차례로 찾는다. */
        private Integer page(EligibilityPath path, List<Guidance> guidances) {
            return Stream.of(
                            path.checks().stream().flatMap(check -> check.evidenceIds().stream()),
                            path.qualificationIds().stream().map(qualifications::get).filter(Objects::nonNull)
                                    .flatMap(qualification -> qualification.evidenceIds().stream()),
                            guidances.stream().flatMap(guidance -> guidance.evidenceIds().stream()),
                            content.commonChecks().stream().flatMap(check -> check.evidenceIds().stream()))
                    .flatMap(Function.identity()).map(evidences::get).filter(Objects::nonNull)
                    .map(Evidence::firstPage).findFirst().orElse(null);
        }

        private static <T> Map<String, T> byId(List<T> items, Function<T, String> id) {
            Map<String, T> result = new LinkedHashMap<>();
            items.forEach(item -> result.putIfAbsent(id.apply(item), item));
            return result;
        }
    }
}
