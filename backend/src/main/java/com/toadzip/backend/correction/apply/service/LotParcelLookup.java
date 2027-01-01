package com.toadzip.backend.correction.apply.service;

import com.toadzip.backend.location.domain.JusoAddress;
import com.toadzip.backend.location.domain.LotAddress;
import com.toadzip.backend.location.domain.RoadNumberAddress;
import com.toadzip.backend.location.exception.AddressLookupException;
import com.toadzip.backend.location.repository.external.JusoAddressClient;
import com.toadzip.backend.location.service.UnbuiltLotLookup;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

/**
 * 지번으로 적힌 주소(학익동 757)가 가리키는 필지를 주소 검색(도로명주소 API)으로 찾는다. 건물이 아직 없어 주소 검색에 나오지 않는 새 단지의
 * 땅은 {@link UnbuiltLotLookup}으로 찾는다. 외부 호출이라 응답을 기다리는 동안(호출마다 연결 2초·응답 3초 제한) DB 트랜잭션과 행 잠금을
 * 쥐지 않도록 트랜잭션을 열기 전에 부른다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class LotParcelLookup {
    private final JusoAddressClient juso;
    private final UnbuiltLotLookup unbuiltLots;

    /** 도로명과 건물번호로 적힌 주소는 그대로 단지를 찾을 수 있어 검색하지 않는다. 같은 주소는 한 번만 검색한다. */
    LotParcels lookUp(Collection<String> addresses) {
        Map<String, LotParcels.Parcel> parcels = new HashMap<>();
        boolean unavailable = false;
        for (String address : addresses.stream().filter(Objects::nonNull).map(String::strip).distinct()
                .filter(address -> RoadNumberAddress.parse(address).isEmpty()).toList()) {
            try {
                lotParcel(address).ifPresent(parcel -> parcels.put(address, parcel));
            } catch (AddressLookupException | RestClientException failure) {
                // 검색을 쓸 수 없으면(키 없음·장애·응답 형식 오류) 찾지 않고 관리자가 고르게 둔다. 자동 공개는 나중에 다시 찾는다.
                log.warn("event=same_address.lot_lookup.failed reason={}", failure.getClass().getSimpleName());
                unavailable = unavailable || isUnavailable(failure);
            }
        }
        return new LotParcels(parcels, unavailable);
    }

    /** 검색어가 잘못됐다는 답은 다시 찾아도 같다. */
    private static boolean isUnavailable(RuntimeException failure) {
        return !(failure instanceof AddressLookupException lookup) || lookup.isUnavailable();
    }

    /** 지번 주소가 가리키는 필지. 시도부터 적은 주소만 검색하고, 같은 시·군·구·동·번지의 필지가 하나일 때만 쓴다. 여럿이면 어느 곳인지 모른다. */
    private Optional<LotParcels.Parcel> lotParcel(String address) {
        Optional<LotAddress> written = LotAddress.parse(address);
        if (written.isEmpty()) {
            return Optional.empty();
        }
        LotAddress lot = written.get();
        // 검색은 비슷한 번지(757-1)·다른 지역의 같은 동 이름도 돌려주므로 적은 시·군·구·동·번지와 같은 필지만 남긴다.
        List<JusoAddress> built = juso.search(lot.written(), 5).stream().filter(found -> isSameLot(lot, found))
                .toList();
        if (built.isEmpty()) {
            return unbuiltLots.find(lot).place().map(place -> new LotParcels.Parcel(place.pnu(), ""));
        }
        if (built.stream().map(JusoAddress::pnu).distinct().count() > 1) {
            return Optional.empty();
        }
        return Optional.of(new LotParcels.Parcel(built.getFirst().pnu(), built.getFirst().roadAddress()));
    }

    private static boolean isSameLot(LotAddress lot, JusoAddress found) {
        return found.legalDongCode() != null && found.legalDongCode().matches("\\d{10}")
                && found.jibunAddress() != null && lot.isInSameDong(found.jibunAddress())
                && found.mountain() == lot.mountain() && found.lotMainNumber() == lot.mainNumber()
                && found.lotSubNumber() == lot.subNumber();
    }
}
