package com.toadzip.backend.ingest.lh.floorplan.service;

import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.floorplan.domain.FloorPlan;
import com.toadzip.backend.housing.floorplan.domain.FloorPlanSource;
import com.toadzip.backend.ingest.floorplan.domain.AgencyFloorPlans;
import com.toadzip.backend.ingest.floorplan.domain.CollectedFloorPlans;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogSourceView;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.repository.LhAnnouncementCatalogSourceReader;
import com.toadzip.backend.ingest.lh.floorplan.domain.LhPageComplex;
import com.toadzip.backend.ingest.lh.floorplan.repository.LhAnnouncementPageStore;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 저장한 LH 공고 페이지의 평면도를 제품 단지에 잇는다. */
@Component
@RequiredArgsConstructor
class LhFloorPlans implements AgencyFloorPlans {

    private final LhAnnouncementPageStore pages;
    private final LhAnnouncementCatalogSourceReader catalog;
    private final LhPageComplexLinker linker;

    @Override
    public void addTo(CollectedFloorPlans collected) {
        Map<String, List<LhPageComplex>> complexes = pages.findAllComplexes();
        List<LhAnnouncementCatalogSourceView> sources = catalog.findAllByPanIdIn(complexes.keySet());
        LhPageComplexLinker.Links links = linker.link(sources, complexes);
        for (LhAnnouncementCatalogSourceView source : sources) {
            FloorPlanSource origin = FloorPlanSource.announcement(AgencyCode.LH,
                    SourceKey.of(AgencyCode.LH, source.getPanId()).value(), source.getAnnouncementName(),
                    source.noticeLocalDate().orElse(null), source.getDetailUrl());
            for (LhPageComplex complex : complexes.get(source.getPanId())) {
                collected.add(links.complexIdOf(source, complex), floorPlans(complex, origin));
            }
        }
    }

    private List<FloorPlan> floorPlans(LhPageComplex complex, FloorPlanSource origin) {
        return complex.floorPlans().stream().map(plan -> new FloorPlan(plan.typeName(), plan.exclusiveArea(),
                plan.imageUrl(), plan.perspectiveImageUrl(), origin)).toList();
    }
}
