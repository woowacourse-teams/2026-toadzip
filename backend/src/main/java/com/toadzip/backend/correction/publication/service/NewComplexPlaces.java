package com.toadzip.backend.correction.publication.service;

import com.toadzip.backend.location.dto.AddressPlaceResult;
import com.toadzip.backend.location.dto.AddressPlaceResult.Outcome;
import java.util.Collection;
import java.util.Map;

/** 새로 등록할 단지의 주소마다 판정 트랜잭션 밖에서 찾아 둔 위치. */
record NewComplexPlaces(Map<String, AddressPlaceResult> byAddress) {
    static final NewComplexPlaces NOT_LOOKED_UP = new NewComplexPlaces(Map.of());

    NewComplexPlaces {
        byAddress = Map.copyOf(byAddress);
    }

    boolean covers(Collection<String> addresses) {
        return byAddress.keySet().containsAll(addresses);
    }

    AddressPlaceResult at(String address) {
        return byAddress.get(address);
    }

    /** 검색을 쓰지 못한 주소가 있는지. 나중에 다시 찾으면 달라질 수 있다. */
    boolean unavailable() {
        return byAddress.values().stream().anyMatch(result -> result.outcome() == Outcome.UNAVAILABLE);
    }
}
