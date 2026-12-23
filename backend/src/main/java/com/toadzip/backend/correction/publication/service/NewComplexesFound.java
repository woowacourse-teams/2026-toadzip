package com.toadzip.backend.correction.publication.service;

import com.toadzip.backend.correction.publication.domain.PublicationHold;
import java.util.Set;

/**
 * 공고문에만 있는 단지를 등록해야 하는데 그 위치를 아직 찾아 두지 않았다. 위치 찾기는 외부 호출이라 판정 트랜잭션 안에서 하지 않고, 이
 * 예외로 판정을 되돌린 뒤 addresses의 위치를 찾아 다시 판정한다.
 */
class NewComplexesFound extends PublicationHold {
    private final Set<String> addresses;

    NewComplexesFound(Set<String> addresses) {
        super("새로 등록할 단지의 위치를 찾지 못했습니다. 단지를 확인하세요.");
        this.addresses = Set.copyOf(addresses);
    }

    Set<String> addresses() {
        return addresses;
    }
}
