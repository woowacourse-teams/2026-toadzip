package com.toadzip.backend.correction.publication.service;

import com.toadzip.backend.correction.apply.domain.PdfComplexes;
import com.toadzip.backend.correction.apply.dto.SupplyCorrection.ComplexResolution;
import com.toadzip.backend.correction.apply.dto.SupplyCorrection.PairedAgencyComplex;
import com.toadzip.backend.correction.apply.service.PdfComplexLinking;
import com.toadzip.backend.correction.publication.domain.NewComplexName;
import com.toadzip.backend.correction.publication.domain.PublicationHold;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.dto.request.AdminHousingComplexCreateRequest;
import com.toadzip.backend.housing.dto.request.AdminHousingComplexCreateRequest.AddressRequest;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.housing.service.AdminHousingComplexRegistrationService;
import com.toadzip.backend.housing.service.ComplexChangeHistory;
import com.toadzip.backend.location.domain.AddressPlace;
import com.toadzip.backend.location.domain.LotAddress;
import com.toadzip.backend.location.domain.RoadNumberAddress;
import com.toadzip.backend.region.repository.RegionCodeResolver;
import com.toadzip.backend.location.dto.AddressPlaceResult;
import com.toadzip.backend.location.dto.AddressPlaceResult.Outcome;
import com.toadzip.backend.location.service.AddressPlaceLookup;
import com.toadzip.backend.region.exception.InvalidRegionCodeException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 공고문에만 있고 등록되지 않은 단지를 자동 공개가 등록한다. 잘못 만든 단지는 공개 화면에 바로 보이고 다음 공고가 잘못 이어지므로,
 * 공고문 주소가 한 곳을 가리키고 그곳과 그 이름을 쓰는 단지가 하나도 없을 때만 등록한다. 한 단지라도 등록할 수 없으면 어느 단지도
 * 등록하지 않고 사유를 적어 검수로 넘긴다.
 *
 * <p>등록은 공고 공개와 같은 트랜잭션이라, 뒤에서 보류되면 등록한 단지도 함께 되돌려진다.
 */
@Component
@RequiredArgsConstructor
class NewComplexRegistration {
    /** 한 공고에서 자동으로 등록할 단지 수. 넘으면 단지를 찾는 규칙이 어긋난 공고일 수 있고, 수집을 막은 채 주소를 오래 찾게 된다. */
    private static final int MAX_COMPLEXES = 10;
    /** 매입임대는 흩어진 집을 묶어 모집해 단지로 등록할 대상이 아니다. 기관마다 '수요자맞춤형'으로도 적는다. */
    private static final Pattern PURCHASED_HOUSING = Pattern.compile("매입임대|맞춤형");

    private final AddressPlaceLookup addressPlaces;
    private final PdfComplexLinking complexLinking;
    private final HousingComplexRepository complexes;
    private final AdminHousingComplexRegistrationService registrations;
    private final ComplexChangeHistory history;
    private final RegionCodeResolver regions;

    /** 단지를 등록할 공고. rentalType은 새 단지의 공급유형이고 pdf는 공고문의 단지 개요다. */
    record Notice(long id, String name, AgencyCode agency, RentalType rentalType, PdfComplexes pdf) {

        /** 공고문에 없으면 null이다. */
        private Integer parkingCount(ComplexResolution complex) {
            return pdf.complexes().stream().filter(written -> written.sheetName().equals(complex.sheetName()))
                    .flatMap(written -> written.overview().stream()).map(PdfComplexes.Overview::parkingCount)
                    .filter(Objects::nonNull).findFirst().orElse(null);
        }
    }

    /**
     * 외부 주소 검색이라 판정 트랜잭션을 열기 전에 부른다. 검색을 한 번 쓰지 못하면 남은 주소는 부르지 않는다. 하나라도 모르면 등록하지
     * 않으므로, 장애 동안 수집을 막은 채 응답을 기다리지 않는다.
     */
    NewComplexPlaces lookUp(Set<String> addresses) {
        Map<String, AddressPlaceResult> places = new HashMap<>();
        boolean unavailable = false;
        for (String address : addresses) {
            AddressPlaceResult place = AddressPlaceResult.failed(Outcome.UNAVAILABLE);
            if (!unavailable) {
                place = addressPlaces.find(address);
            }
            unavailable = place.outcome() == Outcome.UNAVAILABLE;
            places.put(address, place);
        }
        return new NewComplexPlaces(places);
    }

    /**
     * unregistered(단지 찾기 결과가 NEW인 공고문 단지)를 모두 등록하고 등록한 단지의 ID와 이름을 돌려준다. 판정 트랜잭션 안에서 부른다.
     * 위치를 아직 찾아 두지 않았으면 {@link NewComplexesFound}로 알린다.
     */
    Map<Long, String> register(Notice notice, List<ComplexResolution> unregistered, NewComplexPlaces places) {
        if (unregistered.size() > MAX_COMPLEXES) {
            throw new PublicationHold("등록된 단지가 없는 단지가 " + unregistered.size() + "곳입니다. 단지를 확인하세요.");
        }
        holdIfAny(unregistered.stream().flatMap(complex -> problem(complex, nameProblem(notice, complex))).toList());
        Set<String> addresses = unregistered.stream().flatMap(this::addresses)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (!places.covers(addresses)) {
            throw new NewComplexesFound(addresses);
        }
        Map<ComplexResolution, AddressPlace> located = locate(unregistered, places);
        Map<Long, String> registered = new LinkedHashMap<>();
        located.forEach((complex, place) -> {
            String name = nameOf(complex).value();
            registered.put(registerOne(notice, complex, name, place), name);
        });
        return registered;
    }

    private Optional<String> nameProblem(Notice notice, ComplexResolution complex) {
        if (Stream.concat(Stream.of(notice.name()), names(complex)).anyMatch(
                name -> PURCHASED_HOUSING.matcher(name).find())) {
            return Optional.of("매입임대라");
        }
        NewComplexName name = nameOf(complex);
        Optional<String> unusable = Stream.of(name.problem(), NewComplexName.from(complex.name()).problem())
                .flatMap(Optional::stream).findFirst();
        if (unusable.isPresent()) {
            return unusable;
        }
        return complexLinking.sameNamed(notice.rentalType(), names(complex).collect(Collectors.toSet())).stream()
                .findFirst().map(same -> "이름이 같은 단지" + described(same) + "가 있어");
    }

    /** 단지마다 등록할 한 곳. 정하지 못한 단지가 하나라도 있으면 보류한다. */
    private Map<ComplexResolution, AddressPlace> locate(List<ComplexResolution> unregistered,
            NewComplexPlaces places) {
        Map<ComplexResolution, AddressPlace> located = new LinkedHashMap<>();
        Set<String> taken = new HashSet<>();
        List<String> problems = new ArrayList<>();
        for (ComplexResolution complex : unregistered) {
            List<AddressPlaceResult> results = addresses(complex).map(places::at).toList();
            Map<String, AddressPlace> byParcel = new LinkedHashMap<>();
            results.stream().flatMap(result -> result.place().stream())
                    .forEach(place -> byParcel.putIfAbsent(place.pnu(), place));
            Optional<String> problem = placeProblem(results, List.copyOf(byParcel.values()), taken);
            problem(complex, problem).forEach(problems::add);
            if (problem.isEmpty()) {
                located.put(complex, byParcel.values().iterator().next());
            }
        }
        holdIfAny(problems);
        return located;
    }

    /**
     * 찾은 주소가 한 곳을 가리키고 그곳이 비어 있어야 한다. 공고문 주소와 기관 주소 가운데 하나가 '없는 주소'이면(기관은 번지 없이 동까지만
     * 적기도 한다) 나머지 하나로 정하지만, 여러 곳이거나 확인하지 못한 주소가 있으면 두 주소가 같은 곳인지 알 수 없어 정하지 않는다.
     */
    private Optional<String> placeProblem(List<AddressPlaceResult> results, List<AddressPlace> found,
            Set<String> taken) {
        Optional<Outcome> unsettled = results.stream().map(AddressPlaceResult::outcome)
                .filter(outcome -> outcome != Outcome.FOUND && outcome != Outcome.NOT_FOUND).findFirst();
        if (unsettled.isPresent()) {
            return unsettled.map(NewComplexRegistration::notLocated);
        }
        if (found.isEmpty()) {
            return Optional.of(notLocated(Outcome.NOT_FOUND));
        }
        if (found.size() > 1) {
            return Optional.of("공고문 주소와 기관 주소가 서로 다른 곳이라");
        }
        AddressPlace place = found.getFirst();
        if (!taken.add(place.pnu())) {
            return Optional.of("이 공고의 다른 단지와 같은 곳이라");
        }
        return occupant(place);
    }

    private static String notLocated(Outcome outcome) {
        return switch (outcome) {
            case SEVERAL -> "주소 검색에 같은 주소가 여러 곳이라";
            case NO_COORDINATE -> "주소의 좌표를 찾지 못해";
            case UNDETERMINED -> "지번의 위치를 하나로 정하지 못해";
            case UNAVAILABLE -> "주소 검색을 쓸 수 없어";
            case NOT_FOUND, FOUND -> "주소 검색에 같은 주소가 없어";
        };
    }

    /**
     * 같은 필지, 같은 도로명주소, 같은 지번의 단지. PNU 없이 주소만 저장된 단지도 있어 주소로도 견준다. 공급유형이 달라도 등록하지
     * 않는다. 한 곳에 공급유형이 여럿인 단지인지, 공고문의 유형이나 주소가 잘못된 것인지 여기서 가릴 수 없다. 관리자가 휴지통으로 옮긴
     * 단지도 다시 만들지 않는다.
     */
    private Optional<String> occupant(AddressPlace place) {
        return Stream.of(complexes.findAllIncludingTrashByPnu(place.pnu()).stream(), sameRoad(place), sameLot(place))
                .flatMap(Function.identity()).findFirst()
                .map(complex -> "같은 곳에 다른 단지" + described(complex) + "가 있어");
    }

    private Stream<HousingComplex> sameRoad(AddressPlace place) {
        return RoadNumberAddress.parse(place.address()).stream()
                .flatMap(key -> complexes.findAllIncludingTrashByAddressPart(key.road()).stream())
                .filter(complex -> RoadNumberAddress.samePlace(place.address(), complex.getAddress().getRoadAddress()));
    }

    private Stream<HousingComplex> sameLot(AddressPlace place) {
        return LotAddress.parse(place.jibunAddress()).stream()
                .flatMap(lot -> complexes.findAllIncludingTrashByAddressPart(lot.dongAndNumber()).stream()
                        .filter(complex -> LotAddress.parse(complex.getAddress().getRoadAddress())
                                .filter(stored -> stored.sameLotAs(lot) || lot.sameLotAs(stored)).isPresent()));
    }

    private static String described(HousingComplex complex) {
        String type = complex.getSupplyType().legacyStoredValue();
        if (complex.isAdminDeleted()) {
            return "('" + complex.getName() + "', " + type + ", 휴지통)";
        }
        return "('" + complex.getName() + "', " + type + ")";
    }

    private long registerOne(Notice notice, ComplexResolution complex, String name, AddressPlace place) {
        String dong = place.legalDongCode();
        var address = new AddressRequest(place.address(), place.pnu(), dong, dong.substring(0, 2),
                dong.substring(0, 5), place.coordinate().latitude(), place.coordinate().longitude());
        // 준공일·난방처럼 공고문 단지 개요에 없는 값은 비워 둔다. 공개 화면에 미확인으로 보인다.
        var request = new AdminHousingComplexCreateRequest(name, notice.rentalType(), notice.agency(), address,
                complex.totalHouseholdCount(), null, null, null, null, null, notice.parkingCount(complex), null,
                null);
        try {
            long id = registrations.registerFromAnnouncement(request).housingComplexId();
            history.record(id, "REGISTER_FROM_ANNOUNCEMENT", PdfPublicationScheduler.ACTOR, Map.of(),
                    Map.of("name", name, "rentalType", notice.rentalType().name(), "roadAddress", place.address(),
                            "pnu", place.pnu(), "announcementId", notice.id()));
            return id;
        } catch (InvalidRegionCodeException unknown) {
            throw new PublicationHold(message(complex, "행정구역 코드를 확인할 수 없어"), unknown);
        }
    }

    /** 새 단지의 이름. 기관이 주소와 함께 알려 준 이름이 있으면 그 이름, 없으면 공고문 이름이다. */
    private static NewComplexName nameOf(ComplexResolution complex) {
        return NewComplexName.from(Optional.ofNullable(complex.agencyComplex()).map(PairedAgencyComplex::name)
                .filter(name -> !name.isBlank()).orElse(complex.name()));
    }

    private static Stream<String> names(ComplexResolution complex) {
        return Stream.concat(Stream.of(complex.sheetName(), complex.name()),
                        Stream.ofNullable(complex.agencyComplex()).map(PairedAgencyComplex::name))
                .filter(name -> !name.isBlank());
    }

    /** 위치를 찾을 주소. 단지 찾기({@link PdfComplexLinking})처럼 공고문이 뺀 시도를 채운다. */
    private Stream<String> addresses(ComplexResolution complex) {
        return Stream.concat(Stream.ofNullable(complex.address()).map(regions::withProvince),
                        Stream.ofNullable(complex.agencyComplex()).map(PairedAgencyComplex::roadAddress))
                .filter(Objects::nonNull).map(String::strip).filter(address -> !address.isEmpty()).distinct();
    }

    private static Stream<String> problem(ComplexResolution complex, Optional<String> cause) {
        return cause.stream().map(reason -> message(complex, reason));
    }

    private static String message(ComplexResolution complex, String cause) {
        return complex.name() + ": 등록된 단지를 찾지 못했고, " + cause + " 자동으로 등록하지 않았습니다.";
    }

    private static void holdIfAny(List<String> problems) {
        if (!problems.isEmpty()) {
            throw new PublicationHold(String.join(" / ", problems));
        }
    }
}
