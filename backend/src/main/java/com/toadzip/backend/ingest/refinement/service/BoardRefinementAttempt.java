package com.toadzip.backend.ingest.refinement.service;

import com.toadzip.backend.ingest.refinement.domain.BoardRefinementOutcome;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementRefiner.Result;
import com.toadzip.backend.ingest.refinement.service.RevisionLinker.LinkResult;

/**
 * 원천 하나를 정제하는 동안 모은 집계. 정제가 커밋된 뒤에만 실행 집계에 합쳐야 하므로, 롤백된 원천의 정정 연결이 실행 집계에 남지
 * 않는다.
 */
public final class BoardRefinementAttempt {

    private LinkResult link;

    public void recordLink(LinkResult link) {
        this.link = link;
    }

    /**
     * 공통 정제 결과를 게시판 정제 결과로 나누고, 정정 연결을 시도했으면 그 결과를 남긴다. 게시판 원천은 공고명·게시일·원문 URL을 반드시
     * 저장하므로 값이 빠진 원천은 정제 실패로 본다.
     */
    public BoardRefinementOutcome outcomeOf(Result result) {
        return switch (result.kind()) {
            case TRASHED -> BoardRefinementOutcome.TRASHED;
            case VALUES_MISSING -> throw new IllegalArgumentException("공고명·게시일·원문 URL이 없는 게시판 원천입니다.");
            case CREATED -> {
                recordLink(result.link());
                yield BoardRefinementOutcome.CREATED;
            }
            case ADOPTED -> {
                recordLink(result.link());
                if (result.changed() || result.link() == LinkResult.LINKED) {
                    yield BoardRefinementOutcome.UPDATED;
                }
                yield result.reviewNewlyRequired() ? BoardRefinementOutcome.REVIEW_REQUIRED
                        : BoardRefinementOutcome.UNCHANGED;
            }
        };
    }

    /** 이 원천에서 정정 연결을 시도했으면 그 결과, 아니면 null. */
    public LinkResult link() {
        return link;
    }
}
