package com.toadzip.backend.ingest.sh.translation;

import com.toadzip.backend.announcement.domain.AgencyAnnouncementSnapshot;
import com.toadzip.backend.ingest.refinement.service.SourceAttachmentWriter.SourceAttachment;
import java.util.List;

/**
 * SH 게시글 하나를 번역한 결과다.
 *
 * @param attachments 게시글 첨부. 원천이 첨부를 읽지 못했으면 null이고, 정제는 이미 붙인 첨부를 그대로 둔다.
 */
public record ShAnnouncementTranslation(AgencyAnnouncementSnapshot snapshot, List<SourceAttachment> attachments) {
}
