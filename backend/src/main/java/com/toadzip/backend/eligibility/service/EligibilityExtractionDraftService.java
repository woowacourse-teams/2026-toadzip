package com.toadzip.backend.eligibility.service;

import com.toadzip.backend.correction.extraction.dto.SavedAnnouncementPdfExtraction;
import com.toadzip.backend.correction.extraction.service.AnnouncementPdfExtractionService;
import com.toadzip.backend.eligibility.domain.EligibilityContent;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.Document;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.Source;
import com.toadzip.backend.eligibility.domain.ExtractedEligibilityDraft.Unit;
import com.toadzip.backend.eligibility.domain.IncomeStandard;
import com.toadzip.backend.eligibility.dto.EligibilityRequests.DraftFromExtraction;
import com.toadzip.backend.eligibility.dto.EligibilityRequests.DraftVersion;
import com.toadzip.backend.eligibility.dto.EligibilityRequests.SaveDraft;
import com.toadzip.backend.eligibility.dto.EligibilityResponses.ExtractionDraft;
import com.toadzip.backend.eligibility.dto.EligibilityResponses.RuleSet;
import com.toadzip.backend.eligibility.exception.EligibilityDraftUnavailableException;
import com.toadzip.backend.eligibility.exception.InvalidEligibilityException;
import com.toadzip.backend.eligibility.repository.EligibilityDraftSourceRepository;
import com.toadzip.backend.eligibility.repository.EligibilityRegionMembership;
import com.toadzip.backend.eligibility.repository.ExtractedEligibilityReader;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.region.repository.RegionSearchRepository;
import com.toadzip.backend.region.repository.RegionSearchResult;
import com.toadzip.backend.search.domain.ProvinceAlias;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * PDF 보정 화면의 최신 추출 결과(AI 신청자격)와 지금 공급(확정한 공고의 정본. 확정 전 공고는 공급이 없어 만들지 못한다)으로 신청자격을
 * 만들어 곧바로 공개한다.
 * 저장·공개는 관리자 초안 저장·공개(EligibilityRuleSetService)를 그대로 타서 검증·잠금·관계형 투영을 함께 한다.
 */
@Service
@PreAuthorize("hasRole('ADMIN')")
public class EligibilityExtractionDraftService {
    private static final Logger log = LoggerFactory.getLogger(EligibilityExtractionDraftService.class);
    private static final int MAX_LOGGED_KIND = 64;
    private final AnnouncementPdfExtractionService extractions;
    private final ExtractedEligibilityReader reader;
    private final EligibilityDraftSourceRepository sources;
    private final EligibilityDraftUnits draftUnits;
    private final EligibilityRuleSetService ruleSets;
    private final EligibilityRegionMembership regions;
    private final RegionSearchRepository regionSearch;

    public EligibilityExtractionDraftService(
            AnnouncementPdfExtractionService extractions,
            ExtractedEligibilityReader reader,
            EligibilityDraftSourceRepository sources,
            EligibilityDraftUnits draftUnits,
            EligibilityRuleSetService ruleSets,
            EligibilityRegionMembership regions,
            RegionSearchRepository regionSearch) {
        this.extractions = extractions;
        this.reader = reader;
        this.sources = sources;
        this.draftUnits = draftUnits;
        this.ruleSets = ruleSets;
        this.regions = regions;
        this.regionSearch = regionSearch;
    }

    /** 저장과 공개를 한 트랜잭션으로 묶는다. 공개가 막히면 초안 저장도 남기지 않는다. 근거가 붙은 요건을 모두 판정에 쓴다. */
    @Transactional
    public ExtractionDraft create(long announcementId, DraftFromExtraction request) {
        return create(announcementId, request, Set.of());
    }

    /**
     * 자동 공개용. unconfirmedRequirements(원문 대조로 뜻을 확인하지 못한 요건의 근거 경로)는 판정하지 않고
     * '공고문에서 확인할 자격' 목록으로 둔다. 판정이 넓어지는 대신 확인하지 못한 요건으로 신청자를 떨어뜨리지 않는다.
     */
    @Transactional
    public ExtractionDraft create(long announcementId, DraftFromExtraction request,
            Set<String> unconfirmedRequirements) {
        SavedAnnouncementPdfExtraction latest = latest(announcementId, request.pdfSha256());
        String url = sources.attachmentUrl(announcementId, latest.fileName()).orElseThrow(() ->
                new EligibilityDraftUnavailableException(
                        "추출한 PDF(" + latest.fileName() + ")가 공고 첨부에 없어 원문 주소를 알 수 없습니다. 공고 첨부의 PDF로 추출해 주세요."));
        LocalDate referenceDate = sources.postedDate(announcementId).orElseThrow(() ->
                new EligibilityDraftUnavailableException("모집공고일이 없어 신청자격 기준일을 정할 수 없습니다. 공고 정보를 먼저 채워 주세요."));
        Source source = source(latest, url, referenceDate,
                draftUnits.units(announcementId).stream().map(this::normalized).toList(),
                path -> !unconfirmedRequirements.contains(path));
        ExtractedEligibilityDraft.Draft draft = ExtractedEligibilityDraft.build(source);
        try {
            RuleSet saved = ruleSets.save(announcementId,
                    new SaveDraft(request.expectedDraftId(), request.expectedRevision(), draft.content()));
            warnUnknownKinds(announcementId, source.eligibility());
            // 보정을 적용하면 신청자격도 곧바로 사용자에게 반영한다(사용자 결정). 공고가 아직 공개 전이면 저장만 한다.
            if (!ruleSets.publishable(announcementId)) {
                List<String> notices = new ArrayList<>(draft.notices());
                notices.add("공고가 아직 공개 전이라 신청자격은 저장만 했습니다. 공고를 공개한 뒤 신청자격을 다시 반영하면 사용자에게 보입니다.");
                return new ExtractionDraft(saved, false, List.copyOf(notices));
            }
            RuleSet published = ruleSets.publish(announcementId, new DraftVersion(saved.id(), saved.revision()));
            return new ExtractionDraft(published, true, draft.notices());
        } catch (InvalidEligibilityException invalid) {
            // 작성 규칙을 통과하지 못한 초안은 저장·공개하지 않는다. 관리자가 할 일을 이유와 함께 알린다.
            throw new EligibilityDraftUnavailableException("AI 추출로 만든 초안이 신청자격 작성 규칙을 통과하지 못했습니다("
                    + invalid.getMessage() + "). 공고문을 확인해 PDF를 다시 추출하거나 직접 작성해 주세요.");
        }
    }

    /**
     * 보정 적용 전 신청자격 탭이 보이는 서버 변환 결과. 공급행에 잇지 않고 저장하지도 않는다.
     * 적용 전이라 첨부 주소나 모집공고일이 아직 없을 수 있어, 없으면 비운 채 보인다.
     */
    public EligibilityContent preview(long announcementId, String pdfSha256) {
        SavedAnnouncementPdfExtraction latest = latest(announcementId, pdfSha256);
        return ExtractedEligibilityDraft.preview(source(latest,
                sources.attachmentUrl(announcementId, latest.fileName()).orElse(null),
                sources.postedDate(announcementId).orElse(null), List.of(), path -> true));
    }

    /**
     * 계약에 없는 종류의 요건·가산은 판정에서 빠진다. 어느 공고에서 얼마나 빠지는지 셀 수 있게 초안 저장마다 한 번 남긴다.
     * 이 저장은 공고 보정·자동 공개의 트랜잭션 안에서도 불리고 그쪽이 되돌릴 수 있으므로, 커밋된 뒤에 남긴다.
     * 저장하지 않는 미리보기에서는 남기지 않는다.
     */
    static void warnUnknownKinds(long announcementId, ExtractedEligibility eligibility) {
        if (eligibility.unknownKinds().isEmpty()) {
            return;
        }
        Runnable warn = () -> eligibility.unknownKinds().forEach(unknown -> log.warn(
                "event=eligibility.extraction.unknown_kind announcementId={} kind={} path={}", announcementId,
                loggable(unknown.written()), unknown.path()));
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            warn.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                warn.run();
            }
        });
    }

    /** 모델이 쓴 값이라 로그 한 줄을 가르지 못하게 제어 문자와 유니코드 줄·문단 구분자를 지우고 길이를 줄여 기록한다. */
    static String loggable(String written) {
        String cleaned = written.replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}]", " ");
        return cleaned.length() <= MAX_LOGGED_KIND ? cleaned : cleaned.substring(0, MAX_LOGGED_KIND);
    }

    private SavedAnnouncementPdfExtraction latest(long announcementId, String pdfSha256) {
        SavedAnnouncementPdfExtraction latest = extractions.latest(announcementId);
        if (latest == null) {
            throw new EligibilityDraftUnavailableException("PDF 추출 결과가 없습니다. 공고 PDF를 먼저 추출해 주세요.");
        }
        if (pdfSha256 == null || !pdfSha256.equalsIgnoreCase(latest.pdfSha256())) {
            throw new EligibilityDraftUnavailableException(
                    "화면의 PDF와 최신 추출 결과가 다릅니다. 화면을 새로 고친 뒤 다시 만들어 주세요.");
        }
        return latest;
    }

    private Source source(SavedAnnouncementPdfExtraction latest, String url, LocalDate referenceDate, List<Unit> units,
            Predicate<String> judged) {
        List<RegionSearchResult> catalog = regionSearch.findByKeyword("");
        return new Source(
                referenceDate,
                new Document(latest.fileName(), url, latest.extraction().totalPages(), latest.pdfSha256().toLowerCase()),
                units,
                reader.read(latest.extraction().json()),
                incomeTables(),
                name -> regionCodes(catalog, name),
                judged);
    }

    /** 저장된 공급유형 코드를 화면 이름(행복주택 등)으로, 지역은 판정이 아는 코드만 남긴다. */
    private Unit normalized(Unit unit) {
        return new Unit(unit.key(), unit.complexLabel(), unit.typeLabel(), unit.exclusiveArea(), unit.housingComplexId(),
                unit.housingTypeId(), rentalLabel(unit.rentalType()),
                unit.regionCodes().stream().filter(regions::isKnown).toList(), unit.targets(), unit.supplyHouseholdCount());
    }

    private static String rentalLabel(String stored) {
        if (stored == null) {
            return null;
        }
        try {
            return RentalType.fromStoredValue(stored).legacyStoredValue();
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    private Map<String, Long> incomeTables() {
        return ruleSets.incomeStandards().stream()
                .collect(Collectors.toMap(table -> table.kind() + ":" + table.baseYear(), IncomeStandard::id));
    }

    /**
     * 공고의 지역 이름을 코드로 바꾼다. 시·도 이름이면 시·도 코드, 시군구 이름이면 그 시군구(구가 나뉜 시는 모든 구) 코드다.
     * 시·도 없이 쓴 구 이름이 여러 시·도에 있으면(중구, 강서구) 어느 곳인지 알 수 없어 빈 목록(직접 확인)이다.
     */
    static List<String> regionCodes(List<RegionSearchResult> catalog, String name) {
        String wanted = name.replaceAll("\\s+", " ").strip();
        Set<String> provinces = new LinkedHashSet<>();
        Set<String> districts = new LinkedHashSet<>();
        for (RegionSearchResult region : catalog) {
            // 지역 목록에는 읍·면·동(10자리)도 있지만 신청자격 지역은 시·도·시군구 단위로만 둔다.
            if (region.regionCode().length() != 5) {
                continue;
            }
            if (isProvince(region.provinceName(), wanted)) {
                provinces.add(region.regionCode().substring(0, 2));
            } else if (wanted.equals(region.displayName()) || region.displayName().startsWith(wanted + " ")
                    || wanted.equals(region.districtName())
                    || (region.districtName() != null && region.districtName().startsWith(wanted + " "))) {
                districts.add(region.regionCode());
            }
        }
        if (!provinces.isEmpty()) {
            return List.copyOf(provinces);
        }
        long provinceCount = districts.stream().map(code -> code.substring(0, 2)).distinct().count();
        return provinceCount == 1 ? List.copyOf(districts) : List.of();
    }

    /**
     * 공고문은 시·도를 정식 이름 말고 '부산', '경남', '전라남도'로도 적는다(LH 모집권역 목록은 모두 두 글자 이름이다). '광주'는 광주광역시로
     * 읽는다. 경기도 광주시는 '광주시'로 적혀 시군구 이름으로 찾는다.
     */
    private static boolean isProvince(String provinceName, String wanted) {
        return provinceName.equals(ProvinceAlias.officialName(wanted))
                || wanted.length() == 2 && provinceName.contains(wanted);
    }
}
