package com.toadzip.backend.ingest.lh.collection.service;

import com.toadzip.backend.ingest.exception.InvalidIngestRequestException;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogSourceView;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.repository.LhAnnouncementCatalogSourceReader;
import com.toadzip.backend.ingest.lh.collection.dto.LhAnnouncementRequest;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * LH 공고 수집 요청을 정한다. 공고 수집은 최신 LH 공고목록에서 후보를 만든다.
 */
@Component
@RequiredArgsConstructor
public class LhAnnouncementCollectionCandidateResolver {

    /** 공고목록에서 정한 수집 후보의 진행 키 접두사. */
    public static final String CATALOG_SOURCE_PREFIX = "lh-catalog:";

    private final LhAnnouncementCatalogSourceReader catalogRepository;
    private final LhAnnouncementCollectionPolicy collectionPolicy;

    /** 최신 공고목록의 임대주택 공고 중 종료 정책 안의 공고를 목록의 조회 코드 그대로 수집 후보로 만든다. */
    public List<Candidate> resolveCatalogTargets() {
        return catalogRepository.findAllPresentRentalHousingAnnouncements().stream()
                .filter(collectionPolicy::isCollectionTarget)
                .map(this::catalogCandidate)
                .toList();
    }

    /**
     * 증분 수집 대상. 종료 정책 안의 공고 중 묶음 수집·정제를 마친 뒤 목록 행(이름·상태·공고일·마감일 등)이 바뀌었거나 아직
     * 마치지 못한 공고다. 목록 행이 그대로인 채 상세만 바뀐 공고는 주 1회 전체 수집이 받는다.
     */
    public List<Candidate> resolveIncrementalTargets() {
        List<LhAnnouncementCatalogSourceView> targets = catalogRepository.findAllPresentRentalHousingAnnouncements()
                .stream().filter(collectionPolicy::isCollectionTarget).toList();
        Set<String> unchanged = catalogRepository.findSourceKeysRefinedSinceChange(
                targets.stream().map(LhAnnouncementCatalogSourceView::getSourceKey).toList());
        return targets.stream()
                .filter(source -> !unchanged.contains(source.getSourceKey()))
                .map(this::catalogCandidate)
                .toList();
    }

    public Candidate retryCandidate(LhAnnouncementCatalogSourceView source) {
        if (!collectionPolicy.isCollectionTarget(source)) {
            throw new InvalidIngestRequestException("상세 수집 기간이 지난 공고입니다. 저장 원천으로 다시 정제하세요.");
        }
        return catalogCandidate(source);
    }

    private Candidate catalogCandidate(LhAnnouncementCatalogSourceView source) {
        LhAnnouncementRequest request = LhAnnouncementRequest.from(source);
        return new Candidate(CATALOG_SOURCE_PREFIX + source.getSourceKey(), "lhCatalogSource=" + source.getSourceKey(),
                request, source.getChangedAt(), source.getCollectedAt());
    }

    public record Candidate(
            String sourceAnnouncementKey,
            String sourceDescription,
            LhAnnouncementRequest request,
            Instant catalogChangedAt,
            Instant catalogCollectedAt
    ) {

        public String requestDescription() {
            return request.requestDescription();
        }

        public String panId() {
            return request.panId();
        }
    }
}
