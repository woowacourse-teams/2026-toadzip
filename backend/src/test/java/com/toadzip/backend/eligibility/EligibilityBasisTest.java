package com.toadzip.backend.eligibility;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.eligibility.domain.EligibilityAvailability;
import com.toadzip.backend.eligibility.domain.EligibilityBasis;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class EligibilityBasisTest {
    @ParameterizedTest
    @ValueSource(strings = {"APPLYING", "BEFORE_APPLICATION", "CONDITIONAL"})
    void 판정할_수_있는_공고가_접수_전이거나_접수_중이면_판정_대상이다(String applicationStatus) {
        assertThat(basis(21L, EligibilityAvailability.AVAILABLE, applicationStatus).active()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"CLOSED", "CANCELLED", "UNKNOWN"})
    void 판정할_수_있는_공고라도_접수가_끝났거나_상태를_모르면_판정_대상이_아니다(String applicationStatus) {
        assertThat(basis(21L, EligibilityAvailability.AVAILABLE, applicationStatus).active()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = EligibilityAvailability.class, mode = EnumSource.Mode.EXCLUDE, names = "AVAILABLE")
    void 판정할_수_없는_공고는_접수_중이어도_판정_대상이_아니다(EligibilityAvailability availability) {
        EligibilityBasis basis = basis(21L, availability, "APPLYING");

        assertThat(basis.available()).isFalse();
        assertThat(basis.active()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({
        "AVAILABLE, 12:21:AVAILABLE:APPLYING:eligibility-2",
        "NOT_STRUCTURED, 12:21:NOT_STRUCTURED:APPLYING:eligibility-2",
        "NOT_PUBLISHED, 12:21:NOT_PUBLISHED:APPLYING:eligibility-2",
        "CANCELLED, 12:21:CANCELLED:APPLYING:eligibility-2"
    })
    void 공고_기준_키는_최신_공고_ID와_공개본_ID와_availability_이름과_접수_상태와_판정기_버전을_콜론으로_잇는다(
            EligibilityAvailability availability, String expected) {
        assertThat(basis(21L, availability, "APPLYING").noticeKey()).isEqualTo(expected);
    }

    @Test
    void 공개본이_없으면_공고_기준_키의_공개본_자리에_글자_null이_들어간다() {
        assertThat(basis(null, EligibilityAvailability.NOT_STRUCTURED, "APPLYING").noticeKey())
                .isEqualTo("12:null:NOT_STRUCTURED:APPLYING:eligibility-2");
    }

    private EligibilityBasis basis(Long ruleSetId, EligibilityAvailability availability, String applicationStatus) {
        return new EligibilityBasis(7, 11, 12, 3, 5, ruleSetId, availability, applicationStatus, "eligibility-2");
    }
}
