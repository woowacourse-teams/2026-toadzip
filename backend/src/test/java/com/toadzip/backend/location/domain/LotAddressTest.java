package com.toadzip.backend.location.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class LotAddressTest {

    @Test
    void 번지_뒤에_덧붙은_말을_빼고_시도부터_번지까지_나눈다() {
        LotAddress lot = LotAddress.parse("전라남도 고흥군 도양읍 용정리 1164-1 일원").orElseThrow();

        assertThat(lot.written()).isEqualTo("전라남도 고흥군 도양읍 용정리 1164-1");
        assertThat(lot.dongAddress()).isEqualTo("전라남도 고흥군 도양읍 용정리");
        assertThat(lot.districts()).containsExactlyInAnyOrder("고흥군", "도양읍");
        assertThat(lot.dong()).isEqualTo("용정리");
        assertThat(lot.mountain()).isFalse();
        assertThat(lot.mainNumber()).isEqualTo(1164);
        assertThat(lot.subNumber()).isEqualTo(1);
    }

    @Test
    void 산_번지와_부번이_없는_번지를_읽는다() {
        LotAddress lot = LotAddress.parse("경기도 과천시 주암동 산 12").orElseThrow();

        assertThat(lot.mountain()).isTrue();
        assertThat(lot.mainNumber()).isEqualTo(12);
        assertThat(lot.subNumber()).isZero();
    }

    @ParameterizedTest
    @CsvSource({
            "전남광주통합특별시 광산구 우산동 1600 새집, true",
            "전남광주통합특별시 북구 우산동 1600, false",
            "전남광주통합특별시 고흥군 우산동 1600, false"
    })
    void 옛_광주광역시로_적은_지번은_통합특별시의_같은_자치구에서만_같은_동이다(String jibunAddress, boolean same) {
        assertThat(LotAddress.parse("광주광역시 광산구 우산동 1600").orElseThrow().isInSameDong(jibunAddress)).isEqualTo(same);
    }

    @ParameterizedTest
    @CsvSource({
            "경기도 광주시 역동 100 새집, true",
            "경기도 성남시 역동 28-3, false",
            "경기도 광주시 역동2가 28-3, false",
            "충청남도 광주시 역동 28-3, false"
    })
    void 적은_시군구와_동_이름이_모두_같은_건물만_같은_동에_있다(String jibunAddress, boolean same) {
        assertThat(LotAddress.parse("경기도 광주시 역동 28-3").orElseThrow().isInSameDong(jibunAddress)).isEqualTo(same);
    }

    @Test
    void 저장된_주소에서_찾을_동과_번지를_공백_없이_적는다() {
        assertThat(LotAddress.parse("경기도 광주시 역동 28-3").orElseThrow().dongAndNumber()).isEqualTo("역동28-3");
        assertThat(LotAddress.parse("경기도 과천시 주암동 산 12").orElseThrow().dongAndNumber()).isEqualTo("주암동산12");
    }

    @ParameterizedTest
    @ValueSource(strings = {"용정리 1164-1", "경기도 과천시 주암동", "경기도 과천시 주암동 3 블록", "경기도 과천시 주암동 757동",
            "서울특별시 중구 세종대로 110"})
    void 시도나_번지가_없거나_블록_표기면_지번으로_보지_않는다(String address) {
        assertThat(LotAddress.parse(address)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "경기도 광주시 역동 28-3, 경기 광주시 역동 28-3 새집, true",
            "경기도 역동 28-3, 경기도 광주시 역동 28-3, true",
            "경기도 광주시 역동 28-3, 경기도 성남시 역동 28-3, false",
            "경기도 광주시 역동 28-3, 경기도 광주시 역동 28-4, false",
            "경기도 광주시 역동 28-3, 경기도 광주시 역동 산28-3, false",
            "경기도 광주시 역동 28, 경기도 광주시 역동 28-3, false",
            "경기도 광주시 역동 28-3, 충청남도 광주시 역동 28-3, false"
    })
    void 적은_시군구와_동과_번지가_모두_같을_때만_같은_필지다(String written, String found, boolean same) {
        assertThat(LotAddress.parse(written).orElseThrow().sameLotAs(LotAddress.parse(found).orElseThrow()))
                .isEqualTo(same);
    }
}
