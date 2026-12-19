package com.toadzip.backend.announcement.query.domain;

import static org.junit.jupiter.api.Assertions.assertAll;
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

    // 저장소의 정렬 순서와 서비스의 옛 커서 경로가 이 표를 따른다. 새 정렬을 더하면 이 표에 한 줄을 더한다.
    @ParameterizedTest
    @CsvSource({
            "LATEST,        true,  true,  true,  false, false",
            "LATEST_ASC,    true,  true,  true,  true,  false",
            "DEADLINE,      false, false, true,  false, false",
            "DEADLINE_DESC, false, false, false, true,  false",
            "CLOSED_RECENT, false, false, false, false, true"
    })
    void 정렬마다_옛_커서_수용과_정렬_기준과_방향이_정해져_있다(AnnouncementSort sort, boolean acceptsLegacyCursor,
            boolean publicationFirst, boolean deadlineAscending, boolean publicationAscending,
            boolean lastSchedule) {
        assertAll(
                () -> assertEquals(acceptsLegacyCursor, sort.acceptsLegacyCursor()),
                () -> assertEquals(publicationFirst, sort.ordersByPublicationFirst()),
                () -> assertEquals(deadlineAscending, sort.deadlineAscending()),
                () -> assertEquals(publicationAscending, sort.publicationAscending()),
                () -> assertEquals(lastSchedule, sort.ordersByLastSchedule()));
    }
}
