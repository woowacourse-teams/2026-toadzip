package com.toadzip.backend.correction.publication.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class NewComplexNameTest {

    @Test
    void 이름_뒤에_덧붙인_위치만_뺀다() {
        assertThat(NewComplexName.from("오티에르 포레 (성동구 성수동)").value()).isEqualTo("오티에르 포레");
        assertThat(NewComplexName.from("제천서부(영구임대)").value()).isEqualTo("제천서부(영구임대)");
    }

    @ParameterizedTest
    @ValueSource(strings = {"제천서부", "고흥도양 행복주택", "안양냉천 2단지", "다산진건데시앙", "과천주암 C2블록", "래미안 1차"})
    void 고유한_이름이_있으면_등록할_수_있다(String name) {
        assertThat(NewComplexName.from(name).problem()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"A-1블록", "행복주택 2단지", "국민임대아파트", "101", "C2블록 (통합공공임대)", "행복주택 1차",
            "10년 공공임대주택", "분양전환 공공임대", "101동"})
    void 어느_단지에나_붙는_말과_번호뿐이면_등록할_수_없다(String name) {
        assertThat(NewComplexName.from(name).problem()).contains("이름만으로 어느 단지인지 알 수 없어");
    }

    @ParameterizedTest
    @ValueSource(strings = {"이펜하우스 1,2단지", "천왕연지타운1·2단지"})
    void 여러_단지를_묶은_이름이면_등록할_수_없다(String name) {
        assertThat(NewComplexName.from(name).problem()).contains("여러 단지를 묶은 이름이라");
    }
}
