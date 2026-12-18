package com.toadzip.backend.eligibility.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.eligibility.domain.ExtractedEligibility;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Adjustment;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.AdjustmentKind;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Requirement;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.RequirementKind;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.UnknownKind;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ExtractedEligibilityReaderTest {
    private final ExtractedEligibilityReader reader = new ExtractedEligibilityReader(JsonMapper.builder().build());

    @Test
    void 계약에_없는_요건_종류는_UNKNOWN으로_읽고_원래_표기와_자리를_남긴다() {
        ExtractedEligibility eligibility = read("""
                {"kind": "AGE", "scope": "APPLICANT", "minimum": 19, "maximum": 39, "asWritten": "만 19세 이상 39세 이하"},
                {"kind": "PET_OWNER", "asWritten": "반려동물을 기르는 자"},
                {"asWritten": "입주 전까지 주택청약종합저축 가입"},
                {"kind": "ANY_OF", "asWritten": "다음 중 하나", "options": [
                    {"kind": "JOB_SEEKER", "asWritten": "취업준비생"},
                    {"kind": "FREELANCER", "asWritten": "프리랜서"}]}""");

        assertThat(eligibility.common().requirements()).extracting(Requirement::kind).containsExactly(
                RequirementKind.AGE, RequirementKind.UNKNOWN, RequirementKind.OTHER, RequirementKind.ANY_OF);
        // 종류가 없는 요건은 지금까지처럼 기타라서 남기지 않는다.
        assertThat(eligibility.unknownKinds()).containsExactly(
                new UnknownKind("PET_OWNER", "eligibility.common.requirements[1]"),
                new UnknownKind("FREELANCER", "eligibility.common.requirements[3].options[1]"));
    }

    @Test
    void 계약에_없는_가산_종류는_UNKNOWN으로_읽고_원래_표기와_자리를_남긴다() {
        ExtractedEligibility eligibility = read("""
                {"kind": "ASSETS", "scope": "HOUSEHOLD", "maximumKrw": 337000000, "asWritten": "총자산 3억 3,700만원 이하",
                 "adjustments": [{"kind": "CHILDBIRTH", "asWritten": "출산자녀 1인 10% 가산"},
                                 {"kind": "VETERAN", "asWritten": "국가유공자 10% 가산"}]}""");

        assertThat(eligibility.common().requirements().getFirst().adjustments()).extracting(Adjustment::kind)
                .containsExactly(AdjustmentKind.CHILDBIRTH, AdjustmentKind.UNKNOWN);
        assertThat(eligibility.unknownKinds()).containsExactly(
                new UnknownKind("VETERAN", "eligibility.common.requirements[0].adjustments[1]"));
    }

    @Test
    void 계약에_있는_종류만_있으면_남기는_것이_없다() {
        assertThat(read("{\"kind\": \"NO_CAR\", \"scope\": \"HOUSEHOLD\", \"asWritten\": \"자동차 미보유\"}").unknownKinds())
                .isEmpty();
    }

    private ExtractedEligibility read(String items) {
        return reader.read("{\"data\": {\"eligibility\": {\"common\": {\"requirements\": [" + items + "]}}}}");
    }
}
