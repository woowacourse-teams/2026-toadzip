package com.toadzip.backend.ingest.sh.refinement.service;

import com.toadzip.backend.ingest.refinement.dto.AnnouncementRefinementReport;
import com.toadzip.backend.ingest.refinement.service.BoardRefinementSource;
import com.toadzip.backend.ingest.sh.collection.domain.ShAnnouncementSource;
import com.toadzip.backend.ingest.sh.collection.repository.ShAnnouncementSourceRepository;
import com.toadzip.backend.ingest.refinement.service.BoardAnnouncementRefinementService;

/** 저장된 SH 원천 전부를 한 페이지처럼 정제해 정제 규칙을 검증한다. */
public final class ShRefinementTestSupport {

    private ShRefinementTestSupport() {
    }

    public static AnnouncementRefinementReport refineAll(
            BoardAnnouncementRefinementService service, BoardRefinementSource<ShAnnouncementSource> refiner,
            ShAnnouncementSourceRepository sources
    ) {
        var run = service.begin(refiner);
        run.refinePage(sources.findAll().stream().map(ShAnnouncementSource::getSeq).toList());
        return run.report();
    }
}
