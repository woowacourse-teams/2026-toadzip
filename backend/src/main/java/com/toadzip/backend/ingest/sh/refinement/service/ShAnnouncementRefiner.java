package com.toadzip.backend.ingest.sh.refinement.service;

import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.refinement.domain.BoardRefinementOutcome;
import com.toadzip.backend.ingest.refinement.domain.RevisionRule;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementRefiner;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementRefiner.Source;
import com.toadzip.backend.ingest.refinement.service.BoardRefinementAttempt;
import com.toadzip.backend.ingest.refinement.service.BoardRefinementSource;
import com.toadzip.backend.ingest.sh.collection.domain.ShAnnouncementSource;
import com.toadzip.backend.ingest.sh.collection.repository.ShAnnouncementSourceRepository;
import com.toadzip.backend.ingest.sh.translation.ShAnnouncementTranslation;
import com.toadzip.backend.ingest.sh.translation.ShAnnouncementTranslator;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * SH 원천을 미확정 공고로 정제한다. 식별자는 원천 키(`SH:{게시글 번호}`)다. 한 페이지의 원천은 등록일·게시글 번호 순으로 정제한다. 원천 값은
 * {@link ShAnnouncementTranslator}가 읽고, 정제 순서는 기관 공통({@link AgencyAnnouncementRefiner})이다. 공고 단지·공급행은 본문에 원천이
 * 없으므로 만들지 않는다(PDF 보정에 맡긴다).
 */
@Component
@RequiredArgsConstructor
public class ShAnnouncementRefiner {

    private final ShAnnouncementSourceRepository sources;
    private final ShAnnouncementTranslator translator;
    private final AgencyAnnouncementRefiner refiner;

    public BoardRefinementSource<ShAnnouncementSource> source() {
        return new BoardRefinementSource<>(AgencyCode.SH, RevisionRule.SH, ShAnnouncementSource::getSourceKey,
                this::page, this::refine);
    }

    private List<ShAnnouncementSource> page(List<String> seqs) {
        return sources.findAllBySeqIn(seqs).stream()
                .sorted(Comparator.comparing(ShAnnouncementSource::getRegisteredDate)
                        .thenComparing(ShAnnouncementSource::getSeq))
                .toList();
    }

    BoardRefinementOutcome refine(ShAnnouncementSource source, BoardRefinementAttempt attempt) {
        ShAnnouncementTranslation translation = translator.translate(source);
        return refiner.refine(Source.board(SourceKey.parse(source.getSourceKey()), AgencyCode.SH,
                translation.snapshot(), translation.attachments(), RevisionRule.SH)).toBoardOutcome(attempt);
    }
}
