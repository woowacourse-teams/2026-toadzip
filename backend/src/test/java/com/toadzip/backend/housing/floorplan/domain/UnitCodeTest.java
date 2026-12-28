package com.toadzip.backend.housing.floorplan.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class UnitCodeTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "46A | 46a",
            "059.9100A | 59a",
            "36.5400 | 36",
            "36㎡ | 36",
            "36형(신혼부부) | 36",
            "16형 대학생 청년 | 16",
            "55A 신혼부부(주거약자) | 55a",
            "26A형 [산업단지근로자, 청년, 대학생] | 26a",
            "26(대학생,청년 | 26",
            "26-1형(주거약자용) | 26-1",
            "44A-1(고령자-주거약자) | 44a-1",
            "29Ab(주거약자) | 29ab",
            "21영구 | 21",
            "59B1S | 59b1s",
            "26A2B | 26a2b",
            "36A·한부모가족 | 36a",
    })
    void 이름_앞의_면적_숫자와_형_글자를_읽는다(String name, String code) {
        assertThat(codes(name)).containsExactly(code);
    }

    @Test
    void 한_장에_여러_형을_적은_이름은_형마다_읽는다() {
        assertThat(codes("46A,B,C형")).containsExactlyInAnyOrder("46a", "46b", "46c");
        assertThat(codes("36A/B(고령자)")).containsExactlyInAnyOrder("36a", "36b");
        assertThat(codes("29A/A1")).containsExactlyInAnyOrder("29a", "29a1");
        assertThat(codes("46A·B 신혼부부·한부모가족")).containsExactlyInAnyOrder("46a", "46b");
        assertThat(codes("55C・55CL")).containsExactlyInAnyOrder("55c", "55cl");
        assertThat(codes("36AㆍA1")).containsExactlyInAnyOrder("36a", "36a1");
        assertThat(codes("21A/21C형(대학생,청년,산단근로자)")).containsExactlyInAnyOrder("21a", "21c");
    }

    @Test
    void 붙여_적어_나누지_못한_이름은_앞의_형으로_보지_않는다() {
        assertThat(codes("26A26C(청년)")).doesNotContain("26a");
    }

    @ParameterizedTest
    @ValueSource(strings = {"청년", "22평", "B", "A-1(주거약자)", "(주거약자)", " "})
    void 제곱미터_숫자로_시작하지_않는_이름은_읽지_않는다(String name) {
        assertThat(codes(name)).isEmpty();
    }

    private Set<String> codes(String name) {
        return UnitCode.read(name).stream().map(code -> code.area() + code.suffix()).collect(Collectors.toSet());
    }
}
