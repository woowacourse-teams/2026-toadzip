package com.toadzip.backend.location.service;

import com.toadzip.backend.location.domain.AddressPlace;
import com.toadzip.backend.location.domain.GeocodedAddress;
import com.toadzip.backend.location.domain.JusoAddress;
import com.toadzip.backend.location.domain.LandParcelNumber;
import com.toadzip.backend.location.domain.LotAddress;
import com.toadzip.backend.location.domain.Wgs84Coordinate;
import com.toadzip.backend.location.dto.AddressPlaceResult;
import com.toadzip.backend.location.dto.AddressPlaceResult.Outcome;
import com.toadzip.backend.location.repository.external.JusoAddressClient;
import com.toadzip.backend.location.repository.external.NaverGeocodingClient;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 도로명주소 API에 없는 지번(건물이 아직 없는 새 단지의 땅)의 위치를 찾는다. 도로명주소 API는 건물이 있는 주소만 돌려주므로, 지도 좌표
 * 검색이 같은 지번을 찾아 줄 때만 실제로 있는 땅으로 본다. PNU는 같은 동의 다른 건물에서 읽은 법정동코드와 번지로 만든다.
 */
@Component
@RequiredArgsConstructor
public class UnbuiltLotLookup {
    /** 같은 이름의 다른 동이 섞여 와도 그 동의 건물이 하나는 들어올 만큼 받는다. */
    private static final int NEIGHBORS = 20;

    private final NaverGeocodingClient geocoding;
    private final JusoAddressClient juso;

    /** 검색을 쓸 수 없으면 AddressLookupException이다. */
    public AddressPlaceResult find(LotAddress lot) {
        List<GeocodedAddress> same = geocoding.geocode(lot.written()).stream()
                .filter(found -> isSameLot(lot, found)).toList();
        if (same.isEmpty()) {
            return AddressPlaceResult.failed(Outcome.NOT_FOUND);
        }
        // 도로명주소가 있으면 건물이 있는 땅이다. 그 건물의 단지가 도로명주소로 등록돼 있어도 여기서는 알 수 없다.
        boolean built = same.stream().anyMatch(found -> !found.roadAddress().isBlank());
        List<Wgs84Coordinate> coordinates = same.stream().map(GeocodedAddress::coordinate).distinct().toList();
        if (built || coordinates.size() != 1) {
            return AddressPlaceResult.failed(Outcome.UNDETERMINED);
        }
        return legalDongCode(lot).map(code -> AddressPlaceResult.found(new AddressPlace(lot.written(), lot.written(),
                        LandParcelNumber.of(code, lot.mountain(), lot.mainNumber(), lot.subNumber()), code,
                        coordinates.getFirst())))
                .orElse(AddressPlaceResult.failed(Outcome.UNDETERMINED));
    }

    private static boolean isSameLot(LotAddress lot, GeocodedAddress found) {
        return LotAddress.parse(found.jibunAddress()).filter(lot::sameLotAs).isPresent();
    }

    private Optional<String> legalDongCode(LotAddress lot) {
        List<String> codes = juso.search(lot.dongAddress(), NEIGHBORS).stream()
                .filter(neighbor -> lot.isInSameDong(neighbor.jibunAddress())).map(JusoAddress::legalDongCode)
                .filter(code -> code.matches("\\d{10}")).distinct().toList();
        if (codes.size() != 1) {
            return Optional.empty();
        }
        return Optional.of(codes.getFirst());
    }
}
