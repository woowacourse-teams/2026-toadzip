package com.toadzip.backend.ingest.gh.refinement.service;

import com.toadzip.backend.ingest.refinement.domain.BoardRefinementOutcome;
import com.toadzip.backend.announcement.domain.AgencyAnnouncementSnapshot;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.gh.collection.domain.GhAnnouncementSource;
import com.toadzip.backend.ingest.gh.translation.GhAnnouncementTranslation;
import com.toadzip.backend.ingest.gh.translation.GhAnnouncementTranslator;
import com.toadzip.backend.ingest.refinement.domain.BoardRevisionName;
import com.toadzip.backend.ingest.refinement.service.BoardRevisionLinker;
import com.toadzip.backend.ingest.refinement.service.BoardRevisionLinker.LinkResult;
import com.toadzip.backend.ingest.refinement.service.BoardRefinementAttempt;
import com.toadzip.backend.ingest.refinement.service.SourceAttachmentWriter;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * GH 원천 하나를 미확정 공고로 정제한다. 식별자는 원천 키(`GH:{공고 번호}`)다. 원천 값은 {@link GhAnnouncementTranslator}가 읽는다. 공개는
 * 관리자가 PDF 보정에서 요청할 때만 하므로 정제는 공개하지 않고 새 공고 알림도 쌓지 않는다. 공고문 PDF는 원천 첨부 식별자로 한 번만 붙이고,
 * 첨부를 못 읽은 원천은 이미 붙인 첨부를 그대로 둔다. 지구는 준비 단지로 맞추고 GH 제품 단지를 미리 고른다. 지구를 못 읽은 원천은 준비 단지를
 * 그대로 둔다.
 */
@Component
@RequiredArgsConstructor
class GhAnnouncementRefiner {

    private final AnnouncementRepository announcements;
    private final SourceAttachmentWriter attachmentWriter;
    private final GhAnnouncementTranslator translator;
    private final GhAnnouncementComplexLinker complexLinker;
    private final BoardRevisionLinker revisionLinker;

    BoardRefinementOutcome refine(GhAnnouncementSource source, GhComplexIndex index, BoardRefinementAttempt attempt) {
        Optional<Announcement> existing = announcements.findBySourceAnnouncementIdentifier(source.getSourceKey())
                .flatMap(found -> announcements.findByIdForUpdate(found.getId()));
        if (existing.isPresent() && existing.get().isAdminDeleted()) {
            return BoardRefinementOutcome.TRASHED;
        }
        GhAnnouncementTranslation translation = translator.translate(source);
        AgencyAnnouncementSnapshot snapshot = translation.snapshot();
        BoardRefinementOutcome outcome = BoardRefinementOutcome.CREATED;
        Announcement announcement;
        if (existing.isEmpty()) {
            announcement = announcements.save(Announcement.createFromSource(SourceKey.parse(source.getSourceKey()),
                    AgencyCode.GH, snapshot));
        }
        else {
            announcement = existing.get();
            outcome = BoardRefinementOutcome.UNCHANGED;
        }
        boolean reviewBefore = announcement.isSourceReviewRequired();
        boolean changed = announcement.observeSource(snapshot);
        LinkResult link = revisionLinker.link(announcement, BoardRevisionName::gh);
        attempt.recordLink(link);
        if (translation.districts() != null) {
            complexLinker.observe(announcement, translation.districts(), Optional.ofNullable(snapshot.supplyType()),
                    index);
        }
        if (translation.attachments() != null) {
            attachmentWriter.write(announcement, translation.attachments());
        }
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
