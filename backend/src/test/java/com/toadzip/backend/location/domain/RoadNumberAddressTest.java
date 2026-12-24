package com.toadzip.backend.location.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RoadNumberAddressTest {

    @Test
    void 시도_긴_표기를_짧은_표기로_맞추고_구_표기는_비교하지_않는다() {
        assertThat(RoadNumberAddress.parse("충청북도 청주시 상당구 상당로 100-2"))
                .contains(new RoadNumberAddress("충북", "상당로", "100-2"));
        assertThat(RoadNumberAddress.parse("경기도 화성시 동탄구 동탄대로 100"))
                .isEqualTo(RoadNumberAddress.parse("경기 화성시 동탄대로 100"));
    }

    @Test
    void 통합특별시의_자치구_주소는_옛_광주광역시로_시군_주소는_옛_전라남도로_읽는다() {
        assertThat(RoadNumberAddress.parse("전남광주통합특별시 광산구 무진대로 246-7"))
                .contains(new RoadNumberAddress("광주", "무진대로", "246-7"))
                .isEqualTo(RoadNumberAddress.parse("광주광역시 광산구 무진대로 246-7"));
        assertThat(RoadNumberAddress.parse("전남광주통합특별시 고흥군 도양읍 무진대로 246-7"))
                .contains(new RoadNumberAddress("전남", "무진대로", "246-7"))
                .isEqualTo(RoadNumberAddress.parse("전라남도 고흥군 도양읍 무진대로 246-7"));
    }

    @Test
    void 시도나_건물번호가_없으면_주소_키를_만들지_않는다() {
        assertThat(RoadNumberAddress.parse("화성시 동탄대로 100")).isEmpty();
        assertThat(RoadNumberAddress.parse("경기도 화성시 동탄 A1블록")).isEmpty();
        assertThat(RoadNumberAddress.parse(" ")).isEmpty();
    }

    @Test
    void 번호_뒤에_가나_숫자가_이어지는_동_이름은_도로명_건물번호로_읽지_않는다() {
        assertThat(RoadNumberAddress.parse("서울특별시 종로구 종로1가 54")).isEmpty();
        assertThat(RoadNumberAddress.parse("서울특별시 중구 을지로3가")).isEmpty();
        assertThat(RoadNumberAddress.parse("서울 중구 충무로2가 12-1")).isEmpty();
        assertThat(RoadNumberAddress.parse("서울 중구 퇴계로 12-3가")).isEmpty();
        // 괄호 안 동 이름이나 뒤따르는 동 이름은 건물번호를 가리지 않는다.
        assertThat(RoadNumberAddress.parse("서울특별시 중구 세종대로 110(태평로1가)"))
                .contains(new RoadNumberAddress("서울", "세종대로", "110"));
        assertThat(RoadNumberAddress.parse("서울특별시 종로구 종로 1 종로1가"))
                .contains(new RoadNumberAddress("서울", "종로", "1"));
        assertThat(RoadNumberAddress.parse("서울특별시 중구 세종대로23길 47"))
                .contains(new RoadNumberAddress("서울", "세종대로23길", "47"));
    }

    @Test
    void 도로명과_번길_사이를_띄어_써도_같은_도로명으로_읽고_번길_숫자는_건물번호로_읽지_않는다() {
        assertThat(RoadNumberAddress.parse("경기도 남양주시 다산중앙로 145번길 38"))
                .contains(new RoadNumberAddress("경기", "다산중앙로145번길", "38"))
                .isEqualTo(RoadNumberAddress.parse("경기 남양주시 다산중앙로145번길 38"));
        assertThat(RoadNumberAddress.parse("서울특별시 중구 세종대로 23길 47"))
                .contains(new RoadNumberAddress("서울", "세종대로23길", "47"));
        // 건물번호 없이 길 이름까지만 적힌 주소는 키가 없다.
        assertThat(RoadNumberAddress.parse("경기도 남양주시 다산중앙로 145번길")).isEmpty();
    }

    @Test
    void 느슨한_키는_도로명_숫자를_빼고_건물번호가_같을_때만_같다() {
        var exact = RoadNumberAddress.parse("광주광역시 북구 광주역8로 14").orElseThrow();
        var missingDigit = RoadNumberAddress.parse("광주 북구 광주역로 14").orElseThrow();
        assertThat(exact).isNotEqualTo(missingDigit);
        assertThat(exact.looseKey()).isEqualTo(missingDigit.looseKey());

        var first = RoadNumberAddress.parse("경기도 남양주시 다산중앙로 145번길 36").orElseThrow();
        var second = RoadNumberAddress.parse("경기도 남양주시 다산중앙로 145번길 38").orElseThrow();
        assertThat(first.looseKey()).isNotEqualTo(second.looseKey());
    }

    @Test
    void 도로명과_건물번호가_같아도_적힌_시군이_다르면_같은_곳이_아니다() {
        String suwon = "경기도 수원시 팔달구 중앙로 100";

        assertThat(RoadNumberAddress.samePlace(suwon, "경기도 안산시 단원구 중앙로 100")).isFalse();
        assertThat(RoadNumberAddress.samePlace(suwon, "경기 수원시 중앙로 100")).isTrue();
        assertThat(RoadNumberAddress.samePlace(suwon, "경기도 중앙로 100")).isTrue();
        assertThat(RoadNumberAddress.samePlace("경기도 여주군 여흥로 1", "경기도 여주시 여흥로 1")).isTrue();
        assertThat(RoadNumberAddress.samePlace(suwon, null)).isFalse();
    }
}
