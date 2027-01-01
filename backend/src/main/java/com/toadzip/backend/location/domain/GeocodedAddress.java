package com.toadzip.backend.location.domain;

/** 지도 좌표 검색이 돌려준 주소 한 건. 건물이 없는 지번은 도로명주소가 비어 있다. */
public record GeocodedAddress(String roadAddress, String jibunAddress, Wgs84Coordinate coordinate) {
}
