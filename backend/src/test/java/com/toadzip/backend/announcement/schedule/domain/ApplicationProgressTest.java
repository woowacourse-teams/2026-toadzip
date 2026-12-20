package com.toadzip.backend.announcement.schedule.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class ApplicationProgressTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 8, 10);

    @Test
    void 조회_SQL이_상태를_내지_못하면_확정_마감일이_있어도_D_day가_없다() {
        assertEquals(new ApplicationProgress(null, null, null, LocalDate.of(2026, 8, 12)),
                ApplicationProgress.of(null, null, LocalDate.of(2026, 8, 12), LocalDate.of(2026, 8, 12), TODAY));
    }

    @Test
    void 상태를_알면_D_day를_센다() {
        assertEquals(new ApplicationProgress(ApplicationStatus.APPLYING, 2, LocalDate.of(2026, 8, 1),
                        LocalDate.of(2026, 8, 12)),
                ApplicationProgress.of(ApplicationStatus.APPLYING, LocalDate.of(2026, 8, 1),
                        LocalDate.of(2026, 8, 12), LocalDate.of(2026, 8, 12), TODAY));
    }
}
