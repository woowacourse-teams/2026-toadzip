package com.toadzip.backend.ingest.refinement.service;

import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.ingest.refinement.service.RevisionLinker.LinkResult;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 한 번의 실행에서 정정·취소공고를 이은 수와, 그 시점에 원공고를 찾지 못해 마무리에서 다시 시도할 공고를 모은다. */
final class RevisionTally {

    private final Set<SourceKey> unlinked = new LinkedHashSet<>();
    private int linked;

    /** 정제가 커밋된 원천의 정정 연결 결과를 합친다. 공통 정제기까지 가지 못한 원천은 건너뛴다. */
    void commit(RefinementAttempt attempt) {
        if (attempt.key() == null) {
            return;
        }
        if (attempt.link() == LinkResult.UNLINKED) {
            unlinked.add(attempt.key());
            return;
        }
        // 이었거나, 이미 이어졌거나, 정정공고가 아니거나, 공고를 이어받지 못한 원천은 다시 시도할 대상이 아니다.
        unlinked.remove(attempt.key());
        if (attempt.link() == LinkResult.LINKED) {
            linked++;
        }
    }

    List<SourceKey> unlinkedKeys() {
        return List.copyOf(unlinked);
    }

    int linked() {
        return linked;
    }

    int unlinked() {
        return unlinked.size();
    }
}
