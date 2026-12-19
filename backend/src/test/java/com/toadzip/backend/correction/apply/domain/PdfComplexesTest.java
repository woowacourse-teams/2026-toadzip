package com.toadzip.backend.correction.apply.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.correction.apply.domain.PdfComplexes.Overview;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PdfComplexesTest {

    private static Overview overview(String name, String address) {
        return new Overview(name, address, null);
    }

    private static Optional<String> pairedName(PdfComplexes pdf, String sheetName) {
        return pdf.complexes().stream().filter(complex -> complex.sheetName().equals(sheetName)).findFirst()
                .orElseThrow().overview().map(Overview::name);
    }

    @Test
    void 이름이_같은_개요와_짝짓고_공급표_단지명_순서와_중복_없음을_지킨다() {
        var pdf = PdfComplexes.read(List.of(overview("가람", "서울 중구 세종대로 1"), overview("나래", "서울 중구 세종대로 3")),
                List.of(" 나래 ", "가람", "나래"));

        assertThat(pdf.complexes()).extracting(PdfComplexes.Complex::sheetName).containsExactly("나래", "가람");
        assertThat(pairedName(pdf, "나래")).contains("나래");
        assertThat(pairedName(pdf, "가람")).contains("가람");
        assertThat(pdf.missingFromSheet()).isEmpty();
    }

    @Test
    void 공급표_단지명이_비었고_개요가_하나뿐이면_그_개요와_짝짓는다() {
        var pdf = PdfComplexes.read(List.of(overview("경주건천 휴먼시아", "경북 경주시 건천읍 1")), List.of(""));

        assertThat(pairedName(pdf, "")).contains("경주건천 휴먼시아");
        assertThat(pdf.complexes().getFirst().announcedName()).isEqualTo("경주건천 휴먼시아");
    }

    @Test
    void 공급표_단지명이_비었어도_개요가_여럿이면_짝짓지_않는다() {
        var pdf = PdfComplexes.read(List.of(overview("가", "서울 중구 세종대로 1"), overview("나", "서울 중구 세종대로 3")),
                List.of(""));

        assertThat(pairedName(pdf, "")).isEmpty();
        assertThat(pdf.missingFromSheet()).containsExactly("가", "나");
    }

    @Test
    void 정규화한_이름이_서로_포함하고_짝이_하나뿐이면_짝짓는다() {
        var pdf = PdfComplexes.read(List.of(overview("경주건천 휴먼시아", "경북 경주시 건천읍 1")), List.of("경주 건천"));

        assertThat(pairedName(pdf, "경주 건천")).contains("경주건천 휴먼시아");
    }

    @Test
    void 공급표_단지명만_되풀이한_주소_없는_개요보다_주소가_있는_개요와_짝짓는다() {
        // 워커는 공급표 단지명과 단지 개요의 이름이 다르면 둘을 따로 낸다(공고 256).
        var pdf = PdfComplexes.read(List.of(overview("경주건천", null), overview("영천망정5", null),
                        overview("경주건천 휴먼시아", "경북 경주시 건천읍 대곡용명길 27"), overview("영천망정 5단지", "경북 영천시 망정로 80")),
                List.of("경주건천", "영천망정5"));

        assertThat(pairedName(pdf, "경주건천")).contains("경주건천 휴먼시아");
        assertThat(pairedName(pdf, "영천망정5")).contains("영천망정 5단지");
        assertThat(pdf.missingFromSheet()).isEmpty();
    }

    @Test
    void 주소가_있는_개요가_없으면_이름이_같은_주소_없는_개요와_짝짓는다() {
        var pdf = PdfComplexes.read(List.of(new Overview("가람", null, 120)), List.of("가람"));

        assertThat(pdf.complexes().getFirst().overview()).contains(new Overview("가람", null, 120));
    }

    @Test
    void 포함_관계가_둘_이상이면_짝짓지_않는다() {
        var manyOverviews = PdfComplexes.read(
                List.of(overview("행복 1단지", "서울 중구 세종대로 1"), overview("행복 2단지", "서울 중구 세종대로 3")), List.of("행복"));
        var manyNames = PdfComplexes.read(List.of(overview("행복", "서울 중구 세종대로 1")),
                List.of("행복 1단지", "행복 2단지"));

        assertThat(pairedName(manyOverviews, "행복")).isEmpty();
        assertThat(manyOverviews.missingFromSheet()).containsExactly("행복 1단지", "행복 2단지");
        assertThat(pairedName(manyNames, "행복 1단지")).isEmpty();
        assertThat(pairedName(manyNames, "행복 2단지")).isEmpty();
    }

    @Test
    void 이미_이름이_같아_짝이_정해진_개요는_포함_관계로_다시_쓰지_않는다() {
        var pdf = PdfComplexes.read(List.of(overview("행복", "서울 중구 세종대로 1")), List.of("행복", "행복 1단지"));

        assertThat(pairedName(pdf, "행복")).contains("행복");
        assertThat(pairedName(pdf, "행복 1단지")).isEmpty();
    }

    @Test
    void 주소가_있는_개요가_공급표에_없으면_빠진_단지로_내고_주소_없는_개요는_내지_않는다() {
        var pdf = PdfComplexes.read(List.of(overview("가람", "서울 중구 세종대로 1"), overview("빠진 단지", "서울 중구 세종대로 5"),
                overview("주소 없는 단지", null), overview("공백 주소", "  ")), List.of("가람"));

        assertThat(pdf.missingFromSheet()).containsExactly("빠진 단지");
    }

    @Test
    void 이름이_빈_개요는_빈_공급표_단지명과도_짝짓지_않고_빠진_단지로도_내지_않는다() {
        var pdf = PdfComplexes.read(List.of(overview(" ", "서울 중구 세종대로 7"), overview("가람", "서울 중구 세종대로 1")),
                List.of("", "가람"));

        assertThat(pairedName(pdf, "")).isEmpty();
        assertThat(pairedName(pdf, "가람")).contains("가람");
        assertThat(pdf.missingFromSheet()).isEmpty();
    }
}
