package com.toadzip.backend.announcement.supply.domain;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.toadzip.backend.announcement.complex.domain.AnnouncementComplex;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.announcement.domain.ReceptionPlace;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import com.toadzip.backend.housing.domain.RentalType;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SupplyValidationTest {

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void 공급행의_단지명_신청형_이름_PNU는_비어_있을_수_없다(int blankFieldIndex) {
        String[] fields = validSupplyRowStringFields();
        fields[blankFieldIndex] = " ";

        assertThrows(
                IllegalArgumentException.class,
                () -> createSupplyRow(
                        createAnnouncement(),
                        fields,
                        1,
                        YearMonth.of(2027, 3),
                        SupplyCategory.NEW_SUPPLY
                )
        );
    }

    @Test
    void 공급행의_공고와_공급구분은_필수다() {
        Announcement announcement = createAnnouncement();
        String[] fields = validSupplyRowStringFields();
        YearMonth expectedMoveInMonth = YearMonth.of(2027, 3);

        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> createSupplyRow(null, fields, 1, expectedMoveInMonth, SupplyCategory.NEW_SUPPLY)
                ),
                () -> assertThrows(
                        AdminDataInvalidException.class,
                        () -> createSupplyRow(announcement, fields, 1, expectedMoveInMonth, null)
                )
        );
    }

    @Test
    void 공급행의_표시순서는_음수일_수_없다() {
        assertThrows(
                IllegalArgumentException.class,
                () -> createSupplyRow(createAnnouncement(), validSupplyRowStringFields(), -1, YearMonth.of(2027, 3),
                        SupplyCategory.NEW_SUPPLY)
        );
    }

    private SupplyRow createSupplyRow(
            Announcement announcement,
            String[] fields,
            int displayOrder,
            YearMonth expectedMoveInMonth,
            SupplyCategory supplyCategory
    ) {
        Announcement owner = announcement;
        if (owner == null) {
            owner = createAnnouncement();
        }
        AnnouncementComplex complex = AnnouncementComplex.declare(owner, "원천 단지명", null, null);
        var values = new SupplySheetDraft.HousingTypeRow("row", null, null, null, null, fields[0], fields[1], null,
                null, expectedMoveInMonth, fields[2], supplyCategory, displayOrder);
        return SupplyRow.createFromSheet(announcement, values, complex, null, null);
    }

    private Announcement createAnnouncement() {
        return AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier("ADMIN_ENTRY-source-announcement-id")
                .name("행복주택 모집공고")
                .supplyType(RentalType.HAPPY_HOUSING)
                .postedDate(LocalDate.of(2026, 8, 1))
                .applicationPeriod(LocalDate.of(2026, 8, 10), LocalDate.of(2026, 8, 14))
                .winnerAnnouncementDate(LocalDate.of(2026, 9, 1))
                .originalUrl("https://example.com/announcements/1")
                .receptionPlaces(List.of(ReceptionPlace.create("LH 청약센터", "인터넷", null, "1600-1004",
                        "https://apply.lh.or.kr")))
                .build();
    }

    private String[] validSupplyRowStringFields() {
        return new String[]{
                "원천 단지명",
                "36A",
                "1114010100100010000"
        };
    }

}
