package com.toadzip.backend.region.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.region.exception.InvalidRegionCodeException;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class RegionCodeTest {

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "1", "111", "1111", "111401", "11140101", "111401010", "11140101000", "1114A", " 11140"})
    void 시도_시군구_읍면동_자릿수의_숫자가_아니면_거절한다(String value) {
        assertThatThrownBy(() -> RegionCode.of(value)).isInstanceOf(InvalidRegionCodeException.class);
    }

    @Test
    void 읍면동은_법정동_코드_앞_8자리가_같은_주소를_포함한다() {
        RegionCode neighborhood = RegionCode.of("4159025300");

        assertThat(neighborhood.contains("4159025300", "41590")).isTrue();
        // 단지 주소가 읍면동 아래 리까지 적힌 코드여도 같은 읍면동이다.
        assertThat(neighborhood.contains("4159025321", "41590")).isTrue();
        assertThat(neighborhood.contains("4159025600", "41590")).isFalse();
    }

    @Test
    void 끝_두_자리가_00이_아닌_10자리_코드만_읍면동_아래_리_단위다() {
        assertThat(RegionCode.of("4159025321").isBelowNeighborhood()).isTrue();
        assertThat(RegionCode.of("4159025300").isBelowNeighborhood()).isFalse();
        assertThat(RegionCode.of("41590").isBelowNeighborhood()).isFalse();
    }

    @Test
    void 시군구는_시군구_코드가_같은_주소만_포함한다() {
        RegionCode district = RegionCode.of("41590");

        assertThat(district.contains("4159025300", "41590")).isTrue();
        // 법정동 코드가 시군구 코드로 시작해도 주소의 시군구 코드가 다르면 포함하지 않는다.
        assertThat(district.contains("4159025300", "41597")).isFalse();
    }

    @Test
    void 읍면동_코드가_있으면_앞_8자리로_없으면_코드_그대로_비교한다() {
        Set<RegionCode> neighborhoods = RegionCode.setOf(Set.of("4159025300", "4159025900"));
        Set<RegionCode> districts = RegionCode.setOf(Set.of("41590", "41597"));

        assertThat(RegionCode.neighborhoodPrefixes(neighborhoods)).contains(Set.of("41590253", "41590259"));
        assertThat(RegionCode.neighborhoodPrefixes(districts)).isEmpty();
        assertThat(RegionCode.values(districts)).containsExactlyInAnyOrder("41590", "41597");
    }
}
