package com.toadzip.backend.eligibility.repository;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Adjustment;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.AdjustmentKind;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Requirement;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.RequirementKind;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

class ExtractedEligibilityReaderTest {
    private final ExtractedEligibilityReader reader = new ExtractedEligibilityReader(JsonMapper.builder().build());
    private final Logger logger = (Logger) LoggerFactory.getLogger(ExtractedEligibilityReader.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @BeforeEach
    void attach() {
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void detach() {
        logger.detachAppender(logs);
    }

    @Test
    void 계약에_없는_요건_종류는_UNKNOWN으로_읽고_셀_수_있게_기록한다() {
        List<Requirement> requirements = requirements("""
                {"kind": "AGE", "scope": "APPLICANT", "minimum": 19, "maximum": 39, "asWritten": "만 19세 이상 39세 이하"},
                {"kind": "PET_OWNER", "asWritten": "반려동물을 기르는 자"},
                {"asWritten": "입주 전까지 주택청약종합저축 가입"}""");

        assertThat(requirements).extracting(Requirement::kind)
                .containsExactly(RequirementKind.AGE, RequirementKind.UNKNOWN, RequirementKind.OTHER);
        // 종류가 없는 요건은 지금까지처럼 기타라서 기록하지 않는다.
        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage())
                    .contains("PET_OWNER", "eligibility.common.requirements[1]");
        });
    }

    @Test
    void 계약에_없는_가산_종류는_UNKNOWN으로_읽고_셀_수_있게_기록한다() {
        List<Requirement> requirements = requirements("""
                {"kind": "ASSETS", "scope": "HOUSEHOLD", "maximumKrw": 337000000, "asWritten": "총자산 3억 3,700만원 이하",
                 "adjustments": [{"kind": "CHILDBIRTH", "asWritten": "출산자녀 1인 10% 가산"},
                                 {"kind": "VETERAN", "asWritten": "국가유공자 10% 가산"}]}""");

        assertThat(requirements.getFirst().adjustments()).extracting(Adjustment::kind)
                .containsExactly(AdjustmentKind.CHILDBIRTH, AdjustmentKind.UNKNOWN);
        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains("VETERAN", "eligibility.common.requirements[0]");
        });
    }

    @Test
    void 기록하는_종류_이름은_제어_문자를_지우고_길이를_줄인다() {
        requirements("{\"kind\": \"A\\nforged line " + "x".repeat(200) + "\", \"asWritten\": \"원문\"}");

        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getFormattedMessage()).doesNotContain("\n").contains("A forged line");
            assertThat(event.getFormattedMessage().length()).isLessThan(200);
        });
    }

    private List<Requirement> requirements(String items) {
        return reader.read("{\"data\": {\"eligibility\": {\"common\": {\"requirements\": [" + items + "]}}}}")
                .common().requirements();
    }
}
