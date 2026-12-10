package com.toadzip.backend.ingest.lh.refinement.service;

/** LH 상세 원천 값을 해석할 수 없을 때 던진다. 공고 한 건의 정제 저장을 되돌리는 신호다. */
public class LhAnnouncementEnrichmentRejectedException extends RuntimeException {

    LhAnnouncementEnrichmentRejectedException(String detail) {
        super(detail);
    }
}
