package com.toadzip.backend.ingest.kapt.service;

import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.exception.AdminHousingComplexNotFoundException;
import com.toadzip.backend.housing.maintenance.service.MaintenanceFeeReader;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.housing.service.ComplexChangeHistory;
import com.toadzip.backend.ingest.kapt.domain.KaptComplex;
import com.toadzip.backend.ingest.kapt.domain.KaptLinkDecision;
import com.toadzip.backend.ingest.kapt.dto.AdminKaptLinkResponse;
import com.toadzip.backend.ingest.kapt.dto.KaptLinkRequest;
import com.toadzip.backend.ingest.kapt.repository.KaptLinkDecisionRepository;
import com.toadzip.backend.ingest.kapt.repository.KaptStore;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 자동으로 잇지 못했거나 다른 단지에 이은 K-apt 단지를 관리자가 정한다. 정하면 관리비를 바로 다시 만든다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminKaptLinkService {

    private final HousingComplexRepository complexes;
    private final KaptLinkDecisionRepository decisions;
    private final KaptStore store;
    private final KaptComplexLinks links;
    private final MaintenanceFeeRefinementService refinement;
    private final MaintenanceFeeReader fees;
    private final ComplexChangeHistory history;
    private final Clock clock;

    public AdminKaptLinkResponse get(long complexId) {
        return response(complexes.findById(complexId).orElseThrow(AdminHousingComplexNotFoundException::new));
    }

    @Transactional
    public AdminKaptLinkResponse decide(long complexId, KaptLinkRequest request, String actor) {
        HousingComplex complex = lock(complexId, request.version());
        requireLinkable(request.kaptCode());
        LinkValue before = valueOf(complexId);
        KaptLinkDecision decision = decisions.findByHousingComplexId(complexId)
                .orElseGet(() -> KaptLinkDecision.of(complex));
        decision.choose(request.kaptCode());
        decisions.saveAndFlush(decision);
        return recordChange(complex, before, actor);
    }

    /** 관리자가 정한 것을 없애고 주소와 세대수로 잇는 규칙에 다시 맡긴다. */
    @Transactional
    public AdminKaptLinkResponse followRule(long complexId, long version, String actor) {
        HousingComplex complex = lock(complexId, version);
        LinkValue before = valueOf(complexId);
        decisions.findByHousingComplexId(complexId).ifPresent(decisions::delete);
        decisions.flush();
        return recordChange(complex, before, actor);
    }

    private AdminKaptLinkResponse recordChange(HousingComplex complex, LinkValue before, String actor) {
        refinement.refine(complex.getId());
        complex.noteHousingTypeRevisionByAdmin(clock.instant());
        complexes.flush();
        history.record(complex.getId(), "LINK_KAPT_COMPLEX", actor, before, valueOf(complex.getId()));
        return response(complex);
    }

    private HousingComplex lock(long complexId, long version) {
        HousingComplex complex = complexes.findByIdForUpdate(complexId)
                .orElseThrow(AdminHousingComplexNotFoundException::new);
        if (complex.getVersion() != version) {
            throw new AdminDataConflictException("다른 작업에서 변경한 단지입니다. 새로 조회한 뒤 다시 수정해 주세요.");
        }
        return complex;
    }

    private void requireLinkable(String kaptCode) {
        if (kaptCode != null && store.findComplex(kaptCode).filter(KaptComplex::isDescribed).isEmpty()) {
            throw new AdminDataConflictException("K-apt에서 받은 단지가 아닙니다. 새로 조회한 뒤 다시 골라 주세요.");
        }
    }

    private AdminKaptLinkResponse response(HousingComplex complex) {
        String linked = links.findAll().get(complex.getId());
        return AdminKaptLinkResponse.of(complex, decisions.findByHousingComplexId(complex.getId()).isPresent(), linked,
                fees.find(complex.getId()), candidates(complex, linked));
    }

    private List<KaptComplex> candidates(HousingComplex complex, String linked) {
        List<KaptComplex> nearby = store.findComplexesOf(complex.getAddress().getLegalDongCode());
        Stream<KaptComplex> elsewhere = Optional.ofNullable(linked).flatMap(store::findComplex).stream()
                .filter(found -> !nearby.contains(found));
        return Stream.concat(elsewhere, nearby.stream()).filter(KaptComplex::isDescribed).toList();
    }

    private LinkValue valueOf(long complexId) {
        Optional<KaptLinkDecision> decision = decisions.findByHousingComplexId(complexId);
        return new LinkValue(decision.isPresent(), decision.flatMap(KaptLinkDecision::kaptCode)
                .flatMap(store::findComplex).map(KaptComplex::getName).orElse(null));
    }

    /** 변경 이력에 남기는 값. */
    private record LinkValue(boolean kaptDecided, String kaptComplexName) {
    }
}
