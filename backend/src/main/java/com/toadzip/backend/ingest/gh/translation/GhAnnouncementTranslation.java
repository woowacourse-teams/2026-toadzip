package com.toadzip.backend.ingest.gh.translation;

import com.toadzip.backend.announcement.domain.AgencyAnnouncementSnapshot;
import com.toadzip.backend.ingest.refinement.service.SourceAttachmentWriter.SourceAttachment;
import java.util.List;

/**
 * GH 공고 하나를 번역한 결과다.
 *
 * @param districts 원천 순서의 지구(이름이 빈 지구는 뺐다). 원천이 지구를 읽지 못했으면 null이고, 정제는 준비 단지를 그대로 둔다.
 * @param attachments 공고 첨부. 원천이 첨부를 읽지 못했으면 null이고, 정제는 이미 붙인 첨부를 그대로 둔다.
 */
public record GhAnnouncementTranslation(
        AgencyAnnouncementSnapshot snapshot,
        List<GhDistrict> districts,
        List<SourceAttachment> attachments
) {
}
