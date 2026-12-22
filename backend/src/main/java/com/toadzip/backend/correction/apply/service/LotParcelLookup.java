package com.toadzip.backend.correction.apply.service;

import com.toadzip.backend.location.domain.JusoAddress;
import com.toadzip.backend.location.domain.RoadNumberAddress;
import com.toadzip.backend.location.exception.AddressLookupException;
import com.toadzip.backend.location.repository.external.JusoAddressClient;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

/**
 * 지번으로 적힌 주소(학익동 757)가 가리키는 필지를 주소 검색(도로명주소 API)으로 찾는다. 외부 호출이라 응답을 기다리는 동안(주소마다
 * 연결 2초·응답 3초 제한) DB 트랜잭션과 행 잠금을 쥐지 않도록 트랜잭션을 열기 전에 부른다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class LotParcelLookup {
    /** 법정동·리·가와 그 뒤의 번지(757, 산 12-3). 번지는 PNU처럼 네 자리까지다. 번지 뒤에 다른 글자(757동)나 블록 표기(3 블록)가 붙으면 지번이 아니다. */
    private static final Pattern LOT_NUMBER = Pattern.compile(
            "([가-힣][가-힣0-9]*(?:동|리|가))\\s+(산\\s*)?([0-9]{1,4})(?:-([0-9]{1,4}))?(?![0-9가-힣-])(?!\\s*(?:블록|BL|단지|호))");

    private final JusoAddressClient juso;

    /** 도로명과 건물번호로 적힌 주소는 그대로 단지를 찾을 수 있어 검색하지 않는다. 같은 주소는 한 번만 검색한다. */
    LotParcels lookUp(Collection<String> addresses) {
        Map<String, JusoAddress> parcels = new HashMap<>();
        addresses.stream().filter(Objects::nonNull).map(String::strip).distinct()
                .filter(address -> RoadNumberAddress.parse(address).isEmpty())
                .forEach(address -> lotParcel(address).ifPresent(parcel -> parcels.put(address, parcel)));
        return new LotParcels(parcels);
    }

    /** 지번 주소가 가리키는 필지. 시도부터 적은 주소만 검색하고, 같은 시도·동·번지의 필지가 하나일 때만 쓴다. 여럿이면 어느 곳인지 모른다. */
    private Optional<JusoAddress> lotParcel(String address) {
        var lot = LOT_NUMBER.matcher(address);
        Optional<String> province = RoadNumberAddress.province(address);
        if (province.isEmpty() || !lot.find()) {
            return Optional.empty();
        }
        String dong = lot.group(1);
        boolean mountain = lot.group(2) != null;
        int main = Integer.parseInt(lot.group(3));
        int sub = lot.group(4) == null ? 0 : Integer.parseInt(lot.group(4));
        try {
            // 검색은 비슷한 번지(757-1)·다른 지역의 같은 동 이름도 돌려주므로 적은 시도·동·번지와 같은 필지만 남긴다.
            var parcels = juso.search(address, 5).stream()
                    .filter(found -> found.legalDongCode() != null && found.legalDongCode().matches("\\d{10}")
                            && found.jibunAddress() != null && province.equals(RoadNumberAddress.province(found.jibunAddress()))
                            && found.jibunAddress().contains(dong)
                            && found.mountain() == mountain && found.lotMainNumber() == main && found.lotSubNumber() == sub)
                    .toList();
            return parcels.stream().map(JusoAddress::pnu).distinct().count() == 1
                    ? Optional.of(parcels.getFirst()) : Optional.empty();
        } catch (AddressLookupException | RestClientException unavailable) {
            // 검색을 쓸 수 없으면(키 없음·장애·응답 형식 오류) 찾지 않고 관리자가 고르게 둔다.
            log.warn("event=same_address.lot_lookup.failed provider=juso reason={}", unavailable.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
