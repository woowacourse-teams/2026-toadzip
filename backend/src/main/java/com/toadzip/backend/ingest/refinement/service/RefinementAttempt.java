package com.toadzip.backend.ingest.refinement.service;

import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.ingest.refinement.domain.RefinementOutcome;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementRefiner.Result;
import com.toadzip.backend.ingest.refinement.service.RevisionLinker.LinkResult;

/**
 * 원천 하나를 정제하는 동안 모은 집계. 정제가 커밋된 뒤에만 실행 집계에 합쳐야 하므로, 롤백된 원천의 정정 연결과 기관 집계가 실행
 * 집계에 남지 않는다.
 */
public final class RefinementAttempt {

    private SourceKey key;
    private LinkResult link;
    private Runnable afterCommit = () -> { };

    /** 공통 정제 결과를 기관 공통 결과로 나누고, 그 공고의 원천 키와 정정 연결 결과를 남긴다. */
    RefinementOutcome outcomeOf(SourceKey key, Result result) {
        this.key = key;
        this.link = result.link();
        return switch (result.kind()) {
            case TRASHED -> RefinementOutcome.TRASHED;
            case NOT_STARTED -> RefinementOutcome.UNTRANSLATABLE;
            case VALUES_MISSING -> RefinementOutcome.VALUES_MISSING;
            case CREATED -> RefinementOutcome.CREATED;
            case ADOPTED -> {
                if (result.changed() || result.link() == LinkResult.LINKED) {
                    yield RefinementOutcome.UPDATED;
                }
                yield result.reviewNewlyRequired() ? RefinementOutcome.REVIEW_REQUIRED : RefinementOutcome.UNCHANGED;
            }
        };
    }

    /** 이 원천의 정제가 커밋된 뒤에만 할 일을 남긴다. 기관이 따로 세는 집계를 실행 집계에 합칠 때 쓴다. */
    public void afterCommit(Runnable action) {
        this.afterCommit = action;
    }

    void committed() {
        afterCommit.run();
    }

    /** 공통 정제기까지 간 원천의 공고 원천 키. 그 전에 보류한 원천은 null이다. */
    SourceKey key() {
        return key;
    }

    /** 이 원천의 정정 연결 결과. 원공고를 기다리는 정정·취소공고는 공고를 만들지 않았어도 UNLINKED이고, 그 밖에 만들거나 이어받지 않았으면 null. */
    public LinkResult link() {
        return link;
    }
}
