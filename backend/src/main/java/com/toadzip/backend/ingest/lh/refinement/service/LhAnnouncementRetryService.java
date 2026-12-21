package com.toadzip.backend.ingest.lh.refinement.service;

import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.collection.domain.ExternalDataSource;
import com.toadzip.backend.ingest.exception.InvalidIngestRequestException;
import com.toadzip.backend.ingest.failure.domain.IngestFailureStatus;
import com.toadzip.backend.ingest.failure.exception.IngestFailureReviewNotFoundException;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogSourceView;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.repository.LhAnnouncementCatalogEntryRepository;
import com.toadzip.backend.ingest.lh.collection.repository.external.LhAnnouncementUnavailableException;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementCandidateCollector;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementCollectionCandidateResolver;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionScope;
import com.toadzip.backend.ingest.refinement.domain.AnnouncementRefinementFailureReason;
import com.toadzip.backend.ingest.refinement.domain.RefinementOutcome;
import com.toadzip.backend.ingest.refinement.repository.AnnouncementRefinementFailureRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class LhAnnouncementRetryService {

    private final AnnouncementRefinementFailureRepository failures;
    private final LhAnnouncementCatalogEntryRepository catalog;
    private final LhAnnouncementCollectionCandidateResolver candidates;
    private final LhAnnouncementCandidateCollector collector;
    private final LhAnnouncementRefinementService refinement;

    public enum Mode {
        REFINE, RECOLLECT
    }

    /** 웹 요청이 실행 잠금을 보유한다. 외부 조회, 원천 저장, 공고 정제는 각각 기존 트랜잭션 경계를 따른다. */
    public void retry(long failureId, Mode mode) {
        IngestExecutionScope.requireHeld();
        var failure = failures.findById(failureId).orElseThrow(IngestFailureReviewNotFoundException::new);
        if (failure.getProvider() != AgencyCode.LH || failure.getStatus() != IngestFailureStatus.PENDING
                || failure.getReason() != AnnouncementRefinementFailureReason.SOURCE_REFINEMENT_FAILED) {
            throw new InvalidIngestRequestException("미해결 LH 공고 정제 오류만 다시 처리할 수 있습니다.");
        }
        var target = currentTarget(failure.getSourceKey());
        if (mode == Mode.RECOLLECT) {
            recollect(target);
        }
        var report = refinement.retry(target, mode == Mode.RECOLLECT);
        if (report.trashed() > 0) {
            throw new InvalidIngestRequestException("휴지통에 있는 공고입니다. 공고를 복원한 뒤 다시 정제하세요.");
        }
        if (report.held().containsKey(RefinementOutcome.SOURCES_MISSING.name())) {
            throw new InvalidIngestRequestException("저장된 상세가 없습니다. 상세를 다시 수집하세요.");
        }
        if (report.held().containsKey(RefinementOutcome.VALUES_MISSING.name())) {
            throw new InvalidIngestRequestException("공고명, 게시일 또는 원문 주소가 없습니다. 목록 원천을 확인하세요.");
        }
        if (!report.held().isEmpty()) {
            throw new InvalidIngestRequestException("공급 유형을 확인할 수 없습니다. 목록 원천을 확인하세요.");
        }
    }

    private LhAnnouncementCatalogSourceView currentTarget(String sourceKey) {
        return catalog.findAllBySourceKeyIn(List.of(sourceKey)).stream()
                .map(LhAnnouncementCatalogSourceView::of)
                .filter(LhAnnouncementCatalogSourceView::isPresentInLatestCatalog)
                .filter(LhAnnouncementCatalogSourceView::isRentalHousingAnnouncement)
                .findFirst().orElseThrow(() -> new InvalidIngestRequestException(
                        "최신 LH 공고 목록에 해당 임대 공고가 없습니다. 목록 원천을 확인하세요."));
    }

    private void recollect(LhAnnouncementCatalogSourceView target) {
        var report = collector.collect(ExternalDataSource.LH_ANNOUNCEMENT_DETAIL, candidates.retryCandidate(target));
        if (report.rateLimitedRequestCount() > 0) {
            throw new LhAnnouncementUnavailableException("LH 호출 한도에 도달했습니다. 나중에 다시 시도하세요.", true);
        }
        if (report.successfulRequestCount() != 1 || report.storedRowCount() == 0) {
            throw new LhAnnouncementUnavailableException("LH 상세를 받지 못해 정제하지 않았습니다. 수집 오류를 확인하세요.");
        }
    }
}
