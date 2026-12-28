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
    private static final MaintenanceFee GEONCHEON = fee(40_863_900,
            new UsageFees(8_804_560, 4_367_980, 0, 240_000), "18209.93", 443);

    @Test
    void 공용관리비는_단지_전체_금액을_전용면적만큼_나눠_100원_단위로_어림한다() {
        assertThat(GEONCHEON.commonFeeOf(new BigDecimal("39.72"))).isEqualTo(89_100);
        assertThat(GEONCHEON.commonFeeOf(new BigDecimal("46.90"))).isEqualTo(105_200);
    }

    @Test
    void 개별사용료는_세대_평균이고_따로_부과되지_않은_난방은_비어_있다() {
        assertThat(GEONCHEON.averageUsage()).contains(new AverageUsageFee(30_300, 19_900L, 9_900L, null));
    }

    @Test
    void 돌려준_금액이_더_큰_항목은_비우고_나머지는_그대로_더한다() {
        MaintenanceFee refunded = fee(10_000_000, new UsageFees(2_000_000, -500_000, 0, 0), "5000", 100);

        assertThat(refunded.averageUsage()).contains(new AverageUsageFee(15_000, 20_000L, null, null));
    }

    @Test
    void 개별사용료를_공개하지_않았거나_한_세대의_금액으로_볼_수_없으면_비어_있다() {
        assertThat(fee(10_000_000, new UsageFees(0, 0, 0, 0), "5000", 100).averageUsage()).isEmpty();
        assertThat(fee(10_000_000, new UsageFees(200_000_000, 0, 0, 0), "5000", 100).averageUsage()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"499999, false", "500000, true", "10000000, true", "10000001, false", "0, false"})
    void 전용면적_1제곱미터에_500원에서_1만원_사이일_때만_믿을_만한_금액이다(long commonTotal, boolean plausible) {
        assertThat(fee(commonTotal, new UsageFees(0, 0, 0, 0), "1000", 20).isPlausible()).isEqualTo(plausible);
    }

    @Test
    void 나눌_면적이나_세대수가_없으면_만들_수_없다() {
        UsageFees none = new UsageFees(0, 0, 0, 0);

        assertThatThrownBy(() -> fee(1, none, "0", 100)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fee(1, none, "100", 0)).isInstanceOf(IllegalArgumentException.class);
    }

    private static MaintenanceFee fee(long commonTotal, UsageFees usage, String area, int households) {
        return new MaintenanceFee(YearMonth.of(2026, 10), commonTotal, usage, new BigDecimal(area), households,
                "A78090101");
    }
}
