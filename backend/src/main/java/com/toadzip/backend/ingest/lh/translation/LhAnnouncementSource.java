package com.toadzip.backend.ingest.lh.translation;

import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogSourceView;
import com.toadzip.backend.ingest.lh.collection.detail.domain.LhAnnouncementDetailSourceView;
import com.toadzip.backend.ingest.lh.translation.LhAnnouncementEnrichmentMapper.LhAnnouncementEnrichmentData;
import java.util.List;

/**
 * LH 공고 하나의 원천. 공고목록 한 행과 그 조회 조건으로 받은 상세 행이다. {@link LhAnnouncementTranslator#source}로 만든다.
 *
 * @param rows 상세 행에서 읽은 일정·첨부 행. 공고에 맞출 행이고, 번역한 공고 값(일정 후보·원천 지문)도 이 행에서 읽는다
 */
public record LhAnnouncementSource(LhAnnouncementCatalogSourceView catalog, List<LhAnnouncementDetailSourceView> details,
        LhAnnouncementEnrichmentData rows) {
}
