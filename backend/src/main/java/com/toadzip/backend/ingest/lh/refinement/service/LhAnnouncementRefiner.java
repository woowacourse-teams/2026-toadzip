package com.toadzip.backend.ingest.lh.refinement.service;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogSourceView;
import com.toadzip.backend.ingest.lh.collection.detail.domain.LhAnnouncementDetailSourceView;
import com.toadzip.backend.ingest.lh.collection.detail.repository.LhAnnouncementDetailSourceReader;
import com.toadzip.backend.ingest.lh.collection.dto.LhAnnouncementRequest;
import com.toadzip.backend.ingest.lh.refinement.dto.LhAnnouncementRefinementReport;
import com.toadzip.backend.ingest.lh.translation.LhAnnouncementTranslation;
import com.toadzip.backend.ingest.lh.translation.LhAnnouncementTranslator;
import com.toadzip.backend.ingest.refinement.domain.RevisionRule;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementRefiner;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementRefiner.Kind;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementRefiner.Result;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementRefiner.Source;
import com.toadzip.backend.ingest.refinement.service.RevisionLinker.LinkResult;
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
 * 정제 순서는 기관 공통({@link AgencyAnnouncementRefiner})이고, 그다음 상세의 단지를 준비 단지로 맞춘다. 단지·주택형은 만들거나 바꾸지 않는다.
 */
@Component
@RequiredArgsConstructor
class LhAnnouncementRefiner {

    private final LhAnnouncementDetailSourceReader detailSources;
    private final LhAnnouncementTranslator translator;
    private final LhScheduleAttachmentWriter scheduleWriter;
    private final AgencyAnnouncementRefiner refiner;
    private final LhAnnouncementComplexLinker complexLinker;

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
        // LH 첨부는 게시판 첨부가 아니라 일정과 함께 원천 행으로 맞춘다(원천에서 빠진 행은 지운다).
        Result result = refiner.refine(new Source(SourceKey.of(AgencyCode.LH, request.panId()), AgencyCode.LH, translation.snapshot(),
                announcement -> scheduleWriter.write(announcement, translation.rows()), null, RevisionRule.LH));
        switch (result.kind()) {
            case TRASHED -> {
                return Outcome.TRASHED;
            }
            case VALUES_MISSING -> {
                return Outcome.VALUES_MISSING;
            }
            case CREATED -> tally.created++;
            case ADOPTED -> {
                if (result.changed()) {
                    tally.updated++;
                }
            }
        }
        Announcement announcement = result.announcement();
        tally.recordLink(announcement, result.link());
        // 세대수·주택형·금액은 공고문 PDF에서만 읽는다.
        complexLinker.observe(announcement, translation.complexes(), translation.snapshot().supplyType(), index,
                tally.complexes);
        return result.kind() == Kind.CREATED ? Outcome.CREATED : Outcome.ADOPTED;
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

        /**
         * LH 공고목록에는 정정·취소공고와 원공고를 잇는 값이 없어 원공고를 하나로 정하지 못할 수 있다. 그런 공고의 LH 공고 ID는 실행 끝에서
         * 원공고가 정제된 뒤 다시 잇는다.
         */
        void recordLink(Announcement revision, LinkResult link) {
            if (link == LinkResult.UNLINKED) {
                unlinkedRevisionPanIds.add(revision.followedSource().idOf(AgencyCode.LH));
            }
            else if (link == LinkResult.LINKED) {
                revisionsLinked++;
                linkedRevisionPanIds.add(revision.followedSource().idOf(AgencyCode.LH));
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
