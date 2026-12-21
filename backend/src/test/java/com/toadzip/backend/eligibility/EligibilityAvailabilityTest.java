package com.toadzip.backend.eligibility;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.eligibility.domain.EligibilityAvailability;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class EligibilityAvailabilityTest {
    @ParameterizedTest(name = "공개 {0}, 취소 {1}, 신청자격 내용 {2} → {3}")
    @CsvSource({
        "true, false, true, AVAILABLE",
        "true, false, false, NOT_STRUCTURED",
        "true, true, true, CANCELLED",
        "true, true, false, CANCELLED",
        "false, false, true, NOT_PUBLISHED",
        "false, false, false, NOT_PUBLISHED",
        "false, true, true, NOT_PUBLISHED",
        "false, true, false, NOT_PUBLISHED"
    })
    void 공개_여부를_가장_먼저_보고_그다음_취소_그다음_신청자격_내용을_본다(
            boolean published, boolean cancelled, boolean structured, EligibilityAvailability expected) {
        assertThat(EligibilityAvailability.of(published, cancelled, structured)).isEqualTo(expected);
    }
}
