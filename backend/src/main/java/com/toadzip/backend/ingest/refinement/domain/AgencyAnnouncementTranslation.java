package com.toadzip.backend.ingest.refinement.domain;

import com.toadzip.backend.announcement.domain.AgencyAnnouncementSnapshot;
import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.ingest.domain.SourceAttachment;
import java.util.List;

/**
 * 기관 원천 하나를 번역한 결과. 기관마다 다른 원천 모양은 여기서 끝나고, 정제는 이 값만 본다.
 *
 * @param key 공고가 따를 원천 키. 새 공고의 원천 식별자도 된다.
 * @param attachments 공고문으로 붙일 원천 첨부. 원천이 첨부를 읽지 못했거나 첨부를 원천 행으로 맞추는 기관(LH)이면 null이고, 정제는 이미
 *         붙인 첨부를 그대로 둔다.
 * @param complexHints 원천 순서의 준비 단지 힌트. 원천이 단지를 주지 않거나 읽지 못했으면 null이고, 정제는 준비 단지를 그대로 둔다.
 * @param continuesOnly 이미 있는 공고를 고치거나 그 공고를 정정·취소할 때만 쓸 번역인지. 새 공고로 다루기에는 원천이 모자란 공고다.
 */
public record AgencyAnnouncementTranslation(
        SourceKey key,
        AgencyAnnouncementSnapshot snapshot,
        List<SourceAttachment> attachments,
        List<ComplexHint> complexHints,
        boolean continuesOnly
) {

    public AgencyAnnouncementTranslation(SourceKey key, AgencyAnnouncementSnapshot snapshot,
            List<SourceAttachment> attachments, List<ComplexHint> complexHints) {
        this(key, snapshot, attachments, complexHints, false);
    }
}
