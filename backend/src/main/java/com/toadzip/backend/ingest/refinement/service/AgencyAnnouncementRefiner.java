package com.toadzip.backend.ingest.refinement.service;

import com.toadzip.backend.announcement.domain.AgencyAnnouncementSnapshot;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.ingest.refinement.domain.AgencyAnnouncementTranslation;
import com.toadzip.backend.ingest.refinement.domain.RefinementOutcome;
import com.toadzip.backend.ingest.refinement.domain.RevisionRule;
import com.toadzip.backend.ingest.refinement.service.RevisionLinker.LinkResult;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 기관 원천 하나를 공고로 정제하는 기관 공통 순서. 기관마다 다른 것은 번역 결과({@link AgencyAnnouncementTranslation})와 정정 표기
 * 규칙뿐이다.
 * <ol>
 * <li>같은 원천 키를 따르는 공고 중 휴지통이 아닌 가장 작은 ID를 잠그고 DB 값으로 다시 읽는다. 따르는 공고가 모두 휴지통이면 건너뛴다.</li>
 * <li>없으면 공고명·게시일·원문 URL이 있을 때만 미확정 공고로 만들어 저장하고, 그다음 원천 행을 맞춘다.</li>
 * <li>있으면 원천 행을 먼저 맞추고 원천 값을 반영한다({@link Announcement#observeSource}). 원천을 따르지 않는 공고의 행 차이가 켠
 * 원천 확인은 반영이 지문을 남길 때 이미 확인한 지문이면 함께 꺼지므로, 순서를 바꾸면 확인한 원천에도 표시가 남는다.</li>
 * <li>원천 첨부를 공고문(PDF)으로 붙이고, 정정공고면 원공고에 잇는다.</li>
 * </ol>
 * 준비 단지 연결은 기관마다 대조 기준이 달라(LH 도로명 주소·원공고 이어받기, GH 지번) 기관의 단지 연결기가 정제한 공고로 한다.
 */
@Component
@RequiredArgsConstructor
public class AgencyAnnouncementRefiner {

    private final AnnouncementRepository announcements;
    private final SourceAttachmentWriter attachmentWriter;
    private final RevisionLinker revisionLinker;
    private final EntityManager entityManager;

    /**
     * 원천 하나를 기관 번역기로 번역해 정제하고, 결과와 정정 연결을 attempt에 남긴다. 번역기가 공고 값으로 옮기지 못한 원천은 정제하지
     * 않고 보류한다.
     *
     * @param rows 공고에 딸린 원천 행(LH 일정)을 맞춘다. 원천 행이 없는 기관은 {@link SourceRows#NONE}이다
     * @param complexes 만들거나 이어받은 공고에 번역한 준비 단지 힌트를 맞춘다. 기관마다 대조 기준이 달라 기관의 단지 연결기가 한다
     */
    public <S> RefinementOutcome refine(AgencyAnnouncementTranslator<S> translator, S source,
            RefinementAttempt attempt, SourceRows rows,
            BiConsumer<Announcement, AgencyAnnouncementTranslation> complexes) {
        Optional<AgencyAnnouncementTranslation> translated = translator.translate(source);
        if (translated.isEmpty()) {
            return RefinementOutcome.UNTRANSLATABLE;
        }
        AgencyAnnouncementTranslation translation = translated.get();
        Result result = refine(translation, translator.revisionRule(), rows);
        if (result.announcement() != null) {
            complexes.accept(result.announcement(), translation);
        }
        return attempt.outcomeOf(translation.key(), result);
    }

    /** 공고에 딸린 원천 행을 공고에 맞추는 기관별 쓰기. 확정 공고처럼 원천을 따르지 않는 공고는 행을 지키고 차이만 알린다. */
    @FunctionalInterface
    public interface SourceRows {

        SourceRows NONE = announcement -> false;

        /** 원천 행을 공고에 맞추고, 원천을 따르지 않는 공고가 지킨 행이 원천과 다르면 true를 돌려준다. */
        boolean align(Announcement announcement);
    }

    private Result refine(AgencyAnnouncementTranslation translation, RevisionRule revisionRule,
            SourceRows rows) {
        SourceKey key = translation.key();
        List<Announcement> following = announcements.findAllFollowing(key.value());
        // 관리자 PDF 보정과 같은 공고를 동시에 쓰지 않도록 이어받을 공고를 잠그고 그 상태로 다시 판단한다.
        Optional<Announcement> existing = following.stream().filter(found -> !found.isAdminDeleted()).findFirst()
                .map(this::lockedLatest)
                .filter(found -> !found.isAdminDeleted());
        if (existing.isEmpty() && !following.isEmpty()) {
            return Result.held(Kind.TRASHED);
        }
        AgencyAnnouncementSnapshot snapshot = translation.snapshot();
        if (existing.isEmpty() && translation.continuesOnly()) {
            if (!revisionLinker.isRevision(snapshot.name(), revisionRule)) {
                return Result.held(Kind.NOT_STARTED);
            }
            if (!revisionLinker.hasOriginal(key.agency(), snapshot.name(), snapshot.postedDate(), revisionRule)) {
                return Result.waitingForOriginal();
            }
        }
        if (existing.isEmpty() && !identifies(snapshot)) {
            return Result.held(Kind.VALUES_MISSING);
        }
        Announcement announcement;
        Kind kind;
        boolean changed = false;
        boolean reviewBefore = false;
        if (existing.isEmpty()) {
            announcement = announcements.save(Announcement.createFromSource(key, key.agency(), snapshot));
            rows.align(announcement);
            kind = Kind.CREATED;
        }
        else {
            announcement = existing.get();
            reviewBefore = announcement.isSourceReviewRequired();
            boolean keptRowsDiffer = rows.align(announcement);
            changed = announcement.observeSource(snapshot, keptRowsDiffer);
            kind = Kind.ADOPTED;
        }
        if (translation.attachments() != null) {
            attachmentWriter.write(announcement, translation.attachments());
        }
        LinkResult link = revisionLinker.link(announcement, revisionRule);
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
     * @param announcement 만들거나 이어받은 공고. 건너뛰었으면 null이다.
     * @param changed 이어받은 공고의 값이 원천으로 바뀌었는지
     * @param reviewNewlyRequired 이번 정제가 원천 확인을 새로 켰는지
     * @param link 정정 연결을 시도한 결과. 원공고를 기다리느라 만들지 않은 정정·취소공고는 UNLINKED이고, 그 밖에 건너뛰었으면 null이다.
     */
    record Result(Kind kind, Announcement announcement, boolean changed, boolean reviewNewlyRequired,
            LinkResult link) {

        private static Result held(Kind kind) {
            return new Result(kind, null, false, false, null);
        }

        /** 원공고가 아직 없어 만들지 않은 정정·취소공고. 못 이은 공고로 남겨 원공고가 정제된 뒤 다시 시도한다. */
        private static Result waitingForOriginal() {
            return new Result(Kind.NOT_STARTED, null, false, false, LinkResult.UNLINKED);
        }
    }

    enum Kind {
        CREATED,
        ADOPTED,
        /** 따르는 공고가 모두 휴지통이다. */
        TRASHED,
        /** 이미 있는 공고에만 쓸 번역인데 이어 갈 공고가 없다. */
        NOT_STARTED,
        /** 새 공고를 만들 공고명·게시일·원문 URL이 없다. */
        VALUES_MISSING
    }
}
