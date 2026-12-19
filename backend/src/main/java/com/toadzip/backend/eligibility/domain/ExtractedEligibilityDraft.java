package com.toadzip.backend.eligibility.domain;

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
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.AdjustmentKind;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Group;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Requirement;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.RequirementKind;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Route;
import com.toadzip.backend.eligibility.domain.ProfileRule.Combination;
import com.toadzip.backend.eligibility.domain.ProfileRule.Equals;
import com.toadzip.backend.eligibility.domain.ProfileRule.FieldRule;
import com.toadzip.backend.eligibility.domain.ProfileRule.IncomeCeiling;
import com.toadzip.backend.eligibility.domain.ProfileRule.IncomeLimit;
import com.toadzip.backend.eligibility.domain.ProfileRule.MoneyCeiling;
import com.toadzip.backend.eligibility.domain.ProfileRule.Range;
import com.toadzip.backend.eligibility.domain.ProfileRule.RegionIn;
import com.toadzip.backend.eligibility.exception.EligibilityDraftUnavailableException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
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
 * 이어지는 경로가 없는 공급대상(표기 '일반' 등)은 공통 요건만 담은 경로를 받아, 그 대상의 사용자도 무주택 등 공통 요건으로 판정된다.
 */
public final class ExtractedEligibilityDraft {
    private static final String DOCUMENT_ID = "pdf";
    private static final String SCOPE_NOTE = "공고문의 신청자격 장을 바탕으로 구조화했어요. 우선순위·배점·제출서류는 담지 않았어요.";
    private static final long MAXIMUM_AGE = 150;
    private static final long MAXIMUM_MONTHS = 1800;
    private static final String EVERYONE = "전체";
    /** 별도 신청자격 없이 공통 요건만 갖추면 되는 대상 표기(공백을 뗀 값). */
    private static final Set<String> GENERAL_TARGETS = Set.of("일반", "일반공급", "일반공급대상");
    /** UNRESOLVED 전의 워커가 같은 자리에 OTHER로 둔 문구. 다시 추출하지 않은 결과도 목록으로 새지 않게 판정을 막는다. */
    /**
     * 요건 종류 이름(워커 eligibility.py의 _KIND_NAMES와 같다). 관리자 화면은 워커 경고를 문구와 이 이름으로 요건에 붙이므로,
     * 자산·자동차처럼 같은 원문 문구를 쓰는 요건의 목록 항목은 이 이름을 앞에 붙여 서로 구분한다.
     */
    private static final Map<RequirementKind, String> KIND_NAMES = Map.ofEntries(Map.entry(RequirementKind.AGE, "나이"),
            Map.entry(RequirementKind.NO_HOUSE, "무주택"), Map.entry(RequirementKind.INCOME, "소득"),
            Map.entry(RequirementKind.ASSETS, "자산"), Map.entry(RequirementKind.CAR_VALUE, "자동차가액"),
            Map.entry(RequirementKind.NO_CAR, "자동차 미보유"), Map.entry(RequirementKind.RESIDENCE, "거주"),
            Map.entry(RequirementKind.MARRIAGE_PERIOD, "혼인기간"), Map.entry(RequirementKind.FAMILY_TYPE, "가족 형태"),
            Map.entry(RequirementKind.UNIVERSITY_STUDENT, "대학생"), Map.entry(RequirementKind.JOB_SEEKER, "취업준비생"));

    /** 공공임대 출산가구 가산의 출산자녀 기준일. 이날 이후 출산한 미성년자녀(태아 포함)를 출산자녀로 센다. */
    private static final LocalDate CHILDBIRTH_SINCE = LocalDate.of(2023, 3, 28);
    // "맞벌이 부부 120퍼센트 이하", "맞벌이 2인 가구의 경우 130퍼센트 이하", "맞벌이 가구 20%p 가산".
    // 그룹 1은 가구원 수, 그룹 3이 있으면 기본 비율에 더하는 값이다.
    private static final Pattern DUAL_INCOME_PERCENT = Pattern.compile(
            "맞벌이[^\\d%]{0,15}?(?:(\\d)\\s*인[^\\d%]{0,15}?)?(\\d{1,3})\\s*(?:%|퍼센트)\\s*(p|포인트)?");
    /** 출산자녀 수별 가산 비율: "2인 이상 20%", "1인 10% 가산", "1명당 10%p". */
    private static final Pattern CHILDBIRTH_TIER = Pattern.compile("(\\d)\\s*(?:인|명)\\s*(당)?\\s*(이상)?[^\\d%]{0,10}?(\\d{1,3})\\s*(?:%|퍼센트)");

    private static final Pattern DANGLING_REFERENCE = Pattern.compile(
            "(?:아래|다음)(?:의|와 같은)?\\s*(?:어느|각\\s*[호목]|중\\s*하나|사항|요건|경우)");
    private static final Pattern WIDENING = Pattern.compile("가능|신청할\\s*수\\s*있");
    private static final Pattern RESTRICTING = Pattern.compile("불가|없|제외|제한|아니");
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

        private String key() {
            return AnnouncementSupplyTarget.key(label, applicationCondition);
        }

        private SupplyTarget reference() {
            return new SupplyTarget(label.strip(), applicationCondition.strip());
        }

        private boolean everyone() {
            return EVERYONE.equals(compact(label));
        }
    }

    private final Source source;
    private final Map<String, String> evidenceIds = new LinkedHashMap<>();
    private final List<Evidence> evidences = new ArrayList<>();
    private final List<Guidance> guidances = new ArrayList<>();
    private final List<EligibilityContent.Qualification> qualifications = new ArrayList<>();

    private ExtractedEligibilityDraft(Source source) {
        this.source = source;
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
        Unit everyone = new Unit("0", "미리보기", null, null, null, null, null, List.of(),
                List.of(new Target(EVERYONE, null)));
        return build(new Source(source.referenceDate(), source.document(), List.of(everyone), source.eligibility(),
                source.incomeTables(), source.regionCodes())).content();
    }

    private Draft content() {
        if (evidences.isEmpty()) {
            throw new EligibilityDraftUnavailableException("추출 결과에 신청자격 근거가 없어 초안을 만들 수 없습니다.");
        }
        String classification = evidences.getFirst().id();
        List<String> unmatched = new ArrayList<>();
        List<String> openOnly = new ArrayList<>();
        List<Route> routes = routes(unmatched, openOnly);
        Scope common = new Scope("common", new GuidanceTarget(TargetScope.ANNOUNCEMENT, null, null),
                source.eligibility().common().evidencePath());
        List<ProfileCheck> commonChecks = checks(source.eligibility().common().requirements(), common, List.of());
        List<String> commonQualifications = names(source.eligibility().common().qualifications());
        if (!routes.isEmpty() && !commonQualifications.isEmpty()) {
            common.direct.add("다음 자격 중 하나: " + String.join(", ", commonQualifications));
        }
        List<SupplyUnit> units = new ArrayList<>();
        List<EligibilityPath> paths = new ArrayList<>();
        List<String> fullLabels = new ArrayList<>();
        List<ApplicationOption> options = new ArrayList<>();
        List<Scope> scopes = new ArrayList<>();
        for (Route route : routes) {
            boolean routeConnected = false;
            for (Alternative alternative : alternatives(route, routes.size() == 1 && route.name() == null)) {
                String pathId = "path-" + (paths.size() + 1);
                List<ApplicationOption> connected = options(pathId, target -> wants(route, target));
                if (connected.isEmpty()) {
                    unmatched.add(alternative.label());
                    continue;
                }
                routeConnected = true;
                Scope scope = new Scope(pathId, new GuidanceTarget(TargetScope.PATH, pathId, null),
                        route.group().evidencePath());
                List<ProfileCheck> checks = checks(route.group().requirements(), scope, commonChecks);
                if (route.name() != null && checks.isEmpty() && alternative.qualificationIds().isEmpty()
                        && scope.direct.isEmpty()) {
                    // 경로 이름이 곧 자격인데 요건을 하나도 못 뽑은 경로다. 공통 조건만으로 지원 가능이 되지 않게 직접 확인을 둔다.
                    scope.direct.add("신청 대상 '" + displayName(route.name()) + "'에 해당하는지");
                }
                paths.add(new EligibilityPath(pathId, alternative.label(), PathKind.APPLICATION, checks,
                        alternative.qualificationIds()));
                fullLabels.add(alternative.fullLabel());
                options.addAll(connected);
                scopes.add(scope);
            }
            if (!routeConnected) {
                listUnmatched(route, common);
            }
        }
        // 경로를 하나도 잇지 못했어도(대상 이름이 어긋남) 대상마다 공통 요건 경로를 두고 대상에 해당하는지는 직접 확인으로 둔다.
        // 신청자격을 공개하지 않은 채 검수를 기다리게 하지 않는다. 어긋난 이름은 아래 안내로 남는다.
        List<Target> uncovered = uncoveredTargets(routes);
        for (Target target : uncovered) {
            // 이어지는 경로가 없는 대상(표기 '일반' 등)도 공고 전체의 공통 요건(무주택세대구성원·소득·자산 등)으로 판정한다.
            // 빠뜨리면 그 대상의 사용자는 다른 대상의 경로로만 판정되어 공고 전체가 미충족으로 보인다.
            String pathId = "path-" + (paths.size() + 1);
            List<ApplicationOption> connected = options(pathId, stored -> stored.key().equals(target.key()));
            if (connected.isEmpty()) {
                continue;
            }
            Scope scope = new Scope(pathId, new GuidanceTarget(TargetScope.PATH, pathId, null),
                    source.eligibility().common().evidencePath());
            if (!GENERAL_TARGETS.contains(compact(target.label()))) {
                scope.direct.add("신청 대상 '" + displayName(target.label()) + "'에 해당하는지");
            }
            String label = limit(displayName(target.label()), 300);
            paths.add(new EligibilityPath(pathId, label, PathKind.APPLICATION, List.of(), List.of()));
            fullLabels.add(limit(String.join(" · ", nonBlank(displayName(target.label()),
                    target.applicationCondition())), 300));
            options.addAll(connected);
            scopes.add(scope);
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
                .filter(ExtractedEligibilityDraft::open).count();
        if (open > 0 && !source.eligibility().routes().isEmpty()) {
            notices.add("공급대상 구분이 없는 공급행 " + open + "개에는 모든 신청자격 경로를 이었습니다. "
                    + "경로마다 신청할 수 있는 공급행이 맞는지 확인해 주세요.");
        }
        openOnly.removeAll(unmatched);
        if (!openOnly.isEmpty()) {
            notices.add("공급대상을 나눈 공급행에는 잇지 못한 신청자격 경로: " + String.join(", ", openOnly));
        }
        if (!unmatched.isEmpty()) {
            notices.add("공급대상과 잇지 못한 신청자격 경로: " + String.join(", ", unmatched));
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

    /** 모집수가 있거나 모르는 공급대상 가운데 어느 경로도 가리키지 않는 대상. 같은 표기라도 신청 조건이 다르면 따로 센다. */
    private List<Target> uncoveredTargets(List<Route> routes) {
        Map<String, Target> uncovered = new LinkedHashMap<>();
        source.units().stream().flatMap(unit -> unit.targets().stream())
                .filter(target -> target.supplyHouseholdCount() == null || target.supplyHouseholdCount() > 0)
                .filter(target -> !target.everyone() && routes.stream().noneMatch(route -> wants(route, target)))
                .forEach(target -> uncovered.putIfAbsent(target.key(), target));
        return List.copyOf(uncovered.values());
    }

    /** 경로가 없으면(공급대상 구분이 없는 공고) 공급표의 모든 대상을 잇는 경로 하나로 본다. */
    private List<Route> routes(List<String> unmatched, List<String> openOnly) {
        List<Route> routes = new ArrayList<>();
        boolean anyOpen = source.units().stream().anyMatch(ExtractedEligibilityDraft::open);
        boolean anyDivided = source.units().stream().anyMatch(unit -> !open(unit));
        for (Route route : source.eligibility().routes()) {
            if (route.supplyTargets().isEmpty() && route.supplyTargetKeys().isEmpty() && !anyOpen
                    && route.name() == null) {
                unmatched.add(route.name());
                continue;
            }
            // 워커가 대상을 맞추지 못한 경로는 대상 구분이 없는 행과 경로 이름이 맞는 대상에만 이어진다. 둘 다 없으면 빠진 연결을 알린다.
            if (route.supplyTargets().isEmpty() && route.supplyTargetKeys().isEmpty() && anyDivided
                    && source.units().stream().filter(unit -> !open(unit)).flatMap(unit -> unit.targets().stream())
                            .noneMatch(target -> wants(route, target))) {
                openOnly.add(route.name());
            }
            routes.add(route);
        }
        if (source.eligibility().routes().isEmpty()) {
            List<SupplyTarget> all = source.units().stream().flatMap(unit -> unit.targets().stream())
                    .map(Target::reference).distinct().toList();
            Group common = source.eligibility().common();
            routes.add(new Route(null, List.of(), all,
                    new Group(common.evidencePath(), List.of(), common.qualifications())));
        }
        return routes;
    }

    /** label은 사용자 탭에 보이는 짧은 이름, fullLabel은 같은 짧은 이름이 여러 경로에 생길 때 쓰는 '경로 · 자격' 이름이다. */
    private record Alternative(String label, String fullLabel, List<String> qualificationIds) {}

    /**
     * 한 묶음의 직접 확인 자격은 그중 하나만 갖추면 되므로 자격마다 경로를 나눈다. 탭 이름은 자격 이름만 쓰고
     * ('마. 북한이탈주민 · 북한이탈주민' 대신 '북한이탈주민'), 공고문 목차 기호('가.', '1)', '(나)', '①')는 뗀다.
     */
    private List<Alternative> alternatives(Route route, boolean announcementWide) {
        String base = route.name() == null ? "신청자격" : displayName(route.name());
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
            result.add(new Alternative(limit(name, 300), limit(full, 300), List.of(id)));
        }
        return result;
    }

    /** 경로를 단위마다 잇는다. 선택지는 이은 공급대상(대상 구분이 없는 행은 그 행의 '전체' 대상)을 자연 키로 가리킨다. */
    private List<ApplicationOption> options(String pathId, Predicate<Target> wanted) {
        List<ApplicationOption> options = new ArrayList<>();
        for (Unit unit : source.units()) {
            boolean open = open(unit);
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

    /**
     * 경로가 이 공급대상을 가리키는지. 워커가 이은 공급표 대상 키 가운데 하나라도 이 공고 공급표에 있으면 (표기, 신청 조건) 자연 키가
     * 같은 대상만 가리킨다. 같은 표기라도 신청 조건이 다르면 다른 대상이다. 키가 없거나 어느 키도 공급표에 없는 경로는 대상 이름으로
     * 맞춘다: 이전 워커의 추출, 보정에서 관리자가 표기·조건을 고친 대상이 그렇다.
     * 이름이 공급표의 어느 대상과도 맞지 않으면 분류({@link SupplyTargetGroup#linked})로 맞춘다(공급표 '신혼부부 예비신혼부부
     * 한부모가족' ↔ 경로 '신혼부부'). 이름이 맞는 대상이 있으면 분류로 넓히지 않는다(청년 소득(○) 경로를 청년 소득(×)에 잇지 않는다).
     * 이름·분류로 맞출 때도 다른 경로가 키로 가리킨 대상은 그 경로의 대상이라 잇지 않는다. 키 일부만 공급표에 있는 경로는 남은 키의
     * 대상을 이름으로도 잇지 않는다(그 대상은 공통 요건 경로를 받고 관리자에게 안내된다).
     */
    private boolean wants(Route route, Target target) {
        if (keyed(route)) {
            return pointed(route, target);
        }
        if (source.eligibility().routes().stream().filter(this::keyed).anyMatch(other -> pointed(other, target))) {
            return false;
        }
        if (named(route)) {
            return sameTarget(targetNames(route), target.label());
        }
        return SupplyTargetGroup.linked(route.groups(), target.groups());
    }

    /** 키가 없는 경로의 이름이 이 공고 공급표의 어느 대상과 맞는지. */
    private boolean named(Route route) {
        List<String> names = targetNames(route);
        return source.units().stream().flatMap(unit -> unit.targets().stream())
                .anyMatch(target -> sameTarget(names, target.label()));
    }

    private static boolean pointed(Route route, Target target) {
        return route.supplyTargetKeys().stream().anyMatch(wanted -> key(wanted).equals(target.key()));
    }

    private boolean keyed(Route route) {
        return route.supplyTargetKeys().stream().anyMatch(wanted -> source.units().stream()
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

    private static final Pattern TARGET_SEPARATOR = Pattern.compile("[·ㆍ・,/]");
    private static final Pattern TARGET_SUFFIX = Pattern.compile("(?:가족|가구|계층)$");

    /** 공급표가 대상을 나누지 않은 공급행. 신청자격을 갖춘 누구나 신청할 수 있는 행으로 본다. */
    private static boolean open(Unit unit) {
        return unit.targets().stream().allMatch(Target::everyone);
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
        /** 판정을 막는 직접 확인 항목. */
        private final List<String> direct = new ArrayList<>();
        /** 판정을 막지 않고 목록으로만 보이는 항목과 그 근거 ID. */
        private final List<String> listed = new ArrayList<>();
        private final Set<String> listedEvidence = new LinkedHashSet<>();
        private boolean referenced;

        private Scope(String id, GuidanceTarget target, String evidencePath) {
            this.id = id;
            this.target = target;
            this.evidencePath = evidencePath;
        }

        /** 가산·가족 정보 등으로 조건을 자동 판정하지 못할 때 넘기는 안내(검증기는 REQUIRED_CHECK를 요구한다). */
        private String fallbackId() {
            referenced = true;
            return "check-" + id;
        }

        private void list(String item, String evidenceId) {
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
            common.list(prefix + listedText(requirement, rule(requirement).orElse(null),
                            firstText(requirement.asWritten(), writtenKind(requirement))),
                    evidenceIds.get(requirement.evidencePath()));
        }
        for (ExtractedEligibility.Qualification qualification : route.group().qualifications()) {
            common.list(prefix + qualification.exactName(), evidenceIds.get(qualification.evidencePath()));
        }
    }

    /** 판정하지 않고 목록으로 보일 요건. rule은 원문 대조 없이 바꿔 본 판정 조건으로, 같은 조건을 이미 판정하면 목록에서 뺀다. */
    private record Unjudged(ProfileRule rule, String text, String evidenceId) {}

    /** inherited는 이 범위보다 먼저 모든 경로에 적용되는 조건(공통 조건)이다. 같은 판정 조건은 다시 두지 않는다. */
    private List<ProfileCheck> checks(List<Requirement> requirements, Scope scope, List<ProfileCheck> inherited) {
        List<ProfileCheck> checks = new ArrayList<>();
        List<Unjudged> unjudged = new ArrayList<>();
        for (Requirement requirement : requirements) {
            String text = firstText(requirement.asWritten(), writtenKind(requirement));
            String evidence = evidenceIds.get(requirement.evidencePath());
            // 워커가 판정에 쓸 요건을 잃은 자리(UNRESOLVED)는 판정을 막는 직접 확인으로 둔다.
            if (requirement.kind() == RequirementKind.UNRESOLVED || requirement.kind() == RequirementKind.OTHER
                    && EARLIER_UNRESOLVED_TEXTS.contains(requirement.asWritten())) {
                scope.direct.add(text);
                continue;
            }
            Optional<ProfileRule> rule = Optional.empty();
            if (evidence != null && source.judged().test(requirement.evidencePath())) {
                rule = rule(requirement);
            }
            if (rule.isEmpty()) {
                // 원문에서 문구를 찾지 못했거나, 원문 대조로 뜻을 확인하지 못했거나, 입력으로 판정할 수 없거나, 조건으로 바꾸지 못한 요건이다.
                // 문구는 가산 전 기본 조건으로 쓰고(가산은 문구에 따로 적는다), 중복 비교는 가산까지 넣은 조건으로 한다.
                ProfileRule base = rule(requirement).orElse(null);
                ProfileRule candidate = base == null ? null
                        : withAdjustments(base, requirement.adjustments(), new ArrayList<>());
                unjudged.add(new Unjudged(candidate, listedText(requirement, base, text), evidence));
                continue;
            }
            List<Adjustment> uncomputed = new ArrayList<>();
            ProfileRule judged = withAdjustments(rule.get(), requirement.adjustments(), uncomputed);
            if (!uncomputed.isEmpty()) {
                // 높아지는 기준을 계산하지 못한 가산만 알린다. 자산·자동차처럼 같은 원문 문구를 쓰는 요건도 구분되게 어느 기준인지 밝힌다.
                scope.list(adjustmentNames(uncomputed) + " 가구는 " + KIND_NAMES.getOrDefault(requirement.kind(), "이")
                        + " 기준이 더 높아요. 얼마나 높은지는 공고문에서 확인해 주세요.", evidence);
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
            checks.add(new ProfileCheck(scope.id + "-" + (checks.size() + 1), limit(text, 300), judged, null,
                    EligibilityContentValidator.needsFallback(judged) ? scope.fallbackId() : null, List.of(evidence)));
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

    /**
     * 목록 문구. 판정 조건으로 바꿀 수 있는 무주택·자동차·자산 요건은 원문 조각 대신 그 조건으로 짧게 쓴다.
     * 원문 대조를 통과하지 못한 값일 수 있어, 금액은 원문에 같은 금액이 적혀 있을 때만 쓰고 가산은 받는 가구를 함께 적는다.
     * 그 밖에는 '종류: 원문'이다. 관리자 화면이 이 꼴로 워커 경고를 항목에 붙인다.
     */
    private static String listedText(Requirement requirement, ProfileRule candidate, String text) {
        String kindName = KIND_NAMES.get(requirement.kind());
        String raw = kindName == null ? text : kindName + ": " + text;
        if (!(candidate instanceof FieldRule compared)) {
            return raw;
        }
        String written = compact(requirement.asWritten()).replace(",", "");
        boolean household = switch (compared.field()) {
            case FAMILY_OWNS_HOUSE, FAMILY_OWNS_CAR, FAMILY_TOTAL_ASSETS, FAMILY_CAR_VALUE -> true;
            default -> false;
        };
        return switch (compared.field()) {
            case FAMILY_OWNS_HOUSE, APPLICANT_OWNS_HOUSE -> household ? "세대원 모두 무주택" : "본인 무주택";
            case FAMILY_OWNS_CAR, APPLICANT_OWNS_CAR -> household ? "세대원 모두 자동차 없음" : "본인 자동차 없음";
            case FAMILY_CAR_VALUE, APPLICANT_CAR_VALUE, FAMILY_TOTAL_ASSETS, APPLICANT_ASSETS -> {
                Long maximum = compared instanceof MoneyCeiling ceiling ? ceiling.maximum() : null;
                if (maximum == null || maximum % 10_000 != 0
                        || !Pattern.compile("(?<!\\d)" + maximum / 10_000 + "(?!\\d)").matcher(written).find()) {
                    yield raw;
                }
                boolean car = compared.field() == ProfileField.FAMILY_CAR_VALUE
                        || compared.field() == ProfileField.APPLICANT_CAR_VALUE;
                String owner = household ? "세대원이" : "본인이";
                // 가산이 있으면 적은 금액은 기본 기준이다. 누가 더 높은 기준을 받는지 함께 적는다.
                String raised = requirement.adjustments().isEmpty() ? ""
                        : " (" + adjustmentNames(requirement.adjustments()) + " 가구는 기준이 더 높아요)";
                if (!car) {
                    yield (household ? "세대원 자산을 모두 합쳐 " : "본인 자산을 모두 합쳐 ") + won(maximum) + " 이하" + raised;
                }
                // '개별 자동차가액'은 차를 한 대씩 따진다. 합계로 읽히지 않게 풀어 쓴다.
                yield (written.contains("개별")
                        ? owner + " 가진 자동차는 한 대씩 따져 모두 가액이 " + won(maximum) + " 이하"
                        : owner + " 가진 자동차 가액이 " + won(maximum) + " 이하") + raised;
            }
            default -> raw;
        };
    }

    /** 45,420,000 → "4,542만원", 345,000,000 → "3억 4,500만원". 만원 단위로 떨어지지 않으면 원 단위로 쓴다. */
    private static String won(long krw) {
        if (krw % 10_000 != 0) {
            return String.format("%,d원", krw);
        }
        long man = krw / 10_000;
        if (man < 10_000) {
            return String.format("%,d만원", man);
        }
        return man % 10_000 == 0 ? (man / 10_000) + "억원" : String.format("%d억 %,d만원", man / 10_000, man % 10_000);
    }

    private static String adjustmentNames(List<Adjustment> adjustments) {
        List<String> names = adjustments.stream().map(adjustment -> switch (adjustment.kind()) {
            case CHILDBIRTH -> "출산자녀";
            case DUAL_INCOME -> "맞벌이";
            case DISABILITY -> "장애인 등";
            case OTHER, UNKNOWN -> "그 밖의";
        }).distinct().toList();
        return String.join("·", names);
    }

    /**
     * 가산을 판정에 넣는다. 출산자녀 가산은 원문의 비율("출산자녀 2인 이상 20% 가산, 출산자녀 1인 10% 가산")을 읽어
     * 출산자녀 수별 높아진 기준(금액은 비율만큼 올려 만원 단위 올림, 소득은 비율 %p를 더함)으로 판정한다.
     * 비율을 읽지 못한 출산자녀 가산과 맞벌이 가산은 가산을 받을 수 있는 사람(자녀가 있는 한부모·부부, 맞벌이 부부)을
     * 기본 기준을 넘어도 충족으로 본다. 지원해 볼 만한 사람을 미충족으로 돌려보내지 않기 위해서다. 알아볼 입력이 없는 가산(장애인 등)은
     * 기본 기준으로 판정한다. 계산하지 못한 가산은 uncomputed에 모아 목록으로 알린다.
     */
    private ProfileRule withAdjustments(ProfileRule rule, List<Adjustment> adjustments, List<Adjustment> uncomputed) {
        List<ProfileRule> alternatives = new ArrayList<>(List.of(rule));
        for (Adjustment adjustment : adjustments) {
            if (adjustment.kind() == AdjustmentKind.CHILDBIRTH) {
                List<ProfileRule> tiers = childbirthTiers(rule, adjustment.asWritten());
                if (!tiers.isEmpty()) {
                    alternatives.addAll(tiers);
                    continue;
                }
                alternatives.add(group(Combination.Kind.ALL, List.of(group(Combination.Kind.ANY, List.of(
                        equal(ProfileField.FAMILY_TYPE, "SINGLE_PARENT"), equal(ProfileField.FAMILY_TYPE, "COUPLE_OR_ENGAGED"))),
                        equal(ProfileField.HAS_CHILDREN_OR_PREGNANCY, "true"))));
            } else if (adjustment.kind() == AdjustmentKind.DUAL_INCOME) {
                Optional<Integer> extra = dualIncomeExtra(rule, adjustment.asWritten());
                List<ProfileRule> dual = new ArrayList<>(List.of(equal(ProfileField.FAMILY_TYPE, "COUPLE_OR_ENGAGED"),
                        equal(ProfileField.IS_DUAL_INCOME, "true")));
                extra.ifPresent(percent -> dual.add(raised(rule, percent)));
                alternatives.add(group(Combination.Kind.ALL, dual));
                if (extra.isPresent()) {
                    continue;
                }
            }
            uncomputed.add(adjustment);
        }
        return alternatives.size() == 1 ? rule : group(Combination.Kind.ANY, alternatives);
    }

    /**
     * 출산자녀 수별 가산 기준. 출산자녀는 정책 기준일(2023.3.28.) 이후 출산한 미성년자녀(태아 포함)이고, 그런 자녀가 있으면
     * 기존 미성년자녀도 최대 2자녀까지 센다(공공임대 공고 공통 문구). 막내가 기준일 이후 태어났는지는 막내 나이로 본다.
     * 나이는 만 나이라 기준일보다 최대 1년 일찍 태어난 막내도 출산자녀로 볼 수 있다(넓게 보는 쪽이다).
     * 비율을 읽지 못했거나 금액·소득 기준이 아니면 빈 목록이다.
     */
    private List<ProfileRule> childbirthTiers(ProfileRule rule, String asWritten) {
        Map<Integer, Integer> percents = childbirthPercents(asWritten);
        boolean scalable = rule instanceof MoneyCeiling || rule instanceof IncomeCeiling;
        if (percents.isEmpty() || !scalable) {
            return List.of();
        }
        ProfileRule born = source.referenceDate() == null || source.referenceDate().isBefore(CHILDBIRTH_SINCE)
                ? equal(ProfileField.HAS_CHILDREN_OR_PREGNANCY, "true")
                : range(Range.Kind.AGE, ProfileField.YOUNGEST_CHILD, 0L,
                        Period.between(CHILDBIRTH_SINCE, source.referenceDate()).getYears());
        List<Integer> counts = new ArrayList<>(percents.keySet());
        List<ProfileRule> tiers = new ArrayList<>();
        for (int index = 0; index < counts.size(); index++) {
            int count = counts.get(index);
            long until = index + 1 < counts.size() ? counts.get(index + 1) - 1L : MAXIMUM_MONTHS;
            tiers.add(group(Combination.Kind.ALL, List.of(born,
                    range(Range.Kind.NUMBER, ProfileField.CHILDREN_COUNT_INCLUDING_FETUS, count, until),
                    raised(rule, percents.get(count)))));
        }
        return tiers;
    }

    /**
     * "출산자녀 2인 이상 20% 가산, 출산자녀 1인 10% 가산" → {1:10, 2:20}(자녀 수 오름차순). "자녀 1명당 10%"처럼 한 명당 비율만 있으면
     * 최대 2자녀까지 센다는 기준대로 {1:10, 2:20}이다. 읽지 못하면 빈 지도다.
     */
    public static Map<Integer, Integer> childbirthPercents(String asWritten) {
        Map<Integer, Integer> percents = new TreeMap<>();
        if (asWritten == null || !(asWritten.contains("자녀") || asWritten.contains("출산"))) {
            return percents;
        }
        boolean perChild = false;
        // 가구원 수 가산("1인 가구 20%")과 섞여 있어도 출산자녀 비율만 읽는다. 쉼표 뒤 칸에 '자녀'가 다시 적히지 않는 표기도 있다.
        for (String part : asWritten.split("[,;\\n]")) {
            if (part.contains("가구") && !part.contains("자녀") && !part.contains("출산")) {
                continue;
            }
            Matcher matcher = CHILDBIRTH_TIER.matcher(part);
            while (matcher.find()) {
                int count = Integer.parseInt(matcher.group(1));
                int percent = Integer.parseInt(matcher.group(4));
                if (count < 1 || percent < 1 || percent > 100) {
                    return new TreeMap<>();
                }
                perChild |= matcher.group(2) != null;
                percents.putIfAbsent(count, percent);
            }
        }
        if (perChild && percents.size() == 1 && percents.containsKey(1)) {
            percents.put(2, percents.get(1) * 2);
        }
        return percents;
    }

    /**
     * 맞벌이 소득 상한이 기본 비율보다 몇 %p 높은지. "맞벌이 부부 120퍼센트 이하"는 기본 100%에서 20, "맞벌이 20%p 가산"은 20이다.
     * 가구원 수를 적은 비율("맞벌이 2인 가구의 경우 130퍼센트 이하")은 그 가구원 수의 기준(기본 100% + 2인 가산 10%p)에서 센다.
     * 소득 기준이 아니거나 비율을 읽지 못하면 비어 있다.
     */
    private static Optional<Integer> dualIncomeExtra(ProfileRule rule, String asWritten) {
        if (!(rule instanceof IncomeCeiling income) || asWritten == null) {
            return Optional.empty();
        }
        Matcher matcher = DUAL_INCOME_PERCENT.matcher(asWritten);
        if (!matcher.find()) {
            return Optional.empty();
        }
        int percent = Integer.parseInt(matcher.group(2));
        IncomeLimit limit = income.limit();
        int sizeExtra = matcher.group(1) == null ? 0
                : limit.sizeExtraPercent().getOrDefault(Long.parseLong(matcher.group(1)), 0);
        int extra = matcher.group(3) != null ? percent : percent - limit.percent() - sizeExtra;
        return extra > 0 && extra <= 100 ? Optional.of(extra) : Optional.empty();
    }

    /** 가산 비율만큼 높인 기준. 금액은 비율만큼 올려 만원 단위로 올림하고, 소득은 비율 %p를 더한다. */
    private static ProfileRule raised(ProfileRule rule, int percent) {
        return switch (rule) {
            case IncomeCeiling income -> {
                IncomeLimit limit = income.limit();
                yield new IncomeCeiling(income.field(), new IncomeLimit(limit.standardTableId(),
                        limit.percent() + percent, limit.sizeExtraPercent(), limit.familyCountField(),
                        limit.fixedFamilyCount()));
            }
            case MoneyCeiling money -> new MoneyCeiling(money.field(),
                    Math.ceilDiv(money.maximum() * (100 + percent), 100L * 10_000) * 10_000);
            case Combination _, Equals _, Range _, RegionIn _ ->
                    throw new IllegalStateException("금액·소득 기준만 가산으로 높일 수 있습니다.");
        };
    }

    private Optional<ProfileRule> rule(Requirement requirement) {
        String scope = requirement.scope();
        boolean household = "HOUSEHOLD".equals(scope);
        boolean applicant = "APPLICANT".equals(scope);
        return switch (requirement.kind()) {
            case AGE -> age(requirement);
            case NO_HOUSE -> household ? Optional.of(equal(ProfileField.FAMILY_OWNS_HOUSE, "false"))
                    : applicant ? Optional.of(equal(ProfileField.APPLICANT_OWNS_HOUSE, "false")) : Optional.empty();
            case NO_CAR -> household ? Optional.of(equal(ProfileField.FAMILY_OWNS_CAR, "false"))
                    : applicant ? Optional.of(equal(ProfileField.APPLICANT_OWNS_CAR, "false")) : Optional.empty();
            case ASSETS -> money(requirement, household ? ProfileField.FAMILY_TOTAL_ASSETS
                    : applicant ? ProfileField.APPLICANT_ASSETS : null);
            case CAR_VALUE -> money(requirement, household ? ProfileField.FAMILY_CAR_VALUE
                    : applicant ? ProfileField.APPLICANT_CAR_VALUE : null);
            // 본인 소득 기준이 몇 인 가구 금액인지 추출 결과에 없어, 등본 가족 수로 판정하지 않고 목록으로 보인다.
            case INCOME -> income(requirement, household ? ProfileField.HOUSEHOLD_MONTHLY_INCOME : null);
            case RESIDENCE -> residence(requirement);
            case MARRIAGE_PERIOD -> requirement.maximum() == null ? Optional.empty()
                    : Optional.of(range(Range.Kind.MONTHS_SINCE, ProfileField.MARRIAGE_EVENT, 0L,
                            Math.min(requirement.maximum() * 12L, MAXIMUM_MONTHS)));
            case FAMILY_TYPE -> familyType(requirement.familyTypes());
            case UNIVERSITY_STUDENT -> Optional.of(equal(ProfileField.IS_UNIVERSITY_STUDENT, "true"));
            case JOB_SEEKER -> Optional.of(equal(ProfileField.IS_JOB_SEEKER, "true"));
            case ANY_OF -> anyOf(requirement.options());
            // 조건으로 바꾸지 않는 종류다. 계약에 없는 종류(UNKNOWN)도 받을 사람을 떨어뜨리지 않게 판정에서 뺀다.
            case OTHER, UNRESOLVED, UNKNOWN -> Optional.empty();
        };
    }

    private static Optional<ProfileRule> age(Requirement requirement) {
        if (requirement.minimum() == null && requirement.maximum() == null) {
            return Optional.empty();
        }
        ProfileField field = "YOUNGEST_CHILD".equals(requirement.scope()) ? ProfileField.YOUNGEST_CHILD
                : "APPLICANT".equals(requirement.scope()) ? ProfileField.BIRTH_DATE : null;
        if (field == null) {
            return Optional.empty();
        }
        long minimum = requirement.minimum() == null ? 0 : requirement.minimum();
        long maximum = requirement.maximum() == null ? MAXIMUM_AGE : requirement.maximum();
        return minimum <= maximum ? Optional.of(range(Range.Kind.AGE, field, minimum, maximum)) : Optional.empty();
    }

    private static Optional<ProfileRule> money(Requirement requirement, ProfileField field) {
        if (field == null || requirement.maximumKrw() == null) {
            return Optional.empty();
        }
        return Optional.of(new MoneyCeiling(field, requirement.maximumKrw()));
    }

    private Optional<ProfileRule> income(Requirement requirement, ProfileField field) {
        Long table = source.incomeTables().get(requirement.incomeStandard() + ":" + requirement.incomeBaseYear());
        if (field == null || table == null || requirement.percent() == null || requirement.percent() <= 0) {
            return Optional.empty();
        }
        IncomeLimit limit = new IncomeLimit(table, requirement.percent(), requirement.householdSizeExtraPercent(),
                ProfileField.REGISTERED_FAMILY_COUNT, null);
        return Optional.of(new IncomeCeiling(field, limit));
    }

    private Optional<ProfileRule> residence(Requirement requirement) {
        Set<String> codes = new LinkedHashSet<>();
        for (String region : requirement.regions()) {
            List<String> resolved = source.regionCodes().apply(region);
            if (resolved.isEmpty()) {
                return Optional.empty();
            }
            codes.addAll(resolved);
        }
        if (codes.isEmpty()) {
            return Optional.empty();
        }
        ProfileRule region = new RegionIn(ProfileField.RESIDENCE_REGION, List.copyOf(codes));
        if (requirement.minimumMonths() == null) {
            return Optional.of(region);
        }
        return Optional.of(group(Combination.Kind.ALL, List.of(region, range(Range.Kind.NUMBER,
                ProfileField.CURRENT_REGION_RESIDENCE_MONTHS, (long) requirement.minimumMonths(), MAXIMUM_MONTHS))));
    }

    private static Optional<ProfileRule> familyType(List<String> values) {
        if (values.isEmpty()) {
            return Optional.empty();
        }
        List<ProfileRule> rules = values.stream().map(value -> equal(ProfileField.FAMILY_TYPE, value)).toList();
        return Optional.of(rules.size() == 1 ? rules.getFirst() : group(Combination.Kind.ANY, rules));
    }

    /** 선택 요건 하나라도 조건으로 바꾸지 못하면, 그 선택으로 지원할 수 있는 사람을 놓치지 않게 전체를 판정하지 않고 목록으로 보인다. */
    private Optional<ProfileRule> anyOf(List<Requirement> options) {
        List<ProfileRule> rules = new ArrayList<>();
        for (Requirement option : options) {
            Optional<ProfileRule> rule = option.adjustments().isEmpty() ? rule(option) : Optional.empty();
            if (rule.isEmpty()) {
                return Optional.empty();
            }
            rules.add(rule.get());
        }
        return rules.isEmpty() ? Optional.empty() : Optional.of(group(Combination.Kind.ANY, rules));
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

    private static ProfileRule equal(ProfileField field, String value) {
        return new ProfileRule.Equals(field, value);
    }

    private static ProfileRule range(Range.Kind kind, ProfileField field, long minimum, long maximum) {
        return new Range(kind, field, minimum, maximum);
    }

    private static ProfileRule group(Combination.Kind kind, List<ProfileRule> children) {
        return new Combination(kind, children);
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

    /** 공고문 목차 기호: 가. 1) A. (나) (1) ① ⅰ. 같은 앞머리. 기호만 있는 이름은 그대로 둔다. */
    private static final Pattern OUTLINE_MARKER = Pattern.compile(
            "^\\s*(?:\\(\\s*(?:[가-힣]|\\d{1,2}|[A-Za-z])\\s*\\)|(?:[가-힣]|\\d{1,2}|[A-Za-z]|[ⅰ-ⅹⅠ-Ⅹ])\\s*[.)](?!\\d)|[①-⑳])\\s*");

    private static String displayName(String value) {
        String text = value == null ? "" : value.strip();
        String stripped = OUTLINE_MARKER.matcher(text).replaceFirst("").strip();
        return stripped.isEmpty() ? text : stripped;
    }

    private static String compact(String value) {
        return value == null ? "" : value.replaceAll("\\s+", "");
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
