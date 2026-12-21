package com.toadzip.backend.announcement.schedule.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ApplicationStatusTest {

    @ParameterizedTest
    @CsvSource({
            "CLOSED, true",
            "CANCELLED, true",
            "BEFORE_APPLICATION, false",
            "APPLYING, false",
            "CONDITIONAL, false"
    })
    void 접수가_끝났거나_취소된_상태만_끝난_상태로_본다(ApplicationStatus status, boolean finished) {
        assertEquals(finished, status.isFinished());
    }

    @Test
    void 조회_행의_상태_이름을_상태로_읽는다() {
        assertEquals(Optional.of(ApplicationStatus.CONDITIONAL), ApplicationStatus.find("CONDITIONAL"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"UNKNOWN", "closed", "applying"})
    void 모르는_상태_이름은_비어_있다(String name) {
        assertEquals(Optional.empty(), ApplicationStatus.find(name));
    }

    @Test
    void 상태_이름이_없으면_비어_있다() {
        assertEquals(Optional.empty(), ApplicationStatus.find(null));
    }
}
