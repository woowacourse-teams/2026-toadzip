package com.toadzip.backend.correction.apply.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AnnouncedComplexNameTest {
    private static final String GANGNAM = "서울특별시 강남구 학동로 607";

    @ParameterizedTest
    @CsvSource({"위례포레샤인 13단지, 위례포레샤인13단지", "고척리본타운, 고척리본타운(고척동 156)",
            "청담르엘 (강남구 청담동), 청담르엘(청담삼익 주택재건축정비사업)", "프레비스타 (수유동 486-682), 프레비스타(수유동 486-682)",
            "세곡 아파트, 세곡", "상림마을 6-1단지, 상림마을6-1단지"})
    void 띄어쓰기와_기호와_괄호_안_설명만_다르면_같은_단지일_수_있다(String announced, String registered) {
        assertThat(new AnnouncedComplexName(announced).mayMean(registered, GANGNAM)).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"위례포레샤인13단지, 위례포레샤인18단지", "상림마을 6-1단지, 상림마을61단지", "은뜰마을 1-3단지, 은뜰마을13단지", "마곡지구 9단지 - 마곡엠밸리 9단지, 마곡지구", "(강남구 청담동), 청담르엘"})
    void 이름의_다른_부분이_남으면_같은_단지로_보지_않는다(String announced, String registered) {
        assertThat(new AnnouncedComplexName(announced).mayMean(registered, GANGNAM)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"마곡지구 9단지 - 마곡엠밸리 9단지, 마곡엠밸리9단지", "세곡2지구4단지 ·강남한양수자인, 강남한양수자인",
            "장월1 · 장월 에스에이치빌 1단지, 장월에스에이치빌1단지", "세곡2지구4단지 ㆍ강남한양수자인, 강남한양수자인",
            "세곡2지구3단지 ·레미안포레, 세곡2지구3단지(래미안포레)", "천왕2지구 2단지 - 천왕연지타운 2단지, 천왕2지구2단지(임대)"})
    void 앞에_붙은_지구_이름과_뒤쪽_이름_중_하나만_같아도_같은_단지일_수_있다(String announced, String registered) {
        assertThat(new AnnouncedComplexName(announced).mayMean(registered, GANGNAM)).isTrue();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"천왕2지구 - 천왕연지타운1,2단지|천왕연지타운12단지", "강일2지구 ·고덕리엔파크 1~3단지|고덕리엔파크13단지",
            "신내3지구 ·신내우디안1단지 ·신내데시앙포레|신내데시앙포레",
            "천왕연지타운1·2단지|천왕연지타운12단지", "천왕연지타운1ㆍ2단지|천왕연지타운12단지", "은뜰마을 1 / 2단지|은뜰마을12단지"})
    void 여러_단지를_묶어_적은_이름은_어느_단지로도_보지_않는다(String announced, String registered) {
        assertThat(new AnnouncedComplexName(announced).mayMean(registered, GANGNAM)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"프레비스타 (수유동 486-682), 프레비스타(수유동 500-1)", "청담르엘 (서초구 잠원동), 청담르엘"})
    void 괄호_안의_지번이나_자치구가_어긋나면_이름이_같아도_다른_단지다(String announced, String registered) {
        assertThat(new AnnouncedComplexName(announced).mayMean(registered, GANGNAM)).isFalse();
    }
}
