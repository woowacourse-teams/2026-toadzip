package com.toadzip.backend.ingest.lh.floorplan.service;

import com.toadzip.backend.announcement.complex.domain.LinkedAgencyComplex;
import com.toadzip.backend.announcement.complex.repository.AgencyComplexRepository;
import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogSourceView;
import com.toadzip.backend.ingest.lh.floorplan.domain.LhPageComplex;
import com.toadzip.backend.ingest.lh.refinement.service.LhComplexIndex;
import com.toadzip.backend.ingest.lh.translation.LhRentalTypes;
import com.toadzip.backend.location.domain.RoadNumberAddress;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * LH 공고 페이지의 단지를 제품 단지에 잇는다. 공고 정제나 관리자가 이미 이은 단지를 먼저 따르고, 없으면 공급유형과 주소가 같은 단지,
 * 공급유형과 이름이 같은 단지, LH 단지 번호가 같은 다른 공고에서 정해진 단지 차례로 찾는다. 어느 단계든 하나뿐일 때만 잇는다.
 */
@Component
@RequiredArgsConstructor
class LhPageComplexLinker {

    private final AgencyComplexRepository agencyComplexes;
    private final HousingComplexRepository housingComplexes;

    Links link(List<LhAnnouncementCatalogSourceView> sources, Map<String, List<LhPageComplex>> complexes) {
        Links links = new Links(
                agencyComplexes.findAllLinked(AgencyCode.LH).stream()
                        .collect(Collectors.groupingBy(LinkedAgencyComplex::announcementKey)),
                LhComplexIndex.of(housingComplexes.findAll()));
        for (LhAnnouncementCatalogSourceView source : sources) {
            complexes.get(source.getPanId()).forEach(complex -> links.learnNumber(source, complex));
        }
        return links;
    }

    static final class Links {

        private final Map<String, List<LinkedAgencyComplex>> linked;
        private final LhComplexIndex index;
        private final Map<NumberKey, Set<Long>> byNumber = new HashMap<>();

        private Links(Map<String, List<LinkedAgencyComplex>> linked, LhComplexIndex index) {
            this.linked = linked;
            this.index = index;
        }

        Optional<Long> complexIdOf(LhAnnouncementCatalogSourceView source, LhPageComplex complex) {
            return known(source, complex).or(() -> sole(byNumber.getOrDefault(numberKey(source, complex), Set.of())));
        }

        private void learnNumber(LhAnnouncementCatalogSourceView source, LhPageComplex complex) {
            if (!complex.lhComplexNumber().isBlank()) {
                known(source, complex).ifPresent(id -> byNumber
                        .computeIfAbsent(numberKey(source, complex), ignored -> new HashSet<>()).add(id));
            }
        }

        private Optional<Long> known(LhAnnouncementCatalogSourceView source, LhPageComplex complex) {
            String key = SourceKey.of(AgencyCode.LH, source.getPanId()).value();
            Set<Long> sameAnnouncement = linked.getOrDefault(key, List.of()).stream()
                    .filter(link -> isSameComplex(link, complex))
                    .map(LinkedAgencyComplex::housingComplexId).collect(Collectors.toSet());
            if (!sameAnnouncement.isEmpty()) {
                return sole(sameAnnouncement);
            }
            return rentalType(source).flatMap(type -> index.soleCandidate(complex.address(), type)
                    .or(() -> index.soleNamesake(complex.name(), complex.address(), type)));
        }

        private static boolean isSameComplex(LinkedAgencyComplex link, LhPageComplex complex) {
            return link.sourceComplexName().equals(complex.name())
                    || RoadNumberAddress.samePlace(link.address(), complex.address());
        }

        private static NumberKey numberKey(LhAnnouncementCatalogSourceView source, LhPageComplex complex) {
            return new NumberKey(complex.lhComplexNumber(), rentalType(source).orElse(null));
        }

        private static Optional<RentalType> rentalType(LhAnnouncementCatalogSourceView source) {
            return LhRentalTypes.productType(source.getAnnouncementTypeCode(), source.getSupplyInfoTypeCode());
        }

        private static Optional<Long> sole(Set<Long> ids) {
            return ids.stream().findFirst().filter(ignored -> ids.size() == 1);
        }
    }

    private record NumberKey(String number, RentalType rentalType) {
    }
}
