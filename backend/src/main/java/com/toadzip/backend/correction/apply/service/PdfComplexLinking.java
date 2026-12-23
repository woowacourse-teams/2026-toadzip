package com.toadzip.backend.correction.apply.service;

import com.toadzip.backend.announcement.complex.domain.AgencyComplex;
import com.toadzip.backend.announcement.complex.repository.AgencyComplexRepository;
import com.toadzip.backend.correction.apply.domain.PdfComplexes;
import com.toadzip.backend.correction.apply.dto.SupplyCorrection.ComplexCandidate;
import com.toadzip.backend.correction.apply.dto.SupplyCorrection.ComplexOutcome;
import com.toadzip.backend.correction.apply.dto.SupplyCorrection.ComplexResolution;
import com.toadzip.backend.correction.apply.dto.SupplyCorrection.ComplexResolutions;
import com.toadzip.backend.correction.apply.dto.SupplyCorrection.PairedAgencyComplex;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.location.domain.DistrictNames;
import com.toadzip.backend.region.repository.RegionCodeResolver;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 공고문 PDF 단지가 어느 단지인지 찾는 규칙. 자동 공개와 관리자 화면이 같은 규칙을 쓴다. 단지는 주소로만 찾고 이름만으로는 찾지
 * 않는다(이름은 같은 주소의 후보가 여럿일 때 하나를 고르는 데만 쓴다).
 *
 * <p>fromPdf는 PDF 주소와 같은 곳의 단지, fromAgency는 짝지은 준비 단지 주소와 같은 곳의 단지와 그 준비 단지의 연결 단지다. 둘 다 있으면
 * 교집합(비면 CONFLICT), 한쪽만 있으면 그쪽을 후보로 한다. 후보가 하나면 LINKED, 여럿이면 이름이 같은 단지가 하나일 때만 LINKED이고 아니면
 * CHOOSE다. 다만 준비 단지를 주소 없이(PDF·준비 단지가 하나씩이라) 짝지었고 주소로 찾은 단지도 없으면, 준비 단지의 연결은 공고문으로 확인한
 * 것이 아니므로 그 연결 단지를 후보로만 보이는 CHOOSE다. 후보가 없으면 다른 PDF 단지와 짝짓지 않은 준비 단지의 연결 단지를 후보로
 * CHOOSE하고, 그것도 없으면 NEW다. 다만 주소로 한 곳을 정해 찾아보지 못했으면(주소 없음, 번지 없는 주소, 주소 검색 실패) 등록된 단지가
 * 없다고 말할 근거가 없으므로 NEW 대신 CHOOSE로 관리자가 정하게 하고, 이름이 같은 단지가 있으면 확인할 후보로 보인다.
 */
@Component
@RequiredArgsConstructor
public class PdfComplexLinking {
    private final AgencyComplexRepository agencyComplexes;
    private final SameAddressComplexes sameAddress;
    private final SameNameComplexes sameName;
    private final LotParcelLookup lotParcels;
    private final RegionCodeResolver regions;

    /**
     * 공고문 단지 주소(pdfAddresses, null은 건너뜀)와 공고문 단지와 짝이 될 수 있는 준비 단지의 주소 가운데 지번으로 적힌 주소의
     * 필지를 주소 검색으로 찾아 둔다. 주소 검색은 외부 호출이라 응답을 기다리는 동안 DB 트랜잭션과 행 잠금을 쥐지 않도록 트랜잭션을
     * 열기 전에 부르고, 결과를 {@link #resolve}에 넘긴다.
     */
    public LotParcels lookUpParcels(long announcementId, Collection<String> pdfAddresses) {
        List<String> addresses = pdfAddresses.stream().map(regions::withProvince)
                .collect(Collectors.toCollection(ArrayList::new));
        AgencyComplexPairing.pairableWithLotAddress(presentAgencyComplexes(announcementId))
                .forEach(agency -> addresses.add(agency.getRoadAddress()));
        return lotParcels.lookUp(addresses);
    }

    /** rentalType은 같은 곳 단지의 공급유형이고, parcels는 {@link #lookUpParcels}로 찾아 둔 필지다. */
    public ComplexResolutions resolve(long announcementId, RentalType rentalType, PdfComplexes pdf, LotParcels parcels) {
        List<AgencyComplex> agency = presentAgencyComplexes(announcementId);
        var pairing = new AgencyComplexPairing(agency, pdf.complexes().size());
        List<Pdf> pdfs = pdf.complexes().stream().map(complex -> pdf(complex, rentalType, pairing, parcels)).toList();
        List<HousingComplex> hints = unpairedLinkedComplexes(agency, pdfs);
        List<ComplexResolution> resolutions = pdfs.stream().map(value -> resolve(value, rentalType, hints, parcels))
                .toList();
        return new ComplexResolutions(withSameNameCandidates(pdfs, resolutions, rentalType), pdf.missingFromSheet());
    }

    /** 고를 후보가 하나도 없는 CHOOSE에 이름이 같은 단지를 후보로 붙인다. 판정(outcome)은 바꾸지 않는다. */
    private List<ComplexResolution> withSameNameCandidates(List<Pdf> pdfs, List<ComplexResolution> resolutions,
            RentalType rentalType) {
        if (resolutions.stream().noneMatch(PdfComplexLinking::withoutCandidates)) {
            return resolutions;
        }
        SameNameComplexes.Registered registered = sameName.registered(rentalType);
        List<ComplexResolution> result = new ArrayList<>(resolutions);
        for (int at = 0; at < pdfs.size(); at++) {
            if (withoutCandidates(resolutions.get(at))) {
                result.set(at, withSameNames(resolutions.get(at), registered.namedLike(announcedNames(pdfs.get(at)))));
            }
        }
        return result;
    }

    private static boolean withoutCandidates(ComplexResolution resolution) {
        return resolution.outcome() == ComplexOutcome.CHOOSE && resolution.candidates().isEmpty();
    }

    private static ComplexResolution withSameNames(ComplexResolution resolution, List<HousingComplex> named) {
        if (named.isEmpty()) {
            return resolution;
        }
        return new ComplexResolution(resolution.sheetName(), resolution.name(), resolution.address(),
                resolution.totalHouseholdCount(), resolution.agencyComplex(), resolution.outcome(), null, null,
                named.stream().map(complex -> candidate(complex, true)).toList(),
                "주소로 찾지 못해 이름이 같은 단지를 후보로 보입니다. 주소를 확인하고 연결하세요.");
    }

    /**
     * 이 공급유형의 등록된 단지 가운데 names와 이름이 같은 단지. 주소로 찾지 못했어도 공고문 주소가 틀렸거나 옛 주소라 같은 단지일 수
     * 있으므로, 자동 공개는 이런 단지가 있으면 새 단지로 등록하지 않는다.
     */
    public List<HousingComplex> sameNamed(RentalType rentalType, Set<String> names) {
        return sameName.registered(rentalType).namedLike(names);
    }

    private List<AgencyComplex> presentAgencyComplexes(long announcementId) {
        return agencyComplexes.findAllByAnnouncementIdOrderByIdAsc(announcementId).stream()
                .filter(AgencyComplex::isPresentInSource).toList();
    }

    /**
     * address는 공고문 주소에 시도를 채운 것이고, searched는 그 주소로 한 곳을 정해 찾아봤는지, pairedByAddress는 준비 단지를 PDF 주소로
     * 짝지었는지다.
     */
    private record Pdf(PdfComplexes.Complex complex, Optional<String> address, List<HousingComplex> foundByAddress,
            boolean searched, Optional<AgencyComplex> agency, boolean pairedByAddress) { }

    private Pdf pdf(PdfComplexes.Complex complex, RentalType rentalType, AgencyComplexPairing pairing,
            LotParcels parcels) {
        // 공고문이 시도를 빼고 적은 주소도 찾는다. 결과에 싣는 주소는 공고문에 적힌 그대로 둔다.
        Optional<String> address = complex.address().map(regions::withProvince);
        SameAddressComplexes.Found found = address.map(value -> sameAddress.find(List.of(value), rentalType, parcels))
                .orElse(SameAddressComplexes.Found.NONE);
        var pair = pairing.pair(address, found.complexes());
        return new Pdf(complex, address, found.complexes(), found.searched(),
                pair.map(AgencyComplexPairing.Pair::complex),
                pair.map(AgencyComplexPairing.Pair::byAddress).orElse(false));
    }

    /** 어느 PDF 단지와도 짝짓지 않은 준비 단지에 이어진 단지. 주소로 찾지 못한 PDF 단지의 후보 힌트다. */
    private static List<HousingComplex> unpairedLinkedComplexes(List<AgencyComplex> agency, List<Pdf> pdfs) {
        Set<Long> paired = pdfs.stream().flatMap(value -> value.agency().stream()).map(AgencyComplex::getId)
                .collect(Collectors.toSet());
        return agency.stream().filter(complex -> !paired.contains(complex.getId()))
                .map(AgencyComplex::linkedComplex).filter(Objects::nonNull).distinct().toList();
    }

    private ComplexResolution resolve(Pdf pdf, RentalType rentalType, List<HousingComplex> hints, LotParcels parcels) {
        AgencyFound agencyFound = pdf.agency().map(complex -> fromAgency(complex, rentalType, parcels))
                .orElse(AgencyFound.NONE);
        List<HousingComplex> fromAgency = agencyFound.complexes();
        if (!pdf.foundByAddress().isEmpty() && !fromAgency.isEmpty()) {
            return both(pdf, fromAgency);
        }
        if (!pdf.foundByAddress().isEmpty()) {
            return choose(pdf, pdf.foundByAddress());
        }
        if (agencyFound.byAddress() || (pdf.pairedByAddress() && !fromAgency.isEmpty())) {
            if (fromAgency.stream().anyMatch(complex -> inOtherCity(pdf, complex))) {
                return result(pdf, ComplexOutcome.CHOOSE, fromAgency, null,
                        "기관 자료가 공고문과 시·군이 다른 단지에 이어져 있습니다. 단지를 확인하세요.");
            }
            return choose(pdf, fromAgency);
        }
        if (!fromAgency.isEmpty()) {
            return result(pdf, ComplexOutcome.CHOOSE, fromAgency, null,
                    "주소로 단지를 찾지 못했습니다. 기관 자료에 이어져 있던 단지를 후보로 보이니 단지를 확인하세요.");
        }
        if (!hints.isEmpty()) {
            return result(pdf, ComplexOutcome.CHOOSE, hints, null,
                    "주소로 단지를 찾지 못했습니다. 기관 단지를 후보로 보이니 단지를 확인하세요.");
        }
        if (pdf.searched() || agencyFound.searched()) {
            return result(pdf, ComplexOutcome.NEW, List.of(), null, "등록된 단지가 없습니다. 새 단지 등록이 필요합니다.");
        }
        if (hasAddress(pdf)) {
            return result(pdf, ComplexOutcome.CHOOSE, List.of(), null,
                    "단지 주소로 찾아보지 못했습니다. 번지가 없거나 주소 검색을 쓸 수 없었습니다. 이름으로 찾으세요.");
        }
        return result(pdf, ComplexOutcome.CHOOSE, List.of(), null,
                "공고문과 기관 자료에 단지 주소가 없어 주소로 찾지 못했습니다. 이름으로 찾으세요.");
    }

    /** 단지가 공고문이나 짝지은 준비 단지의 주소와 다른 시·군에 있는지. 도로명과 건물번호는 다른 시에도 똑같이 있다. */
    private static boolean inOtherCity(Pdf pdf, HousingComplex complex) {
        if (complex.getAddress() == null || complex.getAddress().getRoadAddress() == null) {
            return false;
        }
        return Stream.concat(pdf.address().stream(), pdf.agency().map(AgencyComplex::getRoadAddress).stream())
                .anyMatch(address -> DistrictNames.differInCity(address, complex.getAddress().getRoadAddress()));
    }

    private static boolean hasAddress(Pdf pdf) {
        return pdf.address().isPresent()
                || pdf.agency().map(AgencyComplex::getRoadAddress).filter(Objects::nonNull).isPresent();
    }

    /**
     * 준비 단지 주소로 찾은 단지와 그 준비 단지의 연결 단지. byAddress는 준비 단지 주소로 찾은 단지가 하나라도 있었는지, searched는
     * 준비 단지 주소로 한 곳을 정해 찾아봤는지다.
     */
    private record AgencyFound(List<HousingComplex> complexes, boolean byAddress, boolean searched) {
        static final AgencyFound NONE = new AgencyFound(List.of(), false, false);
    }

    private AgencyFound fromAgency(AgencyComplex agency, RentalType rentalType, LotParcels parcels) {
        Map<Long, HousingComplex> found = new LinkedHashMap<>();
        SameAddressComplexes.Found byAddress = agency.getRoadAddress() == null ? SameAddressComplexes.Found.NONE
                : sameAddress.find(List.of(agency.getRoadAddress()), rentalType, parcels);
        byAddress.complexes().forEach(complex -> found.putIfAbsent(complex.getId(), complex));
        HousingComplex linked = agency.linkedComplex();
        if (linked != null) {
            found.putIfAbsent(linked.getId(), linked);
        }
        return new AgencyFound(List.copyOf(found.values()), !byAddress.complexes().isEmpty(), byAddress.searched());
    }

    private ComplexResolution both(Pdf pdf, List<HousingComplex> fromAgency) {
        Set<Long> agencyIds = fromAgency.stream().map(HousingComplex::getId).collect(Collectors.toSet());
        List<HousingComplex> common = pdf.foundByAddress().stream()
                .filter(complex -> agencyIds.contains(complex.getId())).toList();
        if (!common.isEmpty()) {
            return choose(pdf, common);
        }
        Map<Long, HousingComplex> union = new LinkedHashMap<>();
        pdf.foundByAddress().forEach(complex -> union.putIfAbsent(complex.getId(), complex));
        fromAgency.forEach(complex -> union.putIfAbsent(complex.getId(), complex));
        return result(pdf, ComplexOutcome.CONFLICT, List.copyOf(union.values()), null,
                "공고문 주소와 기관 주소가 서로 다른 단지를 가리킵니다. 단지를 확인하세요.");
    }

    /** 후보가 하나면 그 단지, 여럿이면 이름이 같은 단지가 하나일 때만 그 단지로 정한다. */
    private ComplexResolution choose(Pdf pdf, List<HousingComplex> candidates) {
        if (candidates.size() == 1) {
            return result(pdf, ComplexOutcome.LINKED, candidates, candidates.getFirst(), null);
        }
        Set<String> names = announcedNames(pdf);
        List<HousingComplex> named = candidates.stream().filter(complex -> names.contains(complex.getName().strip()))
                .toList();
        if (named.size() == 1) {
            return result(pdf, ComplexOutcome.LINKED, List.of(named.getFirst()), named.getFirst(), null);
        }
        return result(pdf, ComplexOutcome.CHOOSE, candidates, null,
                "같은 주소의 단지가 여러 곳입니다. 단지를 확인하세요.");
    }

    private static Set<String> announcedNames(Pdf pdf) {
        Set<String> names = new HashSet<>();
        names.add(pdf.complex().sheetName());
        pdf.complex().overview().ifPresent(overview -> names.add(overview.name()));
        pdf.agency().ifPresent(agency -> names.add(agency.getSourceComplexName().strip()));
        names.remove("");
        return names;
    }

    private static ComplexResolution result(Pdf pdf, ComplexOutcome outcome, List<HousingComplex> candidates,
            HousingComplex linked, String reason) {
        List<ComplexCandidate> sorted = candidates.stream()
                .sorted(Comparator.comparing(HousingComplex::getId)).map(complex -> candidate(complex, false))
                .toList();
        var overview = pdf.complex().overview();
        return new ComplexResolution(pdf.complex().sheetName(), canonicalName(pdf),
                overview.map(PdfComplexes.Overview::address).orElse(null),
                overview.map(PdfComplexes.Overview::totalHouseholdCount).orElse(null),
                pdf.agency().map(PdfComplexLinking::paired).orElse(null), outcome,
                linked == null ? null : linked.getId(), linked == null ? null : linked.getName(), sorted, reason);
    }

    /** 정본 공고 단지 이름: 공급표 단지명, 비면 짝 개요 이름, 비면 짝 준비 단지 이름. 없으면 null이다. */
    private static String canonicalName(Pdf pdf) {
        String announced = pdf.complex().announcedName();
        if (!announced.isEmpty()) {
            return announced;
        }
        return pdf.agency().map(agency -> agency.getSourceComplexName().strip()).filter(name -> !name.isEmpty())
                .orElse(null);
    }

    private static PairedAgencyComplex paired(AgencyComplex agency) {
        HousingComplex linked = agency.linkedComplex();
        return new PairedAgencyComplex(agency.getId(), agency.getSourceComplexName(), agency.getRoadAddress(),
                linked == null ? null : linked.getId(), linked == null ? null : linked.getName());
    }

    private static ComplexCandidate candidate(HousingComplex complex, boolean sameName) {
        String roadAddress = complex.getAddress() == null ? null : complex.getAddress().getRoadAddress();
        return new ComplexCandidate(complex.getId(), complex.getName(), roadAddress, complex.getSupplyType(),
                complex.getTotalHouseholdCount(), complex.acceptsAnnouncementName(), sameName);
    }
}
