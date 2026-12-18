package com.toadzip.backend.ingest.myhome.mapping.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.housing.domain.AgencyCode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class MyHomeAgencyNameTest {

    @ParameterizedTest
    @CsvSource({
            "LH, LH",
            "LH경기남부, LH",
            "' LH서울 ', LH",
            "한국토지주택공사, LH",
            "SH공사, SH",
            "' SH공사 ', SH",
            "서울주택도시공사, SH",
            "경기주택도시공사, GH",
            "' 경기주택도시공사 ', GH",
            "인천도시공사, ETC",
            "경남개발공사, ETC"
    })
    void 마이홈_공급기관명을_제품_공급기관으로_옮긴다(String name, AgencyCode expected) {
        assertThat(MyHomeAgencyName.agencyOf(name)).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " "})
    void 이름이_없으면_기타로_본다(String name) {
        assertThat(MyHomeAgencyName.agencyOf(name)).isEqualTo(AgencyCode.ETC);
    }
}
