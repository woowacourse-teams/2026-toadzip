package com.toadzip.backend.ingest.refinement.service;

import com.toadzip.backend.announcement.domain.AgencyAnnouncementSnapshot;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.refinement.domain.BoardRefinementOutcome;
import com.toadzip.backend.ingest.refinement.domain.RevisionRule;
import com.toadzip.backend.ingest.refinement.domain.SourceAttachment;
import com.toadzip.backend.ingest.refinement.service.RevisionLinker.LinkResult;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 기관 원천 하나를 공고로 정제하는 기관 공통 순서. 기관마다 다른 것은 번역 결과와 {@link Source}의 값뿐이다.
 * <ol>
 * <li>같은 원천 키를 따르는 공고 중 휴지통이 아닌 가장 작은 ID를 잠그고 DB 값으로 다시 읽는다. 따르는 공고가 모두 휴지통이면 건너뛴다.</li>
 * <li>없으면 공고명·게시일·원문 URL이 있을 때만 미확정 공고로 만들어 저장하고, 그다음 원천 행을 맞춘다.</li>
 * <li>있으면 원천 행을 먼저 맞추고 원천 값을 반영한다({@link Announcement#observeSource}). 원천을 따르지 않는 공고의 행 차이가 켠
 * 원천 확인은 반영이 지문을 남길 때 이미 확인한 지문이면 함께 꺼지므로, 순서를 바꾸면 확인한 원천에도 표시가 남는다.</li>
 * <li>원천 첨부를 공고문(PDF)으로 붙이고, 정정공고면 원공고에 잇는다.</li>
 * </ol>
 * 준비 단지 연결은 기관마다 대조 기준이 달라(LH 도로명 주소·원공고 이어받기, GH 지번) 기관 정제기가 이 결과의 공고로 한다.
 */
@Component
@RequiredArgsConstructor
public class AgencyAnnouncementRefiner {

    private final AnnouncementRepository announcements;
    private final SourceAttachmentWriter attachmentWriter;
    private final RevisionLinker revisionLinker;
    private final EntityManager entityManager;

    public Result refine(Source source) {
        List<Announcement> following = announcements.findAllFollowing(source.key().value());
        // 관리자 PDF 보정과 같은 공고를 동시에 쓰지 않도록 이어받을 공고를 잠그고 그 상태로 다시 판단한다.
        Optional<Announcement> existing = following.stream().filter(found -> !found.isAdminDeleted()).findFirst()
                .map(this::lockedLatest)
                .filter(found -> !found.isAdminDeleted());
        if (existing.isEmpty() && !following.isEmpty()) {
            return Result.held(Kind.TRASHED);
        }
        AgencyAnnouncementSnapshot snapshot = source.snapshot();
        if (existing.isEmpty() && !identifies(snapshot)) {
            return Result.held(Kind.VALUES_MISSING);
        }
        Announcement announcement;
        Kind kind;
        boolean changed = false;
        boolean reviewBefore = false;
        if (existing.isEmpty()) {
            announcement = announcements.save(Announcement.createFromSource(source.key(), source.agency(), snapshot));
            source.rows().accept(announcement);
            kind = Kind.CREATED;
        }
        else {
            announcement = existing.get();
            reviewBefore = announcement.isSourceReviewRequired();
            source.rows().accept(announcement);
            changed = announcement.observeSource(snapshot);
            kind = Kind.ADOPTED;
        }
        if (source.attachments() != null) {
            attachmentWriter.write(announcement, source.attachments());
        }
        LinkResult link = revisionLinker.link(announcement, source.revisionRule());
        return new Result(kind, announcement, changed, !reviewBefore && announcement.isSourceReviewRequired(), link);
    }

    /** 공고명·게시일·원문 URL이 있어야 새 공고를 만들 수 있다. */
    private static boolean identifies(AgencyAnnouncementSnapshot snapshot) {
        return snapshot.name() != null && snapshot.postedDate() != null && snapshot.originalUrl() != null;
    }

    /** 앞서 읽은 엔티티는 잠금 조회가 상태를 새로 읽지 않으므로 잠그면서 DB 값으로 다시 읽는다. */
    private Announcement lockedLatest(Announcement announcement) {
        entityManager.refresh(announcement, LockModeType.PESSIMISTIC_WRITE);
        return announcement;
    }

    /**
     * 기관 원천 하나를 번역한 값과 기관 차이.
     *
     * @param key 공고가 따를 원천 키. 새 공고의 원천 식별자도 된다.
     * @param rows 공고에 딸린 원천 행(LH 일정·첨부)을 맞춘다. 원천 행이 없는 기관은 아무것도 하지 않는다.
     * @param attachments 공고문으로 붙일 원천 첨부. 원천이 첨부를 읽지 못했거나 첨부를 원천 행으로 맞추는 기관이면 null이고, 이미 붙인
     *         첨부를 그대로 둔다.
     */
    public record Source(
            SourceKey key,
            AgencyCode agency,
            AgencyAnnouncementSnapshot snapshot,
            Consumer<Announcement> rows,
            List<SourceAttachment> attachments,
            RevisionRule revisionRule
    ) {

        /** 원천 행 없이 게시판 첨부만 붙이는 기관(SH·GH)의 원천. */
        public static Source board(SourceKey key, AgencyCode agency, AgencyAnnouncementSnapshot snapshot,
                List<SourceAttachment> attachments, RevisionRule revisionRule) {
            return new Source(key, agency, snapshot, announcement -> { }, attachments, revisionRule);
        }
    }

    /**
     * @param announcement 만들거나 이어받은 공고. 건너뛰었으면 null이다.
     * @param changed 이어받은 공고의 값이 원천으로 바뀌었는지
     * @param reviewNewlyRequired 이번 정제가 원천 확인을 새로 켰는지
     * @param link 정정 연결을 시도한 결과. 건너뛰었으면 null이다.
     */
    public record Result(Kind kind, Announcement announcement, boolean changed, boolean reviewNewlyRequired,
            LinkResult link) {

        private static Result held(Kind kind) {
            return new Result(kind, null, false, false, null);
        }

        /**
         * SH·GH 게시판 정제 결과로 나누고, 정정 연결을 시도했으면 그 결과를 attempt에 남긴다. 게시판 원천은 공고명·게시일·원문 URL을
         * 반드시 저장하므로 값이 빠진 원천은 정제 실패로 본다.
         */
        public BoardRefinementOutcome toBoardOutcome(BoardRefinementAttempt attempt) {
            return switch (kind) {
                case TRASHED -> BoardRefinementOutcome.TRASHED;
                case VALUES_MISSING -> throw new IllegalArgumentException("공고명·게시일·원문 URL이 없는 게시판 원천입니다.");
                case CREATED -> {
                    attempt.recordLink(link);
                    yield BoardRefinementOutcome.CREATED;
                }
                case ADOPTED -> {
                    attempt.recordLink(link);
                    if (changed || link == LinkResult.LINKED) {
                        yield BoardRefinementOutcome.UPDATED;
                    }
                    yield reviewNewlyRequired ? BoardRefinementOutcome.REVIEW_REQUIRED
                            : BoardRefinementOutcome.UNCHANGED;
                }
            };
        }
    }

    public enum Kind {
        CREATED,
        ADOPTED,
        /** 따르는 공고가 모두 휴지통이다. */
        TRASHED,
        /** 새 공고를 만들 공고명·게시일·원문 URL이 없다. */
        VALUES_MISSING
    }
}
