package com.toadzip.backend.ingest.lh.refinement.service;

import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogSourceView;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.repository.LhAnnouncementCatalogEntryRepository;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.repository.LhAnnouncementCatalogSourceReader;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementCollectionCandidateResolver;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementCollectionCandidateResolver.Candidate;
import com.toadzip.backend.ingest.lh.translation.LhAnnouncementTranslator;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionScope;
import com.toadzip.backend.ingest.refinement.domain.RefinementOutcome;
import com.toadzip.backend.ingest.refinement.dto.AnnouncementRefinementReport;
import com.toadzip.backend.ingest.refinement.service.AgencyRefinementRun;
import com.toadzip.backend.ingest.refinement.service.RefinementAttempt;
import com.toadzip.backend.ingest.refinement.service.RevisionLinker.LinkResult;
import com.toadzip.backend.ingest.refinement.service.SourceRefinementRunner;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.springframework.stereotype.Service;

/**
 * LH 공고 정제. 최신 공고목록의 임대 공고를 공고일·공고 ID 순(원공고 먼저)으로 공고마다 한 트랜잭션에서 정제한다.
 * 같은 입력이면 두 번째 실행은 아무것도 바꾸지 않는다. 한 공고가 실패하면 그 공고만 되돌리고 다음 공고를 계속하며, 실행 소유권을
 * 잃은 경우만은 실패로 삼키지 않고 바로 멈춘다. 전체 정제({@link #refineAll()})와, 수집이 요청 묶음을 마칠 때마다 그 공고만
 * 정제하는 묶음 정제({@link #begin()})가 같은 정제기를 쓴다.
 */
@Service
public class LhAnnouncementRefinementService {

    private final LhAnnouncementCatalogSourceReader catalog;
    private final HousingComplexRepository housingComplexes;
    private final LhAnnouncementRefiner refiner;
    private final SourceRefinementRunner runner;
    private final LhAnnouncementCatalogEntryRepository catalogEntries;
    private final Clock clock;

    public LhAnnouncementRefinementService(LhAnnouncementCatalogSourceReader catalog,
            HousingComplexRepository housingComplexes, LhAnnouncementRefiner refiner, SourceRefinementRunner runner,
            LhAnnouncementCatalogEntryRepository catalogEntries, Clock clock) {
        this.catalog = catalog;
        this.housingComplexes = housingComplexes;
        this.refiner = refiner;
        this.runner = runner;
        this.catalogEntries = catalogEntries;
        this.clock = clock;
    }

    public AnnouncementRefinementReport refineAll() {
        IngestExecutionScope.requireHeld();
        List<LhAnnouncementCatalogSourceView> targets = catalog.findAllPresentRentalHousingAnnouncements();
        IngestExecutionScope.beginWork("LH 공고 정제", "공고", targets.size());
        Run run = new Run(true);
        run.refine(targets);
        run.finishAll();
        return run.report();
    }

    /** 한 원천만 다시 정제한다. 보류·휴지통은 해결하지 않고, 다른 묶음의 읽기 실패도 그대로 둔다. */
    AnnouncementRefinementReport retry(LhAnnouncementCatalogSourceView target, boolean collected) {
        return begin().retry(target, collected);
    }

    /** 수집 실행 하나 동안 요청 묶음마다 이어 정제하고 결과를 누적할 정제 실행을 시작한다. */
    public Run begin() {
        IngestExecutionScope.requireHeld();
        return new Run(false);
    }

    /**
     * LH가 정하는 것(어떤 목록 행을 언제 정제하는지, 정제를 마친 시각, 준비 단지 집계)만 갖고, 실행·집계·정정 재연결·보고서는 게시판 기관과
     * 같은 {@link AgencyRefinementRun}이 한다.
     */
    public final class Run {

        private final AgencyRefinementRun<LhAnnouncementCatalogSourceView> run;
        private final LhAnnouncementComplexLinker.Tally complexes = new LhAnnouncementComplexLinker.Tally();
        private final Set<String> refinedPanIds = new HashSet<>();
        private LhComplexIndex index;

        private Run(boolean reportProgress) {
            AgencyRefinementRun<LhAnnouncementCatalogSourceView> started = runner.begin(AgencyCode.LH,
                    LhAnnouncementCatalogSourceView::getSourceKey, LhAnnouncementRefinementService::announcementKey);
            run = reportProgress ? started.reportingProgress() : started;
        }

        /** 수집이 한 요청 묶음을 마치면, 그 묶음의 수집 대상(공고 ID와 목록 행)만 정제한다. */
        public void refineBundle(List<Candidate> bundle) {
            refineBundle(bundle.stream().map(Candidate::panId).distinct().toList(),
                    bundle.stream().map(candidate -> candidate.sourceAnnouncementKey().substring(
                            LhAnnouncementCollectionCandidateResolver.CATALOG_SOURCE_PREFIX.length())).toList());
        }

        /**
         * 요청 묶음에서 받은 최신 공고목록 행만 정제한다. 같은 공고 ID의 다른 조회 조건 행은 그 묶음을 다 받은 뒤 정제하므로
         * 아직 받지 못한 원천 위에서 정제하지 않는다.
         */
        public void refineBundle(Collection<String> panIds, Collection<String> catalogSourceKeys) {
            run.refineFound("LH 묶음 " + panIds.stream().findFirst().orElse(""),
                    () -> ordered(catalog.findAllByPanIdInAndPresentInLatestCatalogTrue(panIds).stream()
                            .filter(LhAnnouncementCatalogSourceView::isRentalHousingAnnouncement)
                            .filter(view -> catalogSourceKeys.contains(view.getSourceKey())).toList()),
                    this::refineCollected);
        }

        /**
         * 묶음으로 받은 목록 행을 정제하고, 공고를 마무리했으면 같은 트랜잭션에서 정제를 마친 시각을 남긴다. 정제가 실패해
         * 되돌려지거나, 상세가 아직 비어 있어 공고를 만들지 못했거나, 원공고를 아직 찾지 못한 정정공고면 시각을 남기지 않아
         * 증분 수집이 그 공고를 다시 받는다.
         */
        private RefinementOutcome refineCollected(LhAnnouncementCatalogSourceView target, RefinementAttempt attempt) {
            RefinementOutcome outcome = refine(target, attempt);
            if (!outcome.waitsForSources() && attempt.link() != LinkResult.UNLINKED) {
                catalogEntries.markRefined(target.getSourceKey(), clock.instant());
            }
            return outcome;
        }

        /** 수집이 예외로 멈췄을 때 그때까지 정제하며 본 실패를 실패 목록에 남긴다. */
        public void abandon(RuntimeException stopped) {
            run.abandon(stopped);
        }

        /**
         * 마무리: 이번 실행에서 목록 값이 바뀌었지만 묶음 수집 대상이 아니었던 공고(종료 정책 밖 공고)를 정제하고, 정제 때
         * 원공고를 찾지 못한 정정·취소공고를 원공고가 정제된 뒤 다시 잇는다. 수집 대상으로 골랐지만 묶음을 다 받지 못한
         * 공고는 정제하지 않고 이전 값을 유지한다. 끝으로 이번 실행의 정제 실패를 실패 목록에 맞춘다. everyRequestRead는 수집이
         * 모든 요청을 실패 없이 읽었는지다.
         */
        public void finish(Instant changedSince, Collection<String> collectedPanIds, boolean everyRequestRead) {
            Predicate<LhAnnouncementCatalogSourceView> changed = view -> view.getChangedAt() != null
                    && !view.getChangedAt().isBefore(changedSince);
            run.refineFound("LH 마무리 정제", () -> ordered(catalog.findAllPresentRentalHousingAnnouncements().stream()
                    .filter(view -> !refinedPanIds.contains(view.getPanId()))
                    .filter(view -> !collectedPanIds.contains(view.getPanId())).filter(changed).toList()),
                    this::refine);
            relinkUnlinkedRevisions();
            run.recordFailures(everyRequestRead);
        }

        /** 전체 정제의 마무리: 원공고를 찾지 못한 정정·취소공고를 다시 잇고, 정제 실패를 실패 목록에 맞춘다. */
        private void finishAll() {
            relinkUnlinkedRevisions();
            run.recordFailures(true);
        }

        /**
         * LH 공고목록에는 정정·취소공고와 원공고를 잇는 값이 없어 원공고를 하나로 정하지 못할 수 있다. 그런 공고를 다시 정제해 잇고
         * 원공고의 준비 단지를 이어받게 한다. 정제를 마친 시각은 남기지 않아 증분 수집이 한 번 더 받는다.
         */
        private void relinkUnlinkedRevisions() {
            run.relinkUnlinked("LH 정정 재연결", keys -> catalog.findAllByPanIdInAndPresentInLatestCatalogTrue(
                            keys.stream().map(key -> key.idOf(AgencyCode.LH)).toList()).stream()
                    .filter(LhAnnouncementCatalogSourceView::isRentalHousingAnnouncement).toList(), this::refine);
        }

        private AnnouncementRefinementReport retry(LhAnnouncementCatalogSourceView target, boolean collected) {
            if (collected) {
                run.refine(List.of(target), this::refineCollected);
            }
            else {
                run.refine(List.of(target), this::refine);
            }
            AnnouncementRefinementReport result = report();
            if (result.held().isEmpty() && result.trashed() == 0) {
                run.recordFailures(false);
            }
            return result;
        }

        /** 전체 정제: 이미 읽은 대상을 정제한다. */
        private void refine(List<LhAnnouncementCatalogSourceView> targets) {
            run.refine(ordered(targets), this::refine);
        }

        private List<LhAnnouncementCatalogSourceView> ordered(List<LhAnnouncementCatalogSourceView> targets) {
            List<LhAnnouncementCatalogSourceView> ordered = targets.stream()
                    .sorted(Comparator.comparing((LhAnnouncementCatalogSourceView view) -> view.noticeLocalDate()
                                    .orElse(LocalDate.MIN))
                            .thenComparing(LhAnnouncementRefinementService::isRevision)
                            .thenComparing(LhAnnouncementCatalogSourceView::getPanId)).toList();
            ordered.forEach(target -> refinedPanIds.add(target.getPanId()));
            return ordered;
        }

        private RefinementOutcome refine(LhAnnouncementCatalogSourceView target, RefinementAttempt attempt) {
            if (index == null) {
                index = LhComplexIndex.of(housingComplexes.findAll());
            }
            // 이 공고의 준비 단지 집계는 커밋된 뒤에만 실행 집계에 합친다.
            LhAnnouncementComplexLinker.Tally attemptComplexes = new LhAnnouncementComplexLinker.Tally();
            attempt.afterCommit(() -> complexes.add(attemptComplexes));
            return refiner.refine(target, index, attempt, attemptComplexes);
        }

        public AnnouncementRefinementReport report() {
            return run.report().withAgencyComplexes(complexes.toCounts());
        }
    }

    /** LH 실패 기록의 키는 공고목록 원천 키라, 끝의 공고 ID로 그 원천을 따르는 공고의 원천 키를 만든다. */
    private static String announcementKey(String catalogSourceKey) {
        return SourceKey.of(AgencyCode.LH, catalogSourceKey.substring(catalogSourceKey.lastIndexOf(':') + 1)).value();
    }

    /** 같은 공고일이면 원공고를 먼저 정제해 정정·취소공고가 원공고와 그 준비 단지 연결을 찾게 한다. */
    private static boolean isRevision(LhAnnouncementCatalogSourceView view) {
        String name = view.getAnnouncementName();
        return name != null && LhAnnouncementTranslator.REVISION_RULE.publicationType(name).isPresent();
    }
}
