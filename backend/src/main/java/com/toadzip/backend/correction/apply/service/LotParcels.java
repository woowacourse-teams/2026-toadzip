package com.toadzip.backend.correction.apply.service;

import com.toadzip.backend.location.domain.JusoAddress;
import java.util.Map;
import java.util.Optional;

/**
 * 지번으로 적힌 주소마다 주소 검색으로 찾아 둔 필지. 주소 검색은 외부 호출이라 DB 트랜잭션을 열기 전에 해 두고
 * ({@link PdfComplexLinking#lookUpParcels}), 트랜잭션 안의 단지 찾기는 이 결과만 읽는다. 찾아 두지 않은 주소(찾아 둔 뒤에 바뀐 준비 단지
 * 주소)는 필지를 찾지 못한 주소와 같이 다룬다.
 */
public final class LotParcels {
    private final Map<String, JusoAddress> byAddress;

    /** byAddress의 주소는 앞뒤 공백이 없다. */
    LotParcels(Map<String, JusoAddress> byAddress) {
        this.byAddress = Map.copyOf(byAddress);
    }

    Optional<JusoAddress> at(String address) {
        return Optional.ofNullable(byAddress.get(address.strip()));
    }
}
