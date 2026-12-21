package com.toadzip.backend.correction.apply.service;

import com.toadzip.backend.announcement.complex.domain.AgencyComplex;
import com.toadzip.backend.correction.apply.domain.PdfComplexes;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.location.domain.RoadNumberAddress;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * PDF 단지와 이 공고의 기관 준비 단지의 짝. 이름은 쓰지 않고 주소로만 짝짓는다. 앞 규칙부터 보고 하나로 정해지면 멈춘다.
 * (a) PDF 단지와 준비 단지가 각각 하나뿐이다. (b) PDF 주소와 준비 단지 주소의 도로명 키가 같다. (c) PDF 주소로 찾은 단지가 하나이고 그
 * 단지에 이어진 준비 단지가 하나다. (d) PDF 주소의 느슨한 키(도로명 숫자 제외)가 준비 단지 주소나 그 연결 단지 주소의 느슨한 키와
 * 같다. GH 공고문이 도로명 숫자를 빠뜨리는 것(`광주역로 14`↔`광주역8로 14`)을 흡수한다. (a)만 주소 근거 없이 짝짓는다.
 */
final class AgencyComplexPairing {

    private final List<AgencyComplex> agencyComplexes;
    private final int pdfComplexCount;

    AgencyComplexPairing(List<AgencyComplex> agencyComplexes, int pdfComplexCount) {
        this.agencyComplexes = List.copyOf(agencyComplexes);
        this.pdfComplexCount = pdfComplexCount;
    }

    /** 짝지은 준비 단지. byAddress는 PDF 주소로 짝지었는지((b)~(d))이고, 각각 하나뿐이어서 짝지었으면(a) false다. */
    record Pair(AgencyComplex complex, boolean byAddress) { }

    /** foundByPdfAddress는 PDF 주소로 찾은 같은 곳 단지다. */
    Optional<Pair> pair(PdfComplexes.Complex pdf, List<HousingComplex> foundByPdfAddress) {
        Optional<RoadNumberAddress> pdfRoad = pdf.address().flatMap(RoadNumberAddress::parse);
        Optional<AgencyComplex> byAddress = sole(agencyComplexes,
                agency -> pdfRoad.isPresent() && pdfRoad.equals(road(agency.getRoadAddress())))
                .or(() -> soleLinkedTo(foundByPdfAddress))
                .or(() -> sole(agencyComplexes, agency -> pdfRoad.isPresent() && sameLooseKey(pdfRoad.get(), agency)));
        if (pdfComplexCount == 1 && agencyComplexes.size() == 1) {
            AgencyComplex only = agencyComplexes.getFirst();
            return Optional.of(new Pair(only, byAddress.isPresent()));
        }
        return byAddress.map(agency -> new Pair(agency, true));
    }

    private Optional<AgencyComplex> soleLinkedTo(List<HousingComplex> found) {
        if (found.size() != 1) {
            return Optional.empty();
        }
        return sole(agencyComplexes, agency -> agency.linkedComplex() != null
                && agency.linkedComplex().getId().equals(found.getFirst().getId()));
    }

    private static boolean sameLooseKey(RoadNumberAddress pdfRoad, AgencyComplex agency) {
        Optional<RoadNumberAddress.LooseKey> loose = Optional.of(pdfRoad.looseKey());
        if (loose.equals(road(agency.getRoadAddress()).map(RoadNumberAddress::looseKey))) {
            return true;
        }
        HousingComplex linked = agency.linkedComplex();
        return linked != null && linked.getAddress() != null
                && loose.equals(road(linked.getAddress().getRoadAddress()).map(RoadNumberAddress::looseKey));
    }

    private static Optional<RoadNumberAddress> road(String address) {
        return RoadNumberAddress.parse(address);
    }

    private static <T> Optional<T> sole(List<T> values, Predicate<T> matching) {
        List<T> matched = values.stream().filter(matching).toList();
        if (matched.size() != 1) {
            return Optional.empty();
        }
        return Optional.of(matched.getFirst());
    }
}
