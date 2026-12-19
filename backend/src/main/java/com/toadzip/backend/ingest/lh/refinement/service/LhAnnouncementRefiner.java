package com.toadzip.backend.ingest.lh.refinement.service;

import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogSourceView;
import com.toadzip.backend.ingest.lh.collection.detail.domain.LhAnnouncementDetailSourceView;
import com.toadzip.backend.ingest.lh.collection.detail.repository.LhAnnouncementDetailSourceReader;
import com.toadzip.backend.ingest.lh.collection.dto.LhAnnouncementRequest;
import com.toadzip.backend.ingest.lh.translation.LhAnnouncementSource;
import com.toadzip.backend.ingest.lh.translation.LhAnnouncementTranslator;
import com.toadzip.backend.ingest.refinement.domain.AgencyAnnouncementTranslation;
import com.toadzip.backend.ingest.refinement.domain.RefinementOutcome;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementRefiner;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementRefiner.Result;
import com.toadzip.backend.ingest.refinement.service.RefinementAttempt;
import java.util.List;
import java.util.Optional;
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

    /**
     * @param attempt 이 원천의 정제 결과와 정정 연결을 남긴다
     * @param complexes 이 원천에서 맞춘 준비 단지 집계를 남긴다
     */
    RefinementOutcome refine(LhAnnouncementCatalogSourceView catalog, LhComplexIndex index, RefinementAttempt attempt,
            LhAnnouncementComplexLinker.Tally complexes) {
        LhAnnouncementRequest request = LhAnnouncementRequest.from(catalog);
        List<LhAnnouncementDetailSourceView> details = detailSources.findAllByPanIdAndRequestHashOrderBySourceOrderAsc(
                request.panId(), request.requestHash());
        if (details.isEmpty()) {
            return RefinementOutcome.SOURCES_MISSING;
        }
        LhAnnouncementSource source = new LhAnnouncementSource(catalog, details);
        Optional<AgencyAnnouncementTranslation> translated = translator.translate(source);
        if (translated.isEmpty()) {
            return RefinementOutcome.UNTRANSLATABLE;
        }
        AgencyAnnouncementTranslation translation = translated.get();
        // LH 첨부는 게시판 첨부가 아니라 일정과 함께 원천 행으로 맞춘다(원천에서 빠진 행은 지운다).
        Result result = refiner.refine(translation, translator.revisionRule(),
                announcement -> scheduleWriter.write(announcement, translator.rows(source)));
        if (result.announcement() != null) {
            // 세대수·주택형·금액은 공고문 PDF에서만 읽는다.
            complexLinker.observe(result.announcement(), translation.complexHints(),
                    translation.snapshot().supplyType(), index, complexes);
        }
        return attempt.outcomeOf(translation.key(), result);
    }
}
