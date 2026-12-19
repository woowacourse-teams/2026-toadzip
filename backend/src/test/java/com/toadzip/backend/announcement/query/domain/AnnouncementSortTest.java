package com.toadzip.backend.announcement.query.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AnnouncementSortTest {

    @ParameterizedTest
    @CsvSource({
            "LATEST, v3, v1",
            "LATEST_ASC, v3-asc, v1-asc",
            "DEADLINE, v2, v2",
            "DEADLINE_DESC, v2-desc, v2-desc",
            "CLOSED_RECENT, v4-closed, v1-closed"
    })
    void 정렬마다_이미_발급한_커서와_같은_버전을_쓴다(AnnouncementSort sort, String cursorVersion,
            String legacyCursorVersion) {
        assertEquals(cursorVersion, sort.cursorVersion());
        assertEquals(legacyCursorVersion, sort.legacyCursorVersion());
    }
}
