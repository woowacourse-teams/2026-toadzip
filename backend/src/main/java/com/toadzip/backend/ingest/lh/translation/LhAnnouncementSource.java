package com.toadzip.backend.ingest.lh.translation;

import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogSourceView;
import com.toadzip.backend.ingest.lh.collection.detail.domain.LhAnnouncementDetailSourceView;
import java.util.List;

/** LH 공고 하나의 원천. 공고목록 한 행과 그 조회 조건으로 받은 상세 행이다. */
public record LhAnnouncementSource(LhAnnouncementCatalogSourceView catalog, List<LhAnnouncementDetailSourceView> details) {
}
