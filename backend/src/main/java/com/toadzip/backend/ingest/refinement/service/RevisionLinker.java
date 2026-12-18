package com.toadzip.backend.ingest.refinement.service;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.ingest.refinement.domain.RevisionRule;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 정정·취소공고를 원공고에 잇는다. 기관 정정 표기({@link RevisionRule})를 뗀 이름이 같고, 원공고 공고일이 정정공고보다 늦지 않으며, 다른
 * 공고가 이어 가지 않은 후보 중 가장 최근 것이 하나일 때만 잇는다. 하나로 정해지지 않으면 잇지 않고 관리자 확정에 맡긴다.
 * 후보 범위는 기관마다 다르다: LH는 LH 원천을 따르는 공고 전체, SH·GH는 같은 기관의 90일 안 공고다.
 */
@Component
@RequiredArgsConstructor
public class RevisionLinker {

    static final int MAX_DAYS_BEFORE_BOARD_REVISION = 90;

    private final AnnouncementRepository announcements;

    public LinkResult link(Announcement revision, RevisionRule rule) {
        Optional<AnnouncementPublicationType> type = rule.publicationType(revision.getName());
        if (type.isEmpty()) {
            return LinkResult.NOT_REVISION;
        }
        if (revision.getPreviousAnnouncement() != null) {
            return LinkResult.ALREADY_LINKED;
        }
        String base = rule.baseName(revision.getName());
        List<Announcement> candidates = candidates(revision, rule).stream()
                .filter(candidate -> rule.baseName(candidate.getName()).equals(base))
                // 이미 정정공고를 거쳐 이어진 공고를 원공고로 고르면 서로를 가리키는 순환이 생기므로 후손은 후보에서 뺀다.
                .filter(candidate -> !candidate.descendsFrom(revision))
                .toList();
        LocalDate latest = candidates.stream().map(Announcement::getPostedDate).max(Comparator.naturalOrder())
                .orElse(null);
        List<Announcement> newest = candidates.stream()
                .filter(candidate -> candidate.getPostedDate().equals(latest)).toList();
        if (newest.size() != 1) {
            return LinkResult.UNLINKED;
        }
        if (revision.linkRevision(newest.getFirst(), type.get())) {
            return LinkResult.LINKED;
        }
        return LinkResult.ALREADY_LINKED;
    }

    private List<Announcement> candidates(Announcement revision, RevisionRule rule) {
        LocalDate posted = revision.getPostedDate();
        return switch (rule) {
            case LH -> announcements.findLhLinkableOriginals(revision.getId(), posted);
            case SH, GH -> announcements.findLinkableOriginals(revision.getProvider(), revision.getId(),
                    posted.minusDays(MAX_DAYS_BEFORE_BOARD_REVISION), posted);
        };
    }

    /**
     * 마무리에서 정제 때 원공고를 못 찾은 게시판 정정공고를 다시 잇는다. 공고마다 따로 커밋하고, 집계에는 커밋된 결과만 반영해
     * 되돌아간 공고가 연결 수에 남지 않게 한다.
     */
    public void relinkUnlinked(SourceRefinementRun<?> run, BoardRevisionTally tally, RevisionRule rule) {
        Map<String, LinkResult> results = new HashMap<>();
        run.apply(tally.unlinkedKeys(), key -> key, key -> {
            Announcement revision = announcements.findBySourceAnnouncementIdentifier(key)
                    .flatMap(found -> announcements.findByIdForUpdate(found.getId())).orElse(null);
            if (revision == null || revision.isAdminDeleted()) {
                return false;
            }
            results.put(key, link(revision, rule));
            return true;
        }, key -> tally.record(key, results.get(key)));
    }

    public enum LinkResult {
        NOT_REVISION, ALREADY_LINKED, LINKED, UNLINKED
    }
}
