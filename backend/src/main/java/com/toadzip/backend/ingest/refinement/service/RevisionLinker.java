package com.toadzip.backend.ingest.refinement.service;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.refinement.domain.RevisionRule;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 정정·취소공고를 원공고에 잇는다. 기관 정정 표기({@link RevisionRule})를 뗀 이름이 같고, 원공고 공고일이 정정공고보다 늦지 않으며, 다른
 * 공고가 이어 가지 않은 후보 중 가장 최근 것이 하나일 때만 잇는다. 하나로 정해지지 않으면 잇지 않고 관리자 확정에 맡긴다.
 * 후보는 같은 기관의 공고이고, 기관마다 다른 것은 규칙이 정한 후보 기간뿐이다(LH는 기간 없음, SH·GH는 90일).
 */
@Component
@RequiredArgsConstructor
public class RevisionLinker {

    /** 저장한 공고의 ID는 1부터다. */
    private static final long NOT_SAVED = 0;

    private final AnnouncementRepository announcements;

    public LinkResult link(Announcement revision, RevisionRule rule) {
        Optional<AnnouncementPublicationType> type = rule.publicationType(revision.getName());
        if (type.isEmpty()) {
            return LinkResult.NOT_REVISION;
        }
        if (revision.getPreviousAnnouncement() != null) {
            return LinkResult.ALREADY_LINKED;
        }
        List<Announcement> candidates = candidates(revision.getProvider(), revision.getId(), revision.getName(),
                revision.getPostedDate(), rule).stream()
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

    public boolean isRevision(String name, RevisionRule rule) {
        return name != null && rule.publicationType(name).isPresent();
    }

    /** 아직 만들지 않은 정정·취소공고가 이을 원공고가 있는지. */
    public boolean hasOriginal(AgencyCode provider, String name, LocalDate posted, RevisionRule rule) {
        return posted != null && !candidates(provider, NOT_SAVED, name, posted, rule).isEmpty();
    }

    private List<Announcement> candidates(AgencyCode provider, long revisionId, String name, LocalDate posted, RevisionRule rule) {
        String base = rule.baseName(name);
        return announcements.findLinkableOriginals(provider, revisionId, rule.earliestOriginal(posted), posted).stream()
                .filter(candidate -> rule.baseName(candidate.getName()).equals(base)).toList();
    }

    public enum LinkResult {
        NOT_REVISION, ALREADY_LINKED, LINKED, UNLINKED
    }
}
