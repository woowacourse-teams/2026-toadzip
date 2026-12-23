package com.toadzip.backend.location.service;

import com.toadzip.backend.location.domain.AddressKeywordMatch;
import com.toadzip.backend.location.domain.AddressPlace;
import com.toadzip.backend.location.domain.DistrictNames;
import com.toadzip.backend.location.domain.GeocodedAddress;
import com.toadzip.backend.location.domain.JusoAddress;
import com.toadzip.backend.location.domain.LotAddress;
import com.toadzip.backend.location.domain.RoadNumberAddress;
import com.toadzip.backend.location.domain.Wgs84Coordinate;
import com.toadzip.backend.location.dto.AddressPlaceResult;
import com.toadzip.backend.location.dto.AddressPlaceResult.Outcome;
import com.toadzip.backend.location.exception.AddressLookupException;
import com.toadzip.backend.location.exception.RoadAddressGeocodingException;
import com.toadzip.backend.location.repository.external.JusoAddressClient;
import com.toadzip.backend.location.repository.external.NaverGeocodingClient;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

/**
 * 사람이 후보를 고르지 않고 주소 하나로 단지의 위치(저장할 주소, PNU, 법정동코드, 좌표)를 정한다. 적힌 주소와 같은 곳이 정확히 하나일
 * 때만 정하고, 비슷한 주소로 대신하지 않는다. 건물이 아직 없는 지번과 출입구 좌표가 없는 건물은 지도 좌표 검색으로 보완한다. 외부
 * 호출이 여러 번이라 DB 트랜잭션을 열기 전에 부른다.
 */
@Service
@RequiredArgsConstructor
public class AddressPlaceLookup {
    private static final int MAX_CANDIDATES = 5;

    private final JusoAddressClient juso;
    private final UtmKCoordinateConverter converter;
    private final NaverGeocodingClient geocoding;
    private final UnbuiltLotLookup unbuiltLots;

    public AddressPlaceResult find(String address) {
        try {
            return look(address.strip());
        } catch (AddressLookupException | RestClientException failure) {
            return failed(failure);
        }
    }

    /** 검색어가 잘못됐다는 답은 다시 찾아도 같으므로 찾지 못한 것으로 본다. */
    private static AddressPlaceResult failed(RuntimeException failure) {
        if (failure instanceof AddressLookupException lookup && !lookup.isUnavailable()) {
            return AddressPlaceResult.failed(Outcome.NOT_FOUND);
        }
        return AddressPlaceResult.failed(Outcome.UNAVAILABLE);
    }

    private AddressPlaceResult look(String address) {
        Optional<LotAddress> lot = lot(address);
        String keyword = lot.map(LotAddress::written).orElse(address);
        List<JusoAddress> same = juso.search(keyword, MAX_CANDIDATES).stream()
                .filter(found -> isSamePlace(keyword, found)).distinct().toList();
        if (same.size() > 1) {
            return AddressPlaceResult.failed(Outcome.SEVERAL);
        }
        if (same.isEmpty()) {
            return lot.map(unbuiltLots::find).orElse(AddressPlaceResult.failed(Outcome.NOT_FOUND));
        }
        JusoAddress building = same.getFirst();
        return coordinate(building).map(coordinate -> AddressPlaceResult.found(new AddressPlace(building.roadAddress(),
                        building.jibunAddress(), building.pnu(), building.legalDongCode(), coordinate)))
                .orElse(AddressPlaceResult.failed(Outcome.NO_COORDINATE));
    }

    /** 도로명과 건물번호로 적은 주소는 괄호 안에 지번이 있어도 도로명주소로만 찾는다. */
    private static Optional<LotAddress> lot(String address) {
        if (RoadNumberAddress.parse(address).isPresent()) {
            return Optional.empty();
        }
        return LotAddress.parse(address);
    }

    private static boolean isSamePlace(String address, JusoAddress found) {
        return found.legalDongCode().matches("\\d{10}") && !found.roadAddress().isBlank()
                && AddressKeywordMatch.matches(address, found)
                && (DistrictNames.agree(address, found.roadAddress())
                || DistrictNames.agree(address, found.jibunAddress()));
    }

    private Optional<Wgs84Coordinate> coordinate(JusoAddress building) {
        Optional<Wgs84Coordinate> entrance = entrance(building);
        if (entrance.isPresent()) {
            return entrance;
        }
        List<Wgs84Coordinate> located = geocoding.geocode(building.roadAddress()).stream()
                .filter(found -> isSameRoadAddress(building, found)).map(GeocodedAddress::coordinate).distinct()
                .toList();
        if (located.size() != 1) {
            return Optional.empty();
        }
        return Optional.of(located.getFirst());
    }

    private Optional<Wgs84Coordinate> entrance(JusoAddress building) {
        try {
            return juso.coordinate(building).map(converter::convert);
        } catch (RoadAddressGeocodingException unconvertible) {
            return Optional.empty();
        }
    }

    private static boolean isSameRoadAddress(JusoAddress building, GeocodedAddress found) {
        Optional<RoadNumberAddress> road = RoadNumberAddress.parse(building.roadAddress());
        return road.isPresent() && road.equals(RoadNumberAddress.parse(found.roadAddress()))
                && DistrictNames.agree(building.roadAddress(), found.roadAddress());
    }
}
