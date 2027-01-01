package com.toadzip.backend.ingest.kapt.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.ingest.kapt.domain.KaptComplexLinker.Complex;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 주소와 세대수는 두꺼비집 단지와 K-apt 단지의 실제 값이다. */
class KaptComplexLinkerTest {

    @Test
    void 한_주소에_유형별로_나뉜_단지는_세대수의_합으로_K_apt_단지_하나에_잇는다() {
        Complex national = complex(1, "하남미사 A13BL", "경기도 하남시 아리수로 530", 1152);
        Complex permanent = complex(2, "하남미사 A13BL", "경기도 하남시 아리수로 530", 1590);

        assertThat(link(List.of(national, permanent), kapt("K1", "미사강변13단지", "경기도 하남시 아리수로 530", 2742)))
                .isEqualTo(Map.of(1L, "K1", 2L, "K1"));
    }

    @Test
    void 일부_동만_임대인_단지도_주소가_같으면_잇는다() {
        assertThat(link(List.of(complex(1, "인천청라 휴먼시아", "인천광역시 서해구 청라커낼로 232", 1255)),
                kapt("K1", "청라LH", "인천광역시 서구 청라커낼로 232", 1767))).containsEntry(1L, "K1");
    }

    @Test
    void 세대수가_K_apt_단지보다_많으면_주소가_같아도_다른_단지로_본다() {
        assertThat(link(List.of(complex(1, "가 단지", "경기도 하남시 아리수로 530", 900)),
                kapt("K1", "나 단지", "경기도 하남시 아리수로 530", 300))).isEmpty();
    }

    @Test
    void 도로명과_건물번호가_같아도_시가_다르면_잇지_않는다() {
        assertThat(link(List.of(complex(1, "중앙 단지", "경기도 안산시 단원구 중앙대로 10", 500)),
                kapt("K1", "중앙 단지", "경기도 수원시 팔달구 중앙대로 10", 500))).isEmpty();
    }

    @Test
    void 주소가_같은_K_apt_단지가_여럿이면_세대수가_같은_곳에_잇고_가릴_수_없으면_잇지_않는다() {
        KaptComplex first = kapt("K1", "1단지", "충청북도 충주시 주공길 6", 630);
        KaptComplex second = kapt("K2", "2단지", "충청북도 충주시 주공길 6", 191);

        assertThat(link(List.of(complex(1, "연수주공", "충청북도 충주시 주공길 6", 191)), first, second))
                .containsEntry(1L, "K2");
        assertThat(link(List.of(complex(1, "연수주공", "충청북도 충주시 주공길 6", 400)), first, second)).isEmpty();
    }

    @Test
    void 쉼표로_이은_주소와_괄호가_붙은_주소도_읽는다() {
        KaptComplex kapt = kapt("K1", "가정마을", "경기도 평택시 고덕갈평3로 48(고덕동), 고덕갈평3로 50", 383);
        KaptComplex described = kapt("K2", "나 단지", "경기도 평택시 고덕갈평3로 50 (고덕동)", 383);

        assertThat(link(List.of(complex(1, "가정마을", "경기도 평택시 고덕갈평3로 48", 383)), kapt)).containsEntry(1L, "K1");
        assertThat(link(List.of(complex(1, "나 단지", "경기도 평택시 고덕갈평3로 50", 383)), described))
                .containsEntry(1L, "K2");
    }

    @Test
    void 건물번호가_다르면_세대수가_같고_길이나_이름도_같은_곳이_하나뿐일_때만_잇는다() {
        Complex complex = complex(1, "용암마을13단지", "경기도 의정부시 용민로 429-39", 996);

        assertThat(link(List.of(complex), kapt("K1", "LH 용암마을 13단지", "경기도 의정부시 용민로 429-93", 996),
                kapt("K2", "다른 단지", "경기도 의정부시 용민로 100", 700))).containsEntry(1L, "K1");
        assertThat(link(List.of(complex), kapt("K1", "가", "경기도 의정부시 용민로 1", 996),
                kapt("K2", "나", "경기도 의정부시 용민로 2", 996))).isEmpty();
        assertThat(link(List.of(complex), kapt("K1", "가", "경기도 의정부시 다른로 1", 996))).isEmpty();
    }

    @Test
    void 길과_세대수가_같아도_읍_면이_다르면_다른_단지로_본다() {
        assertThat(link(List.of(complex(1, "홍천북방 고령자복지", "강원특별자치도 홍천군 북방면 홍천로 211", 128)),
                kapt("K1", "태림아파트", "강원특별자치도 홍천군 홍천읍 홍천로 462", 128))).isEmpty();
        // 한쪽이 읍·면을 빼고 적었으면 다르다고 하지 않는다.
        assertThat(link(List.of(complex(1, "홍천북방 고령자복지", "강원특별자치도 홍천군 홍천로 211", 128)),
                kapt("K1", "북방 단지", "강원특별자치도 홍천군 북방면 홍천로 213", 128))).containsEntry(1L, "K1");
        // 면이 읍으로 바뀐 곳은 같은 곳이다.
        assertThat(link(List.of(complex(1, "대구국가산단", "대구광역시 달성군 구지면 과학마을로 70", 500)),
                kapt("K1", "과학마을", "대구광역시 달성군 구지읍 과학마을로 72", 500))).containsEntry(1L, "K1");
    }

    @Test
    void 주소_없이_같은_K_apt_단지를_고른_단지가_여럿이면_어느_쪽인지_몰라_잇지_않는다() {
        Complex first = complex(1, "가 단지", "경기도 의정부시 용민로 10", 996);
        Complex second = complex(2, "나 단지", "경기도 의정부시 용민로 20", 995);
        KaptComplex kapt = kapt("K1", "다 단지", "경기도 의정부시 용민로 30", 996);

        assertThat(link(List.of(first), kapt)).containsEntry(1L, "K1");
        assertThat(link(List.of(first, second), kapt)).isEmpty();
    }

    @Test
    void 작은_단지는_세대수가_우연히_같을_수_있어_주소_없이는_잇지_않는다() {
        assertThat(link(List.of(complex(1, "작은 단지", "경기도 의정부시 용민로 10", 60)),
                kapt("K1", "작은 단지", "경기도 의정부시 용민로 12", 60))).isEmpty();
    }

    @Test
    void 기본정보를_받지_않은_K_apt_단지에는_잇지_않는다() {
        KaptComplex listed = KaptComplex.listed(new KaptListing("K1", "가 단지", "4145010900"), Instant.EPOCH);

        assertThat(link(List.of(complex(1, "가 단지", "경기도 하남시 아리수로 530", 100)), listed)).isEmpty();
    }

    private static Map<Long, String> link(List<Complex> complexes, KaptComplex... kaptComplexes) {
        return KaptComplexLinker.link(complexes, List.of(kaptComplexes));
    }

    private static Complex complex(long id, String name, String roadAddress, int householdCount) {
        return new Complex(id, name, "00000", roadAddress, householdCount);
    }

    private static KaptComplex kapt(String code, String name, String roadAddress, int householdCount) {
        KaptComplex complex = KaptComplex.listed(new KaptListing(code, name, "0000000000"), Instant.EPOCH);
        complex.describe(new KaptBasicInfo(roadAddress, householdCount, new BigDecimal("1000")), Instant.EPOCH);
        return complex;
    }
}
