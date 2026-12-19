package com.toadzip.backend.announcement.schedule.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.Optional;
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

    @ParameterizedTest
    @CsvSource({
            "BEFORE_APPLICATION, true",
            "APPLYING, true",
            "CONDITIONAL, true",
            "CLOSED, false",
            "CANCELLED, false",
            "UNKNOWN, false",
            "applying, false"
    })
    void 끝나지_않은_알려진_상태_이름만_열린_상태로_본다(String name, boolean open) {
        assertEquals(open, ApplicationStatus.isOpen(name));
    }

    @Test
    void 상태가_없으면_열린_것으로_보지_않는다() {
        assertFalse(ApplicationStatus.isOpen(null));
        assertEquals(Optional.empty(), ApplicationStatus.find(null));
    }
}
