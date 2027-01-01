package com.toadzip.backend.eligibility.domain;

import static com.toadzip.backend.eligibility.domain.AnnouncementLabels.compact;
import static com.toadzip.backend.eligibility.domain.AnnouncementLabels.displayName;
import static com.toadzip.backend.eligibility.domain.AnnouncementLabels.targetCore;
import static com.toadzip.backend.eligibility.domain.ListedRequirementText.listedText;
import static com.toadzip.backend.eligibility.domain.ListedRequirementText.uncomputedAdjustmentText;

import com.toadzip.backend.announcement.supply.domain.AnnouncementSupplyTarget;
import com.toadzip.backend.announcement.supply.domain.SupplyTargetGroup;
import com.toadzip.backend.eligibility.domain.EligibilityContent.AccessMode;
import com.toadzip.backend.eligibility.domain.EligibilityContent.ApplicantKind;
import com.toadzip.backend.eligibility.domain.EligibilityContent.ApplicationOption;
import com.toadzip.backend.eligibility.domain.EligibilityContent.EligibilityPath;
import com.toadzip.backend.eligibility.domain.EligibilityContent.Evidence;
import com.toadzip.backend.eligibility.domain.EligibilityContent.Guidance;
import com.toadzip.backend.eligibility.domain.EligibilityContent.GuidanceKind;
import com.toadzip.backend.eligibility.domain.EligibilityContent.GuidanceTarget;
import com.toadzip.backend.eligibility.domain.EligibilityContent.Metadata;
import com.toadzip.backend.eligibility.domain.EligibilityContent.PathKind;
import com.toadzip.backend.eligibility.domain.EligibilityContent.PhysicalHousing;
import com.toadzip.backend.eligibility.domain.EligibilityContent.ProfileCheck;
import com.toadzip.backend.eligibility.domain.EligibilityContent.RecruitmentStatus;
import com.toadzip.backend.eligibility.domain.EligibilityContent.ReviewStatus;
import com.toadzip.backend.eligibility.domain.EligibilityContent.SourceDocument;
import com.toadzip.backend.eligibility.domain.EligibilityContent.SupplyTarget;
import com.toadzip.backend.eligibility.domain.EligibilityContent.SupplyUnit;
import com.toadzip.backend.eligibility.domain.EligibilityContent.TargetScope;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Adjustment;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Group;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Requirement;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.RequirementKind;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Route;
import com.toadzip.backend.eligibility.exception.EligibilityDraftUnavailableException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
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
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * AI 추출 신청자격과 PDF 보정을 적용한 공급행으로 신청자격을 만든다. 보정을 적용하면 곧바로 공개하므로(사용자 결정) 검토 완료(REVIEWED)로 만든다.
 * 일반 사용자가 받은 입력으로 '한번 지원해 볼 만한지'를 알 수 있는 수준까지만 판정한다(사용자 결정).
 * 조건으로 바꾼 요건만 판정하고, 그 밖의 요건(기타: 청약통장·세대원 등재·추천 등, 원문에서 문구를 찾지 못한 요건,
 * 자동 공개에서 원문 대조로 뜻을 확인하지 못한 요건, 비운 숫자·
 * 없는 소득 기준표·읽지 못한 지역·본인 소득처럼 바꾸지 못한 요건)은 판정을 막지 않는 '공고문에서 확인할 자격' 목록으로 근거와 함께 보인다.
 * 워커가 판정에 쓸 요건을 잃었다고 표시한 요건(UNRESOLVED: 경로를 나누지 못한 공고의 경로별 요건, 모델이 빠뜨린 요건)만
 * 판정을 막는 직접 확인으로 둔다. 목록으로 돌리면 남은 요건만으로 지원 가능이 되기 때문이다.
 * 출산자녀 가산은 원문의 비율로 출산자녀 수별 높아진 기준을 계산해 판정한다. 비율을 읽지 못한 출산자녀 가산과 맞벌이 가산은
 * 가산을 받을 수 있는 사람을 기본 기준을 넘어도 충족으로 보고, 알아볼 입력이 없는 가산(장애인 등)은 기본 기준으로 판정한다.
 * 계산하지 못한 가산만 목록에 알린다.
 * 공급표가 대상을 나누지 않은 공급행(대상이 없거나 "전체"뿐)에는 모든 경로를 잇는다. 워커가 경로에 맞출 대상 이름이 없기 때문이다.
 * 면적마다 다른 요건({@link AreaBand})이 있으면 경로를 면적으로 나누고, 공급행에는 그 면적의 요건만 건다.
 * 이어지는 경로가 없는 공급대상(표기 '일반' 등)은 공통 요건만 담은 경로를 받아, 그 대상의 사용자도 무주택 등 공통 요건으로 판정된다.
 */
public final class ExtractedEligibilityDraft {
    /** 경로 이름이 곧 자격이라 해당하는지 직접 확인해야 하는 항목의 앞머리. */
    static final String MEMBERSHIP_CHECK = "신청 대상 '";
    /** 어느 공급대상과도 잇지 못한 경로의 항목. 공고 전체 목록에 경로 이름을 앞에 붙여 둔다. */
    static final Pattern UNLINKED_ITEM = Pattern.compile("^'(?<route>.+?)' 대상 · (?<item>.+)$", Pattern.DOTALL);
    private static final String UNCOVERED_AREA = "이 면적의 주택에 적용되는 기준(공고문에서 확인)";
    private static final String DOCUMENT_ID = "pdf";
    private static final String SCOPE_NOTE = "공고문의 신청자격 장을 바탕으로 구조화했어요. 우선순위·배점·제출서류는 담지 않았어요.";
    private static final String EVERYONE = "전체";

    private static final Pattern DANGLING_REFERENCE = Pattern.compile(
            "(?:아래|다음)(?:의|와 같은)?\\s*(?:어느|각\\s*[호목]|중\\s*하나|사항|요건|경우)");
    private static final Pattern WIDENING = Pattern.compile("가능|신청할\\s*수\\s*있");
    private static final Pattern RESTRICTING = Pattern.compile("불가|없|제외|제한|아니");
    /** 유형의 뜻을 적은 요건("신생아 가구 : 2년 이내 출산한 자녀가 있는 가구")의 이름 부분. */
    private static final Pattern DEFINED_NAME = Pattern.compile("^([^:：]{2,30})[:：]");
    /** UNRESOLVED 전의 워커가 같은 자리에 OTHER로 둔 문구. 다시 추출하지 않은 결과도 목록으로 새지 않게 판정을 막는다. */
    private static final Set<String> EARLIER_UNRESOLVED_TEXTS = Set.of(
            "모델 응답에서 빠진 요건이 있습니다. 공고문에서 신청자격을 확인해 주세요.",
            "신청 대상마다 다른 요건이 있습니다. 공고문에서 신청자격을 확인해 주세요.");

    /**
     * 추출 PDF와 그 공고의 현재 공급행. incomeTables는 "기준표 종류:연도" → 기준표 ID다.
     * judged는 근거 경로(eligibility.targets[0].requirements[1])로 그 요건을 판정에 써도 되는지다. 관리자 보정은 모든 요건을 쓰고,
     * 자동 공개는 원문 대조로 뜻을 확인하지 못한 요건을 판정하지 않고 '공고문에서 확인할 자격' 목록으로 둔다.
     */
    public record Source(
            LocalDate referenceDate,
            Document document,
            List<Unit> units,
            ExtractedEligibility eligibility,
            Map<String, Long> incomeTables,
            Function<String, List<String>> regionCodes,
            Predicate<String> judged) {

        /** 모든 요건을 판정에 쓰는 관리자 보정·미리보기용. */
        public Source(LocalDate referenceDate, Document document, List<Unit> units, ExtractedEligibility eligibility,
                Map<String, Long> incomeTables, Function<String, List<String>> regionCodes) {
            this(referenceDate, document, units, eligibility, incomeTables, regionCodes, path -> true);
        }
    }

    public record Document(String fileName, String downloadUrl, int pageCount, String sha256) {}

    /**
     * 관리자가 빼지 않은 공급행 하나. key는 신청 단위 ID(unit-{key})의 끝으로 정본 공급행 ID다. targets는 그 행의 공급대상이다.
     */
    public record Unit(
            String key,
            String complexLabel,
            String typeLabel,
            BigDecimal exclusiveArea,
            Long housingComplexId,
            Long housingTypeId,
            String rentalType,
            List<String> regionCodes,
            List<Target> targets,
            Integer supplyHouseholdCount) {

        /** 공급행 세대수를 모르는 경우. 공고 공급표의 행은 대상 칸을 늘 가져 대상별 수로 모집 여부를 본다. */
        public Unit(String key, String complexLabel, String typeLabel, BigDecimal exclusiveArea, Long housingComplexId,
                Long housingTypeId, String rentalType, List<String> regionCodes, List<Target> targets) {
            this(key, complexLabel, typeLabel, exclusiveArea, housingComplexId, housingTypeId, rentalType, regionCodes,
                    targets, null);
        }
    }

    /**
     * 공급행의 공급대상 하나. (표기, 신청 조건)이 공고 안의 대상 자연 키({@link AnnouncementSupplyTarget#key})다. groups는 공급대상
     * 분류다.
     */
    public record Target(String label, String applicationCondition, List<SupplyTargetGroup> groups,
            Integer supplyHouseholdCount) {
        public Target {
            applicationCondition = Objects.requireNonNullElse(applicationCondition, "");
            groups = groups == null ? List.of() : List.copyOf(groups);
        }

        /** 분류가 없는 대상. */
        public Target(String label, String applicationCondition, Integer supplyHouseholdCount) {
            this(label, applicationCondition, List.of(), supplyHouseholdCount);
        }

        /** 신청 조건과 분류가 없는 대상. */
        public Target(String label, Integer supplyHouseholdCount) {
            this(label, "", supplyHouseholdCount);
        }

        String key() {
            return AnnouncementSupplyTarget.key(label, applicationCondition);
        }

        SupplyTarget reference() {
            return new SupplyTarget(label.strip(), applicationCondition.strip());
        }

        boolean everyone() {
            return EVERYONE.equals(compact(label));
        }
    }

    private final Source source;
    private final Map<String, String> evidenceIds = new LinkedHashMap<>();
    private final List<Evidence> evidences = new ArrayList<>();
    private final List<Guidance> guidances = new ArrayList<>();
    private final List<EligibilityContent.Qualification> qualifications = new ArrayList<>();
    private final Requirement.Catalogs catalogs;
    private final RouteTargets routeTargets;
    private final RuleAdjustments ruleAdjustments;

    private ExtractedEligibilityDraft(Source source) {
        this.source = source;
        this.catalogs = new Requirement.Catalogs(source.incomeTables(), source.regionCodes());
        this.routeTargets = new RouteTargets(source.units(), source.eligibility().routes());
        this.ruleAdjustments = new RuleAdjustments(source.referenceDate());
        source.eligibility().quotes().forEach((path, quote) -> {
            String id = "ev-" + (evidences.size() + 1);
            int page = Math.min(Math.max(quote.page(), 1), source.document().pageCount());
            evidences.add(new Evidence(id, DOCUMENT_ID, page, page, path, quote.quote()));
            evidenceIds.put(path, id);
        });
    }

    /** 초안 내용과, 관리자가 검토할 때 알아야 할 안내(잇지 못한 경로·경로가 없는 공급대상). 안내는 공개 내용에 넣지 않는다. */
    public record Draft(EligibilityContent content, List<String> notices) {}

    public static Draft build(Source source) {
        return new ExtractedEligibilityDraft(source).content();
    }

    /**
     * 보정 적용 전 미리보기. 아직 공급행이 없으므로 대상 구분이 없는 공급행 하나에 모든 경로를 이어 변환 결과(조건·직접 확인·목록)만 보인다.
     * source.units()는 쓰지 않는다. 저장하지 않으므로 공급행 연결 안내는 돌려주지 않는다.
     */
    public static EligibilityContent preview(Source source) {
        Stream<Requirement> requirements = Stream.concat(source.eligibility().common().requirements().stream(),
                source.eligibility().routes().stream().flatMap(route -> route.group().requirements().stream()));
        List<BigDecimal> areas = new ArrayList<>(AreaBand.samples(requirements));
        if (areas.isEmpty()) {
            areas.add(null);
        }
        List<Unit> units = IntStream.range(0, areas.size()).mapToObj(index -> new Unit(Integer.toString(index), "미리보기",
                null, areas.get(index), null, null, null, List.of(), List.of(new Target(EVERYONE, null)))).toList();
        return build(new Source(source.referenceDate(), source.document(), units, source.eligibility(),
                source.incomeTables(), source.regionCodes())).content();
    }

    static String membershipCheck(String name) {
        return MEMBERSHIP_CHECK + displayName(name) + "'에 해당하는지";
    }

    /** 출산자녀 가산 원문에서 출산자녀 수별 가산 비율을 읽는다. 읽는 법은 가산 반영(RuleAdjustments)이 갖고 있다. */
    public static Map<Integer, Integer> childbirthPercents(String asWritten) {
        return RuleAdjustments.childbirthPercents(asWritten);
    }

    private Draft content() {
        if (evidences.isEmpty()) {
            throw new EligibilityDraftUnavailableException("추출 결과에 신청자격 근거가 없어 초안을 만들 수 없습니다.");
        }
        String classification = evidences.getFirst().id();
        RouteTargets.LinkedRoutes linked = routeTargets.routes(source.eligibility().common());
        List<Route> routes = linked.routes();
        List<String> unmatched = new ArrayList<>(linked.unmatched());
        List<String> openOnly = new ArrayList<>(linked.openOnly());
        Scope common = new Scope("common", new GuidanceTarget(TargetScope.ANNOUNCEMENT, null, null),
                source.eligibility().common().evidencePath(), List.of());
        List<Requirement> commonRequirements = source.eligibility().common().requirements();
        List<Requirement> commonByArea = commonRequirements.stream().filter(AreaBand::isScoped).toList();
        List<ProfileCheck> commonChecks = checks(commonRequirements.stream()
                .filter(requirement -> !AreaBand.isScoped(requirement)).toList(), null, common, List.of());
        List<String> commonQualifications = names(source.eligibility().common().qualifications());
        if (!routes.isEmpty() && !commonQualifications.isEmpty()) {
            common.direct.add("다음 자격 중 하나: " + String.join(", ", commonQualifications));
        }
        List<SupplyUnit> units = new ArrayList<>();
        List<EligibilityPath> paths = new ArrayList<>();
        List<String> fullLabels = new ArrayList<>();
        List<ApplicationOption> options = new ArrayList<>();
        List<Scope> scopes = new ArrayList<>();
        List<String> withoutHousing = new ArrayList<>();
        for (Route route : routes) {
            Predicate<Target> wanted = target -> routeTargets.wants(route, target);
            List<String> unconnected = new ArrayList<>();
            for (Alternative alternative : alternatives(route, routes.size() == 1 && route.name() == null)) {
                boolean linkedAny = false;
                for (AreaBand band : AreaBand.split(acceptedUnits(route), Stream.concat(commonByArea.stream(),
                        route.group().requirements().stream()).toList())) {
                    String pathId = "path-" + (paths.size() + 1);
                    List<ApplicationOption> connected = options(pathId, band.units()::contains, wanted);
                    if (connected.isEmpty()) {
                        continue;
                    }
                    linkedAny = true;
                    Scope scope = new Scope(pathId, new GuidanceTarget(TargetScope.PATH, pathId, null),
                            route.group().evidencePath(), common.listed);
                    List<ProfileCheck> checks = new ArrayList<>(checks(route.group().requirements().stream()
                            .filter(requirement -> !AreaBand.isScoped(requirement)
                                    || band.requirements().contains(requirement)).toList(),
                            route.name(), scope, commonChecks));
                    if (route.name() != null && checks.isEmpty() && alternative.qualificationIds().isEmpty()
                            && scope.direct.isEmpty()) {
                        // 경로 이름이 곧 자격인데 요건을 하나도 못 뽑은 경로다. 공통 조건만으로 지원 가능이 되지 않게 직접 확인을 둔다.
                        scope.direct.add(membershipCheck(route.name()));
                    }
                    Scope areaScope = areaScope(scope, common);
                    checks.addAll(areaChecks(band, commonByArea, areaScope, commonChecks));
                    paths.add(new EligibilityPath(pathId, limit(band.named(alternative.label()), 300),
                            PathKind.APPLICATION, checks, alternative.qualificationIds()));
                    fullLabels.add(limit(band.named(alternative.fullLabel()), 300));
                    options.addAll(connected);
                    scopes.add(scope);
                    scopes.add(areaScope);
                }
                if (!linkedAny) {
                    unconnected.add(alternative.label());
                }
            }
            if (unconnected.isEmpty()) {
                continue;
            }
            // 대상은 맞지만 이번에 모집하는 주택형이 모두 주거약자용이면(또는 모두 아니면) 이 경로로는 신청할 수 없다. 자격 목록에도 두지 않는다.
            if (!options("unconnected", unit -> true, wanted).isEmpty()) {
                withoutHousing.addAll(unconnected);
                continue;
            }
            unmatched.addAll(unconnected);
            listUnmatched(route, common);
        }
        // 경로를 하나도 잇지 못했어도(대상 이름이 어긋남) 대상마다 공통 요건 경로를 두고 대상에 해당하는지는 직접 확인으로 둔다.
        // 신청자격을 공개하지 않은 채 검수를 기다리게 하지 않는다. 어긋난 이름은 아래 안내로 남는다.
        List<Target> uncovered = routeTargets.uncoveredTargets(routes);
        for (Target target : uncovered) {
            // 이어지는 경로가 없는 대상(표기 '일반' 등)도 공고 전체의 공통 요건(무주택세대구성원·소득·자산 등)으로 판정한다.
            // 빠뜨리면 그 대상의 사용자는 다른 대상의 경로로만 판정되어 공고 전체가 미충족으로 보인다.
            for (AreaBand band : AreaBand.split(source.units(), commonByArea)) {
                String pathId = "path-" + (paths.size() + 1);
                List<ApplicationOption> connected = options(pathId, band.units()::contains,
                        stored -> stored.key().equals(target.key()));
                if (connected.isEmpty()) {
                    continue;
                }
                Scope scope = new Scope(pathId, new GuidanceTarget(TargetScope.PATH, pathId, null),
                        source.eligibility().common().evidencePath(), common.listed);
                if (!RouteTargets.general(target)) {
                    scope.direct.add(membershipCheck(target.label()));
                }
                Scope areaScope = areaScope(scope, common);
                paths.add(new EligibilityPath(pathId, limit(band.named(displayName(target.label())), 300),
                        PathKind.APPLICATION, areaChecks(band, commonByArea, areaScope, commonChecks), List.of()));
                fullLabels.add(limit(band.named(String.join(" · ", nonBlank(displayName(target.label()),
                        target.applicationCondition()))), 300));
                options.addAll(connected);
                scopes.add(scope);
                scopes.add(areaScope);
            }
        }
        paths = distinctLabels(paths, fullLabels);
        if (paths.isEmpty()) {
            throw new EligibilityDraftUnavailableException("공급대상과 이어지는 신청자격 경로가 없어 초안을 만들 수 없습니다. 공급정보 보정을 먼저 적용해 공급대상 이름을 공고문과 맞춘 뒤 다시 만들어 주세요.");
        }
        Set<String> usedUnits = new LinkedHashSet<>(options.stream().map(ApplicationOption::supplyUnitId).toList());
        for (Unit unit : source.units()) {
            if (usedUnits.contains(unitId(unit))) {
                units.add(supplyUnit(unit));
            }
        }
        guidances.addAll(common.guidances());
        scopes.forEach(scope -> guidances.addAll(scope.guidances()));
        exclusions();
        List<String> notices = new ArrayList<>();
        long open = source.units().stream().filter(unit -> usedUnits.contains(unitId(unit)))
                .filter(RouteTargets::open).count();
        if (open > 0 && !source.eligibility().routes().isEmpty()) {
            notices.add("공급대상 구분이 없는 공급행 " + open + "개에는 모든 신청자격 경로를 이었습니다. "
                    + "경로마다 신청할 수 있는 공급행이 맞는지 확인해 주세요.");
        }
        List<String> acrossTiers = routeTargets.acrossTiers(routes);
        if (!acrossTiers.isEmpty()) {
            notices.add("임대료 구분을 가리지 못해 모든 구분에 이은 신청자격 경로: " + String.join(", ", acrossTiers)
                    + ". 정해진 구분에만 신청할 수 있는 경로가 있는지 공고문에서 확인해 주세요.");
        }
        openOnly.removeAll(unmatched);
        if (!openOnly.isEmpty()) {
            notices.add("공급대상을 나눈 공급행에는 잇지 못한 신청자격 경로: " + String.join(", ", openOnly));
        }
        if (!unmatched.isEmpty()) {
            notices.add("공급대상과 잇지 못한 신청자격 경로: " + String.join(", ", unmatched));
        }
        if (!withoutHousing.isEmpty()) {
            notices.add("모집하는 주택형에 신청할 수 없어 넣지 않은 신청자격 경로: " + String.join(", ", withoutHousing)
                    + ". 주거약자용 주택형을 바르게 나눴는지 공고문에서 확인해 주세요.");
        }
        if (!uncovered.isEmpty()) {
            List<String> labels = uncovered.stream().map(Target::label).distinct().toList();
            notices.add("신청자격 경로가 없는 공급대상(" + String.join(", ", labels)
                    + ")에는 공통 요건만 담은 경로를 두었습니다. 공고문을 확인해 주세요.");
        }
        // scopeNote는 사용자 공고 상세에 그대로 보이고 비울 수 없으므로, AI 초안 안내 대신 사용자에게도 맞는 범위 설명을 둔다.
        EligibilityContent content = new EligibilityContent(
                new Metadata(source.referenceDate(), ApplicantKind.INDIVIDUAL, AccessMode.APPLICATION_ROUTES,
                        ReviewStatus.REVIEWED, classification, SCOPE_NOTE),
                List.of(new SourceDocument(DOCUMENT_ID, source.document().fileName(), source.document().downloadUrl(),
                        source.document().pageCount(), source.document().sha256())),
                evidences, units, paths, options, guidances, List.of(), List.of(), List.of(), commonChecks,
                usedQualifications(paths));
        return new Draft(content, List.copyOf(notices));
    }

    private List<Unit> acceptedUnits(Route route) {
        return source.units().stream().filter(unit -> routeTargets.accepts(unit, route)).toList();
    }

    /** 공통 요건 가운데 면적마다 다른 것은 경로마다 다르게 걸리므로 경로 안내로 둔다. 근거는 공통 요건의 것이다. */
    private Scope areaScope(Scope path, Scope common) {
        return new Scope(path.id + "-area", path.target, common.evidencePath, common.listed);
    }

    private List<ProfileCheck> areaChecks(AreaBand band, List<Requirement> commonByArea, Scope scope,
            List<ProfileCheck> inherited) {
        // 공급행의 면적을 모르면 어느 기준이 걸리는지 알 수 없다. 지원 가능으로 확정하지 않게 직접 확인으로 둔다.
        band.undecided().forEach(requirement -> scope.direct.add(
                firstText(requirement.asWritten(), writtenKind(requirement))));
        if (band.uncovered()) {
            scope.direct.add(UNCOVERED_AREA);
        }
        return checks(commonByArea.stream().filter(band.requirements()::contains).toList(), null, scope, inherited);
    }

    /** label은 사용자 탭에 보이는 짧은 이름, fullLabel은 같은 짧은 이름이 여러 경로에 생길 때 쓰는 '경로 · 자격' 이름이다. */
    private record Alternative(String label, String fullLabel, List<String> qualificationIds) {}

    /**
     * 한 묶음의 직접 확인 자격은 그중 하나만 갖추면 되므로 자격마다 경로를 나눈다. 탭 이름은 자격 이름만 쓰고
     * ('마. 북한이탈주민 · 북한이탈주민' 대신 '북한이탈주민'), 공고문 목차 기호('가.', '1)', '(나)', '①')는 뗀다.
     */
    private List<Alternative> alternatives(Route route, boolean announcementWide) {
        String base = route.name() == null ? EligibilityGuide.WHOLE_ANNOUNCEMENT : displayName(route.name());
        if (route.group().qualifications().isEmpty()) {
            return List.of(new Alternative(limit(base, 300), limit(base, 300), List.of()));
        }
        List<Alternative> result = new ArrayList<>();
        for (ExtractedEligibility.Qualification qualification : route.group().qualifications()) {
            String id = "qual-" + (qualifications.size() + 1);
            List<String> evidence = evidence(qualification.evidencePath(), route.group().evidencePath());
            qualifications.add(new EligibilityContent.Qualification(id, limit(qualification.exactName(), 300),
                    blankToNull(qualification.legalBasis()),
                    limit(firstText(qualification.conditionsAsWritten(), qualification.exactName()), 10000),
                    List.of(), evidence));
            String name = displayName(qualification.exactName());
            String full = announcementWide || compact(base).equals(compact(name)) ? name : base + " · " + name;
            // '주거약자용 신혼부부'의 고령자는 신혼부부이면서 고령자인 사람이다. 자격만 적으면 고령자면 신청할 수 있다고 읽힌다.
            result.add(new Alternative(limit(RouteTargets.vulnerableAmong(route) ? full : name, 300), limit(full, 300),
                    List.of(id)));
        }
        return result;
    }

    /** 경로를 받는(accepting) 단위마다 잇는다. 선택지는 이은 공급대상(대상 구분이 없는 행은 그 행의 '전체' 대상)을 자연 키로 가리킨다. */
    private List<ApplicationOption> options(String pathId, Predicate<Unit> accepting, Predicate<Target> wanted) {
        List<ApplicationOption> options = new ArrayList<>();
        for (Unit unit : source.units().stream().filter(accepting).toList()) {
            boolean open = RouteTargets.open(unit);
            List<Target> matched = open ? unit.targets() : unit.targets().stream().filter(wanted).toList();
            if (matched.isEmpty() && !open) {
                continue;
            }
            // 대상을 나누지 않은 공급행은 공급행 세대수가 있으면 이번 공고에서 모집하는 주택형이다.
            boolean undivided = unit.targets().isEmpty();
            boolean recruiting = undivided
                    ? unit.supplyHouseholdCount() != null && unit.supplyHouseholdCount() > 0
                    : matched.stream().anyMatch(target -> target.supplyHouseholdCount() != null
                            && target.supplyHouseholdCount() > 0);
            boolean unknown = undivided
                    ? unit.supplyHouseholdCount() == null
                    : matched.isEmpty() || matched.stream().anyMatch(target -> target.supplyHouseholdCount() == null);
            if (!recruiting && !unknown) {
                continue;
            }
            options.add(new ApplicationOption(pathId + "-" + unitId(unit), unitId(unit), pathId,
                    recruiting ? RecruitmentStatus.RECRUITING : RecruitmentStatus.UNKNOWN,
                    matched.stream().map(Target::reference).distinct().toList()));
        }
        return options;
    }

    private SupplyUnit supplyUnit(Unit unit) {
        String label = limit(String.join(" ", nonBlank(unit.complexLabel(), unit.typeLabel())), 300);
        // 전용면적이나 임대유형을 모르면 물리 주택형 연결은 두지 않는다(검증기가 두 값을 요구한다).
        List<PhysicalHousing> housing = unit.exclusiveArea() == null || unit.exclusiveArea().signum() <= 0
                || unit.rentalType() == null
                ? List.of()
                : List.of(new PhysicalHousing("housing-" + unit.key(), limit(firstText(unit.complexLabel(), label), 300),
                        limit(firstText(unit.typeLabel(), label), 100), unit.rentalType(), unit.exclusiveArea(),
                        unit.housingComplexId(), unit.housingTypeId()));
        return new SupplyUnit(unitId(unit), label, housing, unit.regionCodes().stream().distinct().toList());
    }

    private static String unitId(Unit unit) {
        return "unit-" + unit.key();
    }

    /** 범위(공고 전체 또는 경로)의 조건과, 조건으로 바꾸지 못한 요건을 모은 안내. */
    private final class Scope {
        private final String id;
        private final GuidanceTarget target;
        private final String evidencePath;
        /** 공고 전체 목록에 이미 보이는 항목. 경로 목록에 같은 말을 다시 두지 않는다. */
        private final List<String> listedForAll;
        /** 판정을 막는 직접 확인 항목. */
        private final List<String> direct = new ArrayList<>();
        /** 판정을 막지 않고 목록으로만 보이는 항목과 그 근거 ID. */
        private final List<String> listed = new ArrayList<>();
        private final Set<String> listedEvidence = new LinkedHashSet<>();
        private boolean referenced;

        private Scope(String id, GuidanceTarget target, String evidencePath, List<String> listedForAll) {
            this.id = id;
            this.target = target;
            this.evidencePath = evidencePath;
            this.listedForAll = listedForAll;
        }

        /** 가산·가족 정보 등으로 조건을 자동 판정하지 못할 때 넘기는 안내(검증기는 REQUIRED_CHECK를 요구한다). */
        private String fallbackId() {
            referenced = true;
            return "check-" + id;
        }

        private void list(String item, String evidenceId) {
            if (listedForAll.contains(item)) {
                return;
            }
            // "아래의 어느 하나에 해당하는 경우에는 … 신청 가능"처럼 가리키는 내용이 빠진 채 자격을 넓히기만 하는 조각은
            // 읽어도 알 수 없고 빠져도 사용자가 손해 보지 않아 보이지 않는다. 신청을 막는 조각("… 신청할 수 없습니다")은 남긴다.
            if (item.length() <= 80 && DANGLING_REFERENCE.matcher(item).find() && WIDENING.matcher(item).find()
                    && !RESTRICTING.matcher(item).find()) {
                return;
            }
            listed.add(item);
            if (evidenceId != null) {
                listedEvidence.add(evidenceId);
            }
        }

        /**
         * 직접 확인 항목은 필수 확인 자격(REQUIRED_QUALIFICATION)으로 둔다. 판정기는 이 안내가 걸린 선택지를 지원 가능으로
         * 확정하지 않는다. 목록 항목은 조건에 연결하지 않은 REQUIRED_CHECK로 둔다. 판정기는 이 안내를 판정에 넣지 않고
         * 신청 전 확인 안내로만 돌려준다.
         */
        private List<Guidance> guidances() {
            List<Guidance> result = new ArrayList<>();
            if (referenced) {
                result.add(new Guidance("check-" + id, GuidanceKind.REQUIRED_CHECK, "공고문에서 확인할 기준",
                        "입력한 정보만으로는 비교하기 어려운 조건이에요. 내 경우의 기준은 공고문에서 확인해 주세요.",
                        List.of(), List.of(target),
                        evidence(null, evidencePath)));
            }
            if (!direct.isEmpty()) {
                List<String> items = direct.stream().map(item -> limit(item, 2000)).distinct().limit(100).toList();
                result.add(new Guidance("direct-" + id, GuidanceKind.REQUIRED_QUALIFICATION, "공고문에서 확인해야 하는 신청자격",
                        "입력한 정보로는 판단할 수 없는 자격이에요. 해당하는지 공고문에서 확인해 주세요.", items, List.of(target),
                        evidence(null, evidencePath)));
            }
            if (!listed.isEmpty()) {
                List<String> items = listed.stream().map(item -> limit(item, 2000)).distinct().limit(100).toList();
                List<String> evidence = listedEvidence.isEmpty() ? evidence(null, evidencePath)
                        : List.copyOf(listedEvidence);
                result.add(new Guidance("list-" + id, GuidanceKind.REQUIRED_CHECK, "신청 전에 확인할 자격",
                        "판정에 넣지 않은 자격이에요. 신청 전에 공고문에서 확인해 주세요.", items, List.of(target),
                        evidence));
            }
            return result;
        }
    }

    /**
     * 어느 공급대상과도 잇지 못한 경로의 요건·자격. 판정하지 않지만 사용자 화면에서 사라지지 않게 공고 전체의
     * '신청 전에 확인할 자격' 목록으로 둔다. 잇지 못한 경로 이름은 검토 안내로도 남는다.
     */
    private void listUnmatched(Route route, Scope common) {
        String prefix = "'" + displayName(firstText(route.name(), "이름 없는 신청 대상")) + "' 대상 · ";
        for (Requirement requirement : route.group().requirements()) {
            common.list(prefix + listedText(requirement, requirement.rule(catalogs).orElse(null),
                            firstText(requirement.asWritten(), writtenKind(requirement))),
                    evidenceIds.get(requirement.evidencePath()));
        }
        for (ExtractedEligibility.Qualification qualification : route.group().qualifications()) {
            common.list(prefix + qualification.exactName(), evidenceIds.get(qualification.evidencePath()));
        }
    }

    /** 판정하지 않고 목록으로 보일 요건. rule은 원문 대조 없이 바꿔 본 판정 조건으로, 같은 조건을 이미 판정하면 목록에서 뺀다. */
    private record Unjudged(ProfileRule rule, String text, String evidenceId) {}

    /**
     * 입력으로 판정하지 못하는 요건이 경로 이름의 뜻을 적은 것인지. '유자녀 혼인가구'의 "혼인가구 : 공고일 현재 혼인한 가구"처럼 이름의
     * 일부를 풀어 쓴 것도 든다. 이 요건을 목록으로만 두면 그 유형이 아닌 사람도 소득·자산만으로 지원 가능이 된다.
     */
    private static boolean definesRoute(Requirement requirement, String routeName) {
        if (requirement.kind() != RequirementKind.OTHER || routeName == null || requirement.asWritten() == null) {
            return false;
        }
        Matcher name = DEFINED_NAME.matcher(displayName(requirement.asWritten()));
        return name.find() && compact(routeName).contains(targetCore(name.group(1)));
    }

    /**
     * routeName은 요건이 든 경로의 이름이고 공통 요건이면 null이다. inherited는 이 범위보다 먼저 모든 경로에 적용되는 조건(공통 조건)이다.
     * 같은 판정 조건은 다시 두지 않는다.
     */
    private List<ProfileCheck> checks(List<Requirement> requirements, String routeName, Scope scope,
            List<ProfileCheck> inherited) {
        List<ProfileCheck> checks = new ArrayList<>();
        List<Unjudged> unjudged = new ArrayList<>();
        for (Requirement requirement : requirements) {
            String text = firstText(requirement.asWritten(), writtenKind(requirement));
            String evidence = evidenceIds.get(requirement.evidencePath());
            // 워커가 판정에 쓸 요건을 잃은 자리(UNRESOLVED)와 유형의 뜻을 적은 요건은 판정을 막는 직접 확인으로 둔다.
            if (requirement.kind() == RequirementKind.UNRESOLVED || requirement.kind() == RequirementKind.OTHER
                    && EARLIER_UNRESOLVED_TEXTS.contains(requirement.asWritten()) || definesRoute(requirement, routeName)) {
                scope.direct.add(text);
                continue;
            }
            Optional<ProfileRule> rule = Optional.empty();
            if (evidence != null && source.judged().test(requirement.evidencePath())) {
                rule = requirement.rule(catalogs);
            }
            if (rule.isEmpty()) {
                // 원문에서 문구를 찾지 못했거나, 원문 대조로 뜻을 확인하지 못했거나, 입력으로 판정할 수 없거나, 조건으로 바꾸지 못한 요건이다.
                // 문구는 가산 전 기본 조건으로 쓰고(가산은 문구에 따로 적는다), 중복 비교는 가산까지 넣은 조건으로 한다.
                Optional<ProfileRule> base = requirement.rule(catalogs);
                ProfileRule candidate = base.map(found -> ruleAdjustments.withAdjustments(found,
                        requirement.adjustments(), new ArrayList<>())).orElse(null);
                unjudged.add(new Unjudged(candidate, listedText(requirement, base.orElse(null), text), evidence));
                continue;
            }
            List<Adjustment> uncomputed = new ArrayList<>();
            ProfileRule judged = ruleAdjustments.withAdjustments(rule.get(), requirement.adjustments(), uncomputed);
            boolean acceptsOutside = requirement.kind() == RequirementKind.AGE && !uncomputed.isEmpty();
            if (!uncomputed.isEmpty() && !acceptsOutside) {
                // 높아지는 기준을 계산하지 못한 가산만 알린다. 자산·자동차처럼 같은 원문 문구를 쓰는 요건도 구분되게 어느 기준인지 밝힌다.
                scope.list(uncomputedAdjustmentText(requirement, uncomputed), evidence);
            }
            // 판정 조건이 같은 요건(공고일 현재 무주택, 입주 때까지 무주택 유지)은 한 줄로 두고 근거만 더한다.
            // 공통 조건과 같은 경로 요건은 모든 경로가 이미 공통 조건으로 판정하므로 두지 않는다.
            if (inherited.stream().anyMatch(check -> check.rule().equals(judged))) {
                continue;
            }
            Optional<ProfileCheck> same = checks.stream().filter(check -> check.rule().equals(judged)).findFirst();
            if (same.isPresent()) {
                ProfileCheck first = same.get();
                checks.set(checks.indexOf(first), new ProfileCheck(first.id(), first.label(), first.rule(),
                        first.appliesWhen(), first.fallbackGuidanceId(),
                        Stream.concat(first.evidenceIds().stream(), Stream.of(evidence)).distinct().toList()));
                continue;
            }
            // 나이 요건에 붙은 예외(성년 요건의 '세대주인 미성년자도 신청 가능')는 높아지는 기준이 아니라 기준 밖에서도 받는 사람이다.
            checks.add(new ProfileCheck(scope.id + "-" + (checks.size() + 1), limit(text, 300), judged,
                    acceptsOutside ? judged : null,
                    acceptsOutside || judged.needsFallback() ? scope.fallbackId() : null, List.of(evidence)));
        }
        // 이미 같은 조건으로 판정하는 요건(공고일 현재 무주택을 판정하는데 '입주 때까지 무주택 유지'를 확인하지 못함)은
        // 목록에 다시 두지 않는다. 사용자에게 같은 말이 두 번 보이지 않게 한다.
        for (Unjudged item : unjudged) {
            boolean judgedElsewhere = item.rule() != null && Stream.concat(inherited.stream(), checks.stream())
                    .anyMatch(check -> check.rule().equals(item.rule()));
            if (!judgedElsewhere) {
                scope.list(item.text(), item.evidenceId());
            }
        }
        return checks;
    }

    private void exclusions() {
        for (ExtractedEligibility.Exclusion exclusion : source.eligibility().exclusions()) {
            guidances.add(new Guidance("exclusion-" + (guidances.size() + 1), GuidanceKind.APPLICATION_EXCLUSION,
                    limit(exclusion.title(), 300), limit(firstText(exclusion.body(), exclusion.title()), 10000), List.of(),
                    List.of(new GuidanceTarget(TargetScope.ANNOUNCEMENT, null, null)),
                    evidence(exclusion.evidencePath(), source.eligibility().common().evidencePath())));
        }
    }

    private List<EligibilityContent.Qualification> usedQualifications(List<EligibilityPath> paths) {
        Set<String> used = new LinkedHashSet<>();
        paths.forEach(path -> used.addAll(path.qualificationIds()));
        return qualifications.stream().filter(qualification -> used.contains(qualification.id())).toList();
    }

    /** 항목 근거가 없으면 같은 묶음의 첫 근거, 그것도 없으면 첫 신청자격 근거를 쓴다. 근거를 지어내지 않는다. */
    private List<String> evidence(String path, String groupPath) {
        if (path != null && evidenceIds.containsKey(path)) {
            return List.of(evidenceIds.get(path));
        }
        if (groupPath != null) {
            Optional<String> grouped = evidenceIds.entrySet().stream()
                    .filter(entry -> entry.getKey().startsWith(groupPath + ".")).map(Map.Entry::getValue).findFirst();
            if (grouped.isPresent()) {
                return List.of(grouped.get());
            }
        }
        return List.of(evidences.getFirst().id());
    }

    private static List<String> names(List<ExtractedEligibility.Qualification> qualifications) {
        return qualifications.stream().map(ExtractedEligibility.Qualification::exactName).toList();
    }

    /** 짧은 이름이 겹치는 경로(다른 경로에 같은 자격이 있는 경우)만 '경로 · 자격' 이름으로 되돌려 탭을 구분한다. */
    private static List<EligibilityPath> distinctLabels(List<EligibilityPath> paths, List<String> fullLabels) {
        Map<String, Long> counts = paths.stream()
                .collect(Collectors.groupingBy(path -> compact(path.label()), Collectors.counting()));
        List<EligibilityPath> result = new ArrayList<>();
        for (int index = 0; index < paths.size(); index++) {
            EligibilityPath path = paths.get(index);
            result.add(counts.get(compact(path.label())) > 1
                    ? new EligibilityPath(path.id(), fullLabels.get(index), path.kind(), path.checks(),
                            path.qualificationIds())
                    : path);
        }
        return result;
    }

    private static List<String> nonBlank(String... values) {
        return Arrays.stream(values).filter(value -> value != null && !value.isBlank()).toList();
    }

    /** 원문이 없는 요건의 문구로 쓰는 종류 이름. 계약에 없는 종류는 기타(OTHER)로 적는다. */
    private static String writtenKind(Requirement requirement) {
        return requirement.kind() == RequirementKind.UNKNOWN ? RequirementKind.OTHER.name() : requirement.kind().name();
    }

    private static String firstText(String value, String fallback) {
        return value != null && !value.isBlank() ? value.strip() : fallback;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : limit(value.strip(), 300);
    }

    private static String limit(String value, int maximum) {
        String text = value == null ? "" : value.strip();
        return text.length() <= maximum ? text : text.substring(0, maximum);
    }
}
