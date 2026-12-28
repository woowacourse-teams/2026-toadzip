package com.toadzip.backend.ingest.lh.floorplan.repository;

import com.toadzip.backend.ingest.lh.floorplan.domain.LhAnnouncementPage;
import com.toadzip.backend.ingest.lh.floorplan.domain.LhPageComplex;
import com.toadzip.backend.writeownership.service.WriteOwnershipGuard;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** LH 공고 페이지 원천의 저장과 읽기. 공고 하나마다 따로 저장해, 중간에 멈춰도 받은 공고는 남는다. */
@Repository
@RequiredArgsConstructor
public class LhAnnouncementPageStore {

    private static final TypeReference<List<LhPageComplex>> COMPLEXES = new TypeReference<>() {
    };

    private final LhAnnouncementPageRepository pages;
    private final ObjectMapper mapper;
    private final WriteOwnershipGuard ownership;
    private final Clock clock;

    @Transactional
    public void saveCollected(String panId, Instant catalogChangedAt, List<LhPageComplex> complexes) {
        ownership.verifyWrite();
        LhAnnouncementPage page = pages.findByPanId(panId).orElseGet(() -> LhAnnouncementPage.of(panId));
        page.collected(mapper.writeValueAsString(complexes), catalogChangedAt, clock.instant());
        pages.save(page);
    }

    @Transactional
    public void saveUnreadable(String panId, Instant catalogChangedAt) {
        ownership.verifyWrite();
        LhAnnouncementPage page = pages.findByPanId(panId).orElseGet(() -> LhAnnouncementPage.of(panId));
        page.unreadable(catalogChangedAt, clock.instant());
        pages.save(page);
    }

    @Transactional(readOnly = true)
    public Map<String, LhAnnouncementPage> findAllByPanId() {
        return pages.findAll().stream().collect(Collectors.toMap(LhAnnouncementPage::getPanId, Function.identity()));
    }

    /** 공고 ID마다 평면도가 있는 단지. */
    @Transactional(readOnly = true)
    public Map<String, List<LhPageComplex>> findAllComplexes() {
        Map<String, List<LhPageComplex>> complexes = new HashMap<>();
        for (LhAnnouncementPage page : pages.findAll()) {
            List<LhPageComplex> read = mapper.readValue(page.getComplexes(), COMPLEXES);
            if (!read.isEmpty()) {
                complexes.put(page.getPanId(), read);
            }
        }
        return complexes;
    }
}
