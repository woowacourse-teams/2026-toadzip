package com.toadzip.backend.announcement.result.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PurchasedRentalProgramTest {

    @ParameterizedTest
    @CsvSource({
            "[서울지역본부] 26년 3차 청년 매입임대주택 예비입주자 모집공고, YOUTH",
            "2026년 3차 대구경북지역 신혼ㆍ신생아Ⅰ매입임대 입주자 모집공고, NEWLYWED",
            "[대전충남] 2026년 9월 신혼·신생아 I 매입임대주택 예비입주자 모집 공고, NEWLYWED",
            "[인천]26년 7차 신혼·신생아Ⅱ(전세형) 예비입주자 모집공고(인천·부천), NEWLYWED_JEONSE",
            "[대전충남] 2026년 9월 신혼·신생아  II (전세형) 매입임대주택 예비입주자 모집 공고, NEWLYWED_JEONSE",
            "[경남지역본부]26년 4차 비분양전환형 든든전세주택 입주자 모집 공고, SECURE_JEONSE",
            "[대구경북] 대구동구 공공전세주택 입주자 모집공고, SECURE_JEONSE",
    })
    void 공고_이름에서_결과를_공개하는_유형을_읽는다(String name, PurchasedRentalProgram program) {
        assertThat(PurchasedRentalProgram.fromAnnouncementName(name)).contains(program);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "[강원지역본부] 26년 2차 일반 매입임대주택 입주자 모집 공고",
            "2026년 3차 대구경북(구미)지역 기숙사형 청년주택 입주자 모집공고",
            "[인천지역본부] 26년 2차 고령자 매입임대주택 예비입주자 모집",
            "경남 의령군 화정면 다자녀 매입임대주택 예비입주자 모집공고",
            "양주회천 A-15블록 국민임대주택 예비입주자 모집공고",
            "[경기북부] 분양전환형 든든전세주택 입주자 모집공고(기존임차인)",
    })
    void 결과를_공개하지_않는_유형은_비워_둔다(String name) {
        assertThat(PurchasedRentalProgram.fromAnnouncementName(name)).isEmpty();
    }
}
