package com.toadzip.backend.announcement.schedule.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ApplicationStatusTest {

    @ParameterizedTest
    @CsvSource({
            "CLOSED, true",
            "CANCELLED, true",
            "BEFORE_APPLICATION, false",
            "APPLYING, false",
            "CONDITIONAL, false",
            "closed, false",
            "UNKNOWN, false"
    })
    void 접수가_끝났거나_취소된_상태_이름만_끝난_상태로_본다(String name, boolean finished) {
        assertEquals(finished, ApplicationStatus.isFinished(name));
    }

    @Test
    void 상태가_없으면_끝나지_않은_것으로_본다() {
        assertFalse(ApplicationStatus.isFinished(null));
    }
}
