package com.toadzip.backend.correction.apply.service;

import com.toadzip.backend.announcement.complex.domain.AgencyComplex;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.location.domain.DistrictNames;
import com.toadzip.backend.location.domain.RoadNumberAddress;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * PDF 단지와 이 공고의 기관 준비 단지의 짝. 이름은 쓰지 않고 주소로만 짝짓는다. 앞 규칙부터 보고 하나로 정해지면 멈춘다.
 * (a) PDF 단지와 준비 단지가 각각 하나뿐이다. (b) PDF 주소와 준비 단지 주소의 도로명 키가 같다. (c) PDF 주소로 찾은 단지가 하나이고 그
 * 단지에 이어진 준비 단지가 하나다. (d) PDF 주소의 느슨한 키(도로명 숫자 제외)가 준비 단지 주소나 그 연결 단지 주소의 느슨한 키와
 * 같다. GH 공고문이 도로명 숫자를 빠뜨리는 것(`광주역로 14`↔`광주역8로 14`)을 흡수한다. (b)와 (d)는 두 주소의 시·군이 다르면
 * 같은 곳으로 보지 않는다. (a)만 주소 근거 없이 짝짓는다.
 */
final class AgencyComplexPairing {

    private final List<AgencyComplex> agencyComplexes;
    private final int pdfComplexCount;

    AgencyComplexPairing(List<AgencyComplex> agencyComplexes, int pdfComplexCount) {
        this.agencyComplexes = List.copyOf(agencyComplexes);
        this.pdfComplexCount = pdfComplexCount;
    }

    /**
     * 주소가 지번이어도 PDF 단지와 짝이 될 수 있는 준비 단지. 준비 단지가 하나뿐이거나((a)) 연결 단지가 있을 때((c)·(d))뿐이고, (b)는 준비
     * 단지 주소가 도로명이어야 한다. 짝이 될 수 없는 준비 단지의 지번 주소까지 주소 검색으로 찾아 두지 않도록 거르는 데 쓴다. 트랜잭션
     * 밖에서도 부르므로 연결 단지를 읽지 않고 있는지만 본다(휴지통에 있는 연결 단지도 남는다).
     */
    static List<AgencyComplex> pairableWithLotAddress(List<AgencyComplex> agencyComplexes) {
        return agencyComplexes.stream()
                .filter(agency -> agencyComplexes.size() == 1 || agency.getHousingComplex() != null).toList();
    }

    /** 짝지은 준비 단지. byAddress는 PDF 주소로 짝지었는지((b)~(d))이고, 각각 하나뿐이어서 짝지었으면(a) false다. */
    record Pair(AgencyComplex complex, boolean byAddress) { }

    /** foundByPdfAddress는 PDF 주소로 찾은 같은 곳 단지다. */
    Optional<Pair> pair(Optional<String> pdfAddress, List<HousingComplex> foundByPdfAddress) {
        Optional<AgencyComplex> byAddress = sole(agencyComplexes,
                agency -> pdfAddress.isPresent()
                        && RoadNumberAddress.samePlace(pdfAddress.get(), agency.getRoadAddress()))
                .or(() -> soleLinkedTo(foundByPdfAddress))
                .or(() -> sole(agencyComplexes, agency -> pdfAddress.isPresent()
                        && sameLoosePlace(pdfAddress.get(), agency)));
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

    private static boolean sameLoosePlace(String pdfAddress, AgencyComplex agency) {
        if (sameLoosePlace(pdfAddress, agency.getRoadAddress())) {
            return true;
        }
        HousingComplex linked = agency.linkedComplex();
        return linked != null && linked.getAddress() != null
                && sameLoosePlace(pdfAddress, linked.getAddress().getRoadAddress());
    }

    /** 느슨한 키가 같고 시·군이 다르지 않은지. 도로명은 시·군 안에서만 고유하다. */
    private static boolean sameLoosePlace(String pdfAddress, String address) {
        Optional<RoadNumberAddress.LooseKey> loose = looseKey(pdfAddress);
        return loose.isPresent() && loose.equals(looseKey(address)) && !DistrictNames.differInCity(pdfAddress, address);
    }

    private static Optional<RoadNumberAddress.LooseKey> looseKey(String address) {
        return RoadNumberAddress.parse(address).map(RoadNumberAddress::looseKey);
    }

    private static <T> Optional<T> sole(List<T> values, Predicate<T> matching) {
        List<T> matched = values.stream().filter(matching).toList();
        if (matched.size() != 1) {
            return Optional.empty();
        }
        return Optional.of(matched.getFirst());
    }
}
