package com.toadzip.backend.housing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.housing.dto.response.AgencyResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class HousingComplexCodeMapperTest {

    private final HousingComplexCodeMapper mapper = new HousingComplexCodeMapper();

    @ParameterizedTest
    @CsvSource({
            "HAPPY_HOUSING, HAPPY_HOUSING",
            "행복주택, HAPPY_HOUSING",
            "NATIONAL_RENTAL, NATIONAL_RENTAL",
            "국민임대, NATIONAL_RENTAL",
            "PERMANENT_RENTAL, PERMANENT_RENTAL",
            "영구임대, PERMANENT_RENTAL",
            "PUBLIC_RENTAL, PUBLIC_RENTAL",
            "공공임대, PUBLIC_RENTAL",
            "PUBLIC_RENTAL_5Y, PUBLIC_RENTAL",
            "5년임대, PUBLIC_RENTAL",
            "PUBLIC_RENTAL_10Y, PUBLIC_RENTAL",
            "10년임대, PUBLIC_RENTAL",
            "PUBLIC_RENTAL_50Y, PUBLIC_RENTAL_50Y",
            "50년공공임대, PUBLIC_RENTAL_50Y",
            "LONG_TERM_JEONSE, LONG_TERM_JEONSE",
            "장기전세, LONG_TERM_JEONSE",
            "INTEGRATED_PUBLIC_RENTAL, INTEGRATED_PUBLIC_RENTAL",
            "통합공공임대, INTEGRATED_PUBLIC_RENTAL",
            "REDEVELOPMENT_RENTAL, REDEVELOPMENT_RENTAL",
            "재개발임대, REDEVELOPMENT_RENTAL",
            "ETC, ETC",
            "기타, ETC"
    })
    void 공급유형_저장값을_응답_코드로_바꾼다(String storedValue, String expectedCode) {
        assertThat(mapper.toRentalType(storedValue)).isEqualTo(expectedCode);
    }

    @ParameterizedTest
    @CsvSource({
            "LH, LH, 한국토지주택공사",
            "한국토지주택공사, LH, 한국토지주택공사",
            "SH, SH, 서울주택도시공사",
            "서울주택도시공사, SH, 서울주택도시공사",
            "GH, GH, 경기주택도시공사",
            "경기주택도시공사, GH, 경기주택도시공사",
            "ETC, ETC, 기타",
            "기타, ETC, 기타"
    })
    void 공급기관_저장값을_코드와_이름으로_바꾼다(String storedValue, String expectedCode, String expectedName) {
        assertThat(mapper.toAgency(storedValue)).isEqualTo(new AgencyResponse(expectedCode, expectedName));
    }

    @ParameterizedTest
    @CsvSource({
            "INDIVIDUAL, INDIVIDUAL",
            "개별난방, INDIVIDUAL",
            "CENTRAL, CENTRAL",
            "중앙난방, CENTRAL",
            "DISTRICT, DISTRICT",
            "지역난방, DISTRICT",
            "ETC, ETC",
            "기타, ETC"
    })
    void 난방유형_저장값을_응답_코드로_바꾼다(String storedValue, String expectedCode) {
        assertThat(mapper.toHeatingType(storedValue)).isEqualTo(expectedCode);
    }

    @ParameterizedTest
    @CsvSource({
            "APARTMENT, APARTMENT",
            "아파트, APARTMENT",
            "OFFICETEL, OFFICETEL",
            "오피스텔, OFFICETEL",
            "ETC, ETC",
            "기타, ETC"
    })
    void 건물유형_저장값을_응답_코드로_바꾼다(String storedValue, String expectedCode) {
        assertThat(mapper.toBuildingType(storedValue)).isEqualTo(expectedCode);
    }

    @ParameterizedTest
    @CsvSource({
            "STAIR, STAIR",
            "계단식, STAIR",
            "CORRIDOR, CORRIDOR",
            "복도식, CORRIDOR",
            "MIXED, MIXED",
            "혼합식, MIXED",
            "UNKNOWN, UNKNOWN",
            "미상, UNKNOWN"
    })
    void 복도유형_저장값을_응답_코드로_바꾼다(String storedValue, String expectedCode) {
        assertThat(mapper.toCorridorType(storedValue)).isEqualTo(expectedCode);
    }

    @ParameterizedTest
    @CsvSource({
            "ORIGINAL, ORIGINAL",
            "원공고, ORIGINAL",
            "CORRECTION, CORRECTION",
            "정정공고, CORRECTION"
    })
    void 공고구분_저장값을_응답_코드로_바꾼다(String storedValue, String expectedCode) {
        assertThat(mapper.toPublicationType(storedValue)).isEqualTo(expectedCode);
    }

    @ParameterizedTest
    @CsvSource({"CANCELLATION", "취소공고"})
    void 취소공고_저장값은_공고구분으로_바꾸지_못한다(String storedValue) {
        assertThatThrownBy(() -> mapper.toPublicationType(storedValue))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("지원하지 않는 공고구분 저장값이다.");
    }

    @Test
    void 비어_있는_공급유형과_난방_건물_복도유형은_비워_둔다() {
        assertThat(mapper.toRentalType(null)).isNull();
        assertThat(mapper.toHeatingType(null)).isNull();
        assertThat(mapper.toBuildingType(null)).isNull();
        assertThat(mapper.toCorridorType(null)).isNull();
    }

    @Test
    void 모르는_저장값은_다른_코드로_대신하지_않고_서버_상태_오류로_알린다() {
        assertThatThrownBy(() -> mapper.toRentalType("매입임대"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("지원하지 않는 공급유형 저장값이다.");
        assertThatThrownBy(() -> mapper.toAgency("인천도시공사"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("지원하지 않는 공급기관 저장값이다.");
        assertThatThrownBy(() -> mapper.toAgency(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("지원하지 않는 공급기관 저장값이다.");
        assertThatThrownBy(() -> mapper.toHeatingType("심야전기"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("지원하지 않는 난방유형 저장값이다.");
        assertThatThrownBy(() -> mapper.toBuildingType("연립주택"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("지원하지 않는 건물유형 저장값이다.");
        assertThatThrownBy(() -> mapper.toCorridorType("타워형"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("지원하지 않는 복도유형 저장값이다.");
        assertThatThrownBy(() -> mapper.toPublicationType("연기공고"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("지원하지 않는 공고구분 저장값이다.");
    }
}
