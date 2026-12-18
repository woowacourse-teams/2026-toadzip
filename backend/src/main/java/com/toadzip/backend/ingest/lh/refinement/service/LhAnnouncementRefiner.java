package com.toadzip.backend.ingest.lh.refinement.service;

import com.toadzip.backend.announcement.domain.AgencyAnnouncementSnapshot;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogSourceView;
import com.toadzip.backend.ingest.lh.collection.detail.domain.LhAnnouncementDetailSourceView;
import com.toadzip.backend.ingest.lh.collection.detail.repository.LhAnnouncementDetailSourceReader;
import com.toadzip.backend.ingest.lh.collection.dto.LhAnnouncementRequest;
import com.toadzip.backend.ingest.lh.refinement.domain.LhRevisionName;
import com.toadzip.backend.ingest.lh.refinement.dto.LhAnnouncementRefinementReport;
import com.toadzip.backend.ingest.lh.translation.LhAnnouncementTranslation;
import com.toadzip.backend.ingest.lh.translation.LhAnnouncementTranslator;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * LH 공고목록·상세로 공고 하나를 정제한다. 같은 LH 공고 ID의 휴지통이 아닌 가장 작은 ID 공고를 이어받고, 없으면 `LH:{공고 ID}`로 만든다.
 * 새 공고는 미확정으로 만들고, 원천 값 반영은 기관 공통 규칙({@link Announcement#observeSource})을 따른다. 단지·주택형은 만들거나 바꾸지 않는다.
 */
@Component
@RequiredArgsConstructor
class LhAnnouncementRefiner {

    private final AnnouncementRepository announcements;
    private final LhAnnouncementDetailSourceReader detailSources;
    private final LhAnnouncementTranslator translator;
    private final LhScheduleAttachmentWriter scheduleWriter;
    private final LhAnnouncementComplexLinker complexLinker;
    private final EntityManager entityManager;

    Outcome refine(LhAnnouncementCatalogSourceView catalog, LhComplexIndex index, Tally tally) {
        LhAnnouncementRequest request = LhAnnouncementRequest.from(catalog);
        List<LhAnnouncementDetailSourceView> details = detailSources.findAllByPanIdAndRequestHashOrderBySourceOrderAsc(
                request.panId(), request.requestHash());
        if (details.isEmpty()) {
            return Outcome.SOURCES_MISSING;
        }
        Optional<LhAnnouncementTranslation> translated = translator.translate(catalog, details);
        if (translated.isEmpty()) {
            return Outcome.SUPPLY_TYPE_UNKNOWN;
        }
        LhAnnouncementTranslation translation = translated.get();
        List<Announcement> samePan = announcements.findAllFollowingLhPan(request.panId());
        // 관리자 PDF 보정과 같은 공고를 동시에 쓰지 않도록 이어받을 공고를 잠그고 그 상태로 다시 판단한다.
        Optional<Announcement> existing = samePan.stream().filter(found -> !found.isAdminDeleted()).findFirst()
                .map(this::lockedLatest)
                .filter(found -> !found.isAdminDeleted());
        if (existing.isEmpty() && !samePan.isEmpty()) {
            return Outcome.TRASHED;
        }
        AgencyAnnouncementSnapshot snapshot = translation.snapshot();
        if (existing.isEmpty() && !identifies(snapshot)) {
            return Outcome.VALUES_MISSING;
        }
        Announcement announcement = existing.map(found -> adopt(found, translation, tally))
                .orElseGet(() -> create(request.panId(), translation, tally));
        linkRevision(announcement, tally);
        // 세대수·주택형·금액은 공고문 PDF에서만 읽는다.
        complexLinker.observe(announcement, translation.complexes(), snapshot.supplyType(), index,
                tally.complexes);
        if (existing.isPresent()) {
            return Outcome.ADOPTED;
        }
        return Outcome.CREATED;
    }

    /** 새 공고는 다른 기관처럼 미확정으로 만든다. 새 공고 알림은 보정·자동 공개로 공개할 때 나간다. */
    private Announcement create(String panId, LhAnnouncementTranslation translation, Tally tally) {
        Announcement announcement = announcements.save(
                Announcement.createFromSource(SourceKey.lh(panId), AgencyCode.LH, translation.snapshot()));
        scheduleWriter.write(announcement, translation.rows());
        tally.created++;
        return announcement;
    }

    /**
     * 일정 행을 먼저 맞춘다. 원천을 따르지 않는 공고의 일정 행 차이는 원천 검토로 남기고, 이어서 {@link Announcement#observeSource}가
     * 지문을 남기며 이미 확인한 원천이면 그 표시를 함께 끈다.
     */
    private Announcement adopt(Announcement announcement, LhAnnouncementTranslation translation, Tally tally) {
        scheduleWriter.write(announcement, translation.rows());
        if (announcement.observeSource(translation.snapshot())) {
            tally.updated++;
        }
        return announcement;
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
     * LH 공고목록에는 정정·취소공고와 원공고를 잇는 값이 없다. 공고명 머리말(`[정정공고]`, `[취소공고]`)을 뗀 이름이 같고 공고일이 늦지 않은
     * 이전 LH 공고 중 가장 최근 공고가 하나일 때 잇는다. 이미 다른 공고가 이은 공고는 고르지 않는다.
     */
    private void linkRevision(Announcement revision, Tally tally) {
        LhRevisionName name = new LhRevisionName(revision.getName());
        Optional<AnnouncementPublicationType> type = name.publicationType();
        if (type.isEmpty() || revision.getPreviousAnnouncement() != null) {
            return;
        }
        String base = name.baseName();
        List<Announcement> candidates = announcements
                .findLhLinkableOriginals(revision.getId(), revision.getPostedDate()).stream()
                .filter(candidate -> new LhRevisionName(candidate.getName()).baseName().equals(base))
                // 원공고 없이 같은 이름의 정정공고끼리 먼저 이어졌으면 그 후손을 고를 때 순환이 생긴다.
                .filter(candidate -> !candidate.descendsFrom(revision))
                .toList();
        Optional<LocalDate> latest = candidates.stream().map(Announcement::getPostedDate).max(Comparator.naturalOrder());
        List<Announcement> newest = candidates.stream()
                .filter(candidate -> latest.filter(candidate.getPostedDate()::equals).isPresent()).toList();
        if (newest.size() != 1) {
            tally.unlinkedRevisionPanIds.add(revision.followedSource().idOf(SourceKey.Kind.LH));
            return;
        }
        if (revision.linkRevision(newest.getFirst(), type.get())) {
            tally.revisionsLinked++;
            tally.linkedRevisionPanIds.add(revision.followedSource().idOf(SourceKey.Kind.LH));
        }
    }

    enum Outcome {
        CREATED,
        ADOPTED,
        SOURCES_MISSING,
        SUPPLY_TYPE_UNKNOWN,
        VALUES_MISSING,
        TRASHED;

        /** 상세 원천이 아직 채워지지 않아 공고를 만들지 못했으면, 다시 받으면 달라질 수 있다. */
        boolean waitsForSources() {
            return this == SOURCES_MISSING || this == VALUES_MISSING;
        }
    }

    static final class Tally {

        void add(Tally other) {
            created += other.created;
            adopted += other.adopted;
            updated += other.updated;
            other.held.forEach((reason, count) -> held.merge(reason, count, Integer::sum));
            revisionsLinked += other.revisionsLinked;
            linkedRevisionPanIds.addAll(other.linkedRevisionPanIds);
            unlinkedRevisionPanIds.removeAll(other.linkedRevisionPanIds);
            unlinkedRevisionPanIds.addAll(other.unlinkedRevisionPanIds);
            complexes.add(other.complexes);
        }

        /** 만든 공고는 정제하면서 세므로 여기서는 이어받은 공고와 보류 이유만 센다. */
        void count(Outcome outcome) {
            switch (outcome) {
                case CREATED -> { }
                case ADOPTED -> adopted++;
                default -> held.merge(outcome.name(), 1, Integer::sum);
            }
        }

        Set<String> unlinkedRevisionPanIds() {
            return Set.copyOf(unlinkedRevisionPanIds);
        }

        /** 실행 끝 재연결의 결과를 합친다. 처음 정제에서 센 공고(만든·이어받은·보류)는 다시 세지 않는다. */
        void addRelinked(Tally other, Set<String> retriedPanIds) {
            updated += other.updated;
            revisionsLinked += other.revisionsLinked;
            unlinkedRevisionPanIds.removeAll(retriedPanIds);
            unlinkedRevisionPanIds.addAll(other.unlinkedRevisionPanIds);
            complexes.add(other.complexes);
        }

        LhAnnouncementRefinementReport toReport(int targetCount, int failedCount) {
            return new LhAnnouncementRefinementReport(targetCount, created, adopted, updated, held, failedCount,
                    revisionsLinked, unlinkedRevisionPanIds.size(), complexes.toCounts());
        }

        private int created;
        private int adopted;
        private int updated;
        private final Map<String, Integer> held = new TreeMap<>();
        private int revisionsLinked;
        private final Set<String> linkedRevisionPanIds = new LinkedHashSet<>();
        /** 원공고를 하나로 정하지 못한 정정·취소공고의 LH 공고 ID. 실행 끝에서 다시 잇는다. */
        private final Set<String> unlinkedRevisionPanIds = new LinkedHashSet<>();
        private final LhAnnouncementComplexLinker.Tally complexes = new LhAnnouncementComplexLinker.Tally();
    }
}
