package com.toadzip.backend.ingest.gh.refinement.service;

import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.gh.collection.domain.GhAnnouncementSource;
import com.toadzip.backend.ingest.gh.translation.GhAnnouncementTranslation;
import com.toadzip.backend.ingest.gh.translation.GhAnnouncementTranslator;
import com.toadzip.backend.ingest.refinement.domain.BoardRefinementOutcome;
import com.toadzip.backend.ingest.refinement.domain.RevisionRule;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementRefiner;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementRefiner.Result;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementRefiner.Source;
import com.toadzip.backend.ingest.refinement.service.BoardRefinementAttempt;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * GH 원천 하나를 미확정 공고로 정제한다. 식별자는 원천 키(`GH:{공고 번호}`)다. 원천 값은 {@link GhAnnouncementTranslator}가 읽고,
 * 정제 순서는 기관 공통({@link AgencyAnnouncementRefiner})이다. 그다음 지구를 준비 단지로 맞추고 GH 제품 단지를 미리 고른다. 지구를 못 읽은
 * 원천은 준비 단지를 그대로 둔다.
 */
@Component
@RequiredArgsConstructor
class GhAnnouncementRefiner {

    private final GhAnnouncementTranslator translator;
    private final AgencyAnnouncementRefiner refiner;
    private final GhAnnouncementComplexLinker complexLinker;

    BoardRefinementOutcome refine(GhAnnouncementSource source, GhComplexIndex index, BoardRefinementAttempt attempt) {
        GhAnnouncementTranslation translation = translator.translate(source);
        Result result = refiner.refine(Source.board(SourceKey.parse(source.getSourceKey()), AgencyCode.GH,
                translation.snapshot(), translation.attachments(), RevisionRule.GH));
        BoardRefinementOutcome outcome = result.toBoardOutcome(attempt);
        if (result.announcement() != null && translation.districts() != null) {
            complexLinker.observe(result.announcement(), translation.districts(),
                    Optional.ofNullable(translation.snapshot().supplyType()), index);
        }
        return outcome;
    }
}
