package com.toadzip.backend.ingest.kapt.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.ingest.kapt.domain.KaptBasicInfo;
import com.toadzip.backend.ingest.kapt.domain.KaptInitialComplex;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class KaptInitialDataTest {

    /** 금액은 2026년 12월에 API로 받은 같은 단지의 값이다. */
    @Test
    void 배포에_넣은_자료는_모든_줄을_읽고_API로_받은_값과_같다() {
        List<KaptInitialComplex> complexes = new KaptInitialData(new KaptProperties("", 0, 0, Duration.ZERO,
                new ClassPathResource("kapt/initial-20270101.tsv"))).read();

        assertThat(complexes).hasSizeGreaterThan(21_000).allSatisfy(complex -> {
            assertThat(complex.info().householdCount()).isPositive();
            assertThat(complex.info().exclusiveAreaTotal()).isPositive();
        });
        assertThat(complexes).extracting(KaptInitialComplex::kaptCode).doesNotHaveDuplicates();
        assertThat(complexes).contains(new KaptInitialComplex("A78090101",
                new KaptBasicInfo("경상북도 경주시 건천읍 대곡용명길 27", 443, new BigDecimal("18209.93")),
                Map.of(YearMonth.of(2026, 10), 40_863_900L, YearMonth.of(2026, 11), 40_671_460L)));
    }
}
