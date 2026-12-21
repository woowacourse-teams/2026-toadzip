package com.toadzip.backend.ingest.lh.enrichment.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.ingest.lh.enrichment.service.LhHousingTypeHouseholdSourceMapper.LhHousingTypeHouseholdSource;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LhHousingTypeHouseholdMatcherTest {

    private final LhHousingTypeHouseholdMatcher matcher = new LhHousingTypeHouseholdMatcher();

    @Test
    void 전체_세대수_미확인_단지는_세대수_기반_자동매칭에서_제외한다() {
        HousingComplex unknown = complex("강릉송정", "NATIONAL_RENTAL", null);
        HousingComplex known = complex("강릉송정", "NATIONAL_RENTAL", 623);

        assertThat(matcher.findMatches(List.of(unknown, known), source("강릉송정", "국민임대", 623)))
                .containsExactly(known);
    }

    @Test
    void LH_이름이_마이홈_이름의_일부이면_매칭한다() {
        HousingComplex complex = complex("강릉송정주공아파트", "NATIONAL_RENTAL", 623);
        LhHousingTypeHouseholdSource source = source("강릉송정", "국민임대", 623);

        assertThat(matcher.findMatches(List.of(complex), source)).containsExactly(complex);
    }

    @Test
    void 출처별_장식어를_제외한_이름과_동일한_동호수이면_매칭한다() {
        HousingComplex complex = complex("샘터마을2단지", "NATIONAL_RENTAL", 504);
        LhHousingTypeHouseholdSource source = source("능곡샘터2", "국민임대", 504);

        assertThat(matcher.findMatches(List.of(complex), source)).containsExactly(complex);
    }

    @Test
    void 구조_조건이_하나여도_이름이_무관하면_매칭하지_않는다() {
        HousingComplex complex = complex("운암주공6단지아파트", "PUBLIC_RENTAL_50Y", 571);
        LhHousingTypeHouseholdSource source = source(
                "공공임대50년 수도권 테스트 단지", "공공임대", 571
        );

        assertThat(matcher.findMatches(List.of(complex), source)).isEmpty();
    }

    @Test
    void 단지_번호가_다르면_이름이_유사해도_매칭하지_않는다() {
        HousingComplex complex = complex("문산선유2단지", "NATIONAL_RENTAL", 504);
        LhHousingTypeHouseholdSource source = source("문산선유3단지", "국민임대", 504);

        assertThat(matcher.findMatches(List.of(complex), source)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"능곡샘터02, 샘터2단지", "강릉송정동부, 강릉송정서부"})
    void 포함_관계가_아닌_유사_이름도_숫자_정규화와_공통_문자열로_매칭한다(
            String sourceName, String complexName
    ) {
        HousingComplex complex = complex(complexName, "NATIONAL_RENTAL", 504);

        assertThat(matcher.findMatches(List.of(complex), source(sourceName, "국민임대", 504)))
                .containsExactly(complex);
    }

    @Test
    void 부분_일치_후보가_여러_개이면_이름_유사도가_가장_높은_후보만_선택한다() {
        HousingComplex expected = complex("강릉송정주공아파트", "NATIONAL_RENTAL", 623);
        HousingComplex other = complex("강릉송정타운아파트", "NATIONAL_RENTAL", 623);
        LhHousingTypeHouseholdSource source = source("강릉송정주공", "국민임대", 623);

        assertThat(matcher.findMatches(List.of(other, expected), source)).containsExactly(expected);
    }

    @Test
    void 공공임대_원천은_분양전환과_50년_공공임대_단지를_원래_순서로_검색한다() {
        HousingComplex saleConversion = complex("강릉송정", "PUBLIC_RENTAL", 623);
        HousingComplex fiftyYear = complex("강릉송정", "PUBLIC_RENTAL_50Y", 623);
        HousingComplex otherCount = complex("강릉송정", "PUBLIC_RENTAL_50Y", 624);
        LhHousingTypeHouseholdSource source = source("강릉송정", "공공임대", 623);

        assertThat(matcher.findMatches(
                matcher.index(List.of(fiftyYear, otherCount, saleConversion)), source
        )).containsExactly(fiftyYear, saleConversion);
    }

    @Test
    void 기간을_밝힌_공공임대_원천은_분양전환과_50년_공공임대를_서로_찾지_않는다() {
        HousingComplex saleConversion = complex("강릉송정", "PUBLIC_RENTAL", 623);
        HousingComplex fiftyYear = complex("강릉송정", "PUBLIC_RENTAL_50Y", 623);
        var index = matcher.index(List.of(saleConversion, fiftyYear));

        assertThat(matcher.findMatches(index, source("강릉송정", "10년임대", 623))).containsExactly(saleConversion);
        assertThat(matcher.findMatches(index, source("강릉송정", "50년임대", 623))).containsExactly(fiftyYear);
    }

    private LhHousingTypeHouseholdSource source(
            String name,
            String supplyType,
            int householdCount
    ) {
        return new LhHousingTypeHouseholdSource(
                "강원특별자치도 강릉시",
                supplyType,
                name,
                householdCount,
                List.of()
        );
    }

    private HousingComplex complex(String name, String supplyType, Integer householdCount) {
        Address address = Address.create(
                "강원특별자치도 강릉시 테스트로 1",
                "4215010100100010000",
                "4215010100",
                "42",
                "42150",
                new BigDecimal("37.751853"),
                new BigDecimal("128.876057")
        );
        return HousingComplex.create(
                name,
                name + ":" + supplyType,
                RentalType.fromStoredValue(supplyType),
                address,
                householdCount,
                AgencyCode.LH,
                null,
                "DISTRICT",
                "APARTMENT",
                "CORRIDOR",
                true,
                100, null, null
        );
    }
}
