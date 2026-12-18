package com.toadzip.backend.ingest.sh.refinement.service;

import com.toadzip.backend.ingest.refinement.domain.BoardRefinementOutcome;
import com.toadzip.backend.announcement.domain.AgencyAnnouncementSnapshot;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.refinement.domain.BoardRevisionName;
import com.toadzip.backend.ingest.refinement.service.BoardRevisionLinker;
import com.toadzip.backend.ingest.refinement.service.BoardRevisionLinker.LinkResult;
import com.toadzip.backend.ingest.refinement.service.BoardRefinementAttempt;
import com.toadzip.backend.ingest.refinement.service.SourceAttachmentWriter;
import com.toadzip.backend.ingest.sh.collection.domain.ShAnnouncementSource;
import com.toadzip.backend.ingest.sh.translation.ShAnnouncementTranslation;
import com.toadzip.backend.ingest.sh.translation.ShAnnouncementTranslator;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * SH 원천 하나를 미확정 공고로 정제한다. 식별자는 원천 키(`SH:{게시글 번호}`)다. 원천 값은 {@link ShAnnouncementTranslator}가 읽고, 공고
 * 단지·공급행은 본문에 원천이 없으므로 만들지 않는다(PDF 보정에 맡긴다). 공개와 새 공고 알림은 하지 않는다. 공고문 PDF는 원천 첨부 식별자로
 * 한 번만 붙이고, 첨부를 못 읽은 원천은 그 부분을 그대로 둔다. 공고명이 정정 표시를 달고 있으면 원공고를 찾아 잇는다.
 */
@Component
@RequiredArgsConstructor
class ShAnnouncementRefiner {

    private final AnnouncementRepository announcements;
    private final SourceAttachmentWriter attachmentWriter;
    private final ShAnnouncementTranslator translator;
    private final BoardRevisionLinker revisionLinker;

    BoardRefinementOutcome refine(ShAnnouncementSource source, BoardRefinementAttempt attempt) {
        Optional<Announcement> existing = announcements.findBySourceAnnouncementIdentifier(source.getSourceKey())
                .flatMap(found -> announcements.findByIdForUpdate(found.getId()));
        if (existing.isPresent() && existing.get().isAdminDeleted()) {
            return BoardRefinementOutcome.TRASHED;
        }
        ShAnnouncementTranslation translation = translator.translate(source);
        AgencyAnnouncementSnapshot snapshot = translation.snapshot();
        BoardRefinementOutcome outcome = BoardRefinementOutcome.CREATED;
        Announcement announcement;
        if (existing.isEmpty()) {
            announcement = announcements.save(Announcement.createFromSource(SourceKey.parse(source.getSourceKey()),
                    AgencyCode.SH, snapshot));
        }
        else {
            announcement = existing.get();
            outcome = BoardRefinementOutcome.UNCHANGED;
        }
        boolean reviewBefore = announcement.isSourceReviewRequired();
        boolean changed = announcement.observeSource(snapshot);
        if (translation.attachments() != null) {
            attachmentWriter.write(announcement, translation.attachments());
        }
        LinkResult link = revisionLinker.link(announcement, BoardRevisionName::sh);
        attempt.recordLink(link);
        return outcome(outcome, changed || link == LinkResult.LINKED, !reviewBefore && announcement.isSourceReviewRequired());
    }

    private static BoardRefinementOutcome outcome(BoardRefinementOutcome base, boolean changed, boolean reviewRequired) {
        if (base == BoardRefinementOutcome.CREATED) {
            return base;
        }
        if (changed) {
            return BoardRefinementOutcome.UPDATED;
        }
        if (reviewRequired) {
            return BoardRefinementOutcome.REVIEW_REQUIRED;
        }
        return BoardRefinementOutcome.UNCHANGED;
    }
}
