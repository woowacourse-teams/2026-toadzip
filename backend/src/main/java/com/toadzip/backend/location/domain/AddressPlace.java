package com.toadzip.backend.location.domain;

/**
 * 주소 하나가 가리키는 한 곳. address는 단지 주소로 저장할 표기이고, 건물이 없어 도로명주소가 없는 곳은 지번 주소다.
 *
 * @param jibunAddress 같은 곳의 지번 주소. 지번으로만 저장된 단지와 견줄 때 쓴다.
 */
public record AddressPlace(String address, String jibunAddress, String pnu, String legalDongCode,
        Wgs84Coordinate coordinate) {
}
