package com.toadzip.backend.location.dto;

import com.toadzip.backend.location.domain.AddressPlace;
import java.util.Optional;

/** 주소가 가리키는 곳을 찾은 결과. 한 곳으로 정했으면 FOUND이고 그때만 place가 있다. */
public record AddressPlaceResult(Outcome outcome, Optional<AddressPlace> place) {

    /**
     * UNDETERMINED는 그런 땅은 있지만 건물이 이미 있거나 좌표·법정동코드를 하나로 정하지 못한 것이다. 없는 주소(NOT_FOUND)와 달리 다른
     * 주소로 대신하면 안 된다. UNAVAILABLE은 주소가 없다는 답이 아니라 검색을 쓰지 못한 것이라 나중에 다시 찾으면 달라질 수 있다.
     */
    public enum Outcome { FOUND, NOT_FOUND, SEVERAL, NO_COORDINATE, UNDETERMINED, UNAVAILABLE }

    public static AddressPlaceResult found(AddressPlace place) {
        return new AddressPlaceResult(Outcome.FOUND, Optional.of(place));
    }

    public static AddressPlaceResult failed(Outcome outcome) {
        return new AddressPlaceResult(outcome, Optional.empty());
    }
}
