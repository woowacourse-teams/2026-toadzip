package com.toadzip.backend.housing.maintenance.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.YearMonth;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MaintenanceFeeTest {

    /** K-apt가 공개한 건천휴먼시아의 2026년 10월분. */
    private static final MaintenanceFee GEONCHEON = fee(40_863_900, "18209.93");

    @Test
    void 공용관리비는_단지_전체_금액을_전용면적만큼_나눠_100원_단위로_어림한다() {
        assertThat(GEONCHEON.commonFeeOf(new BigDecimal("39.72"))).isEqualTo(89_100);
        assertThat(GEONCHEON.commonFeeOf(new BigDecimal("46.90"))).isEqualTo(105_200);
    }

    @ParameterizedTest
    @CsvSource({"499999, false", "500000, true", "10000000, true", "10000001, false", "0, false"})
    void 전용면적_1제곱미터에_500원에서_1만원_사이일_때만_믿을_만한_금액이다(long commonTotal, boolean plausible) {
        assertThat(fee(commonTotal, "1000").isPlausible()).isEqualTo(plausible);
    }

    @Test
    void 나눌_면적이_없으면_만들_수_없다() {
        assertThatThrownBy(() -> fee(1, "0")).isInstanceOf(IllegalArgumentException.class);
    }

    private static MaintenanceFee fee(long commonTotal, String area) {
        return new MaintenanceFee(YearMonth.of(2026, 10), commonTotal, new BigDecimal(area), "A78090101");
    }
}
