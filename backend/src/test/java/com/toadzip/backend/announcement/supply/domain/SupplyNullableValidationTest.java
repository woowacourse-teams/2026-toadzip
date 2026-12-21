package com.toadzip.backend.announcement.supply.domain;

import static com.toadzip.backend.announcement.domain.AnnouncementFixture.announcement;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.domain.ReceptionPlace;
import com.toadzip.backend.announcement.domain.RecruitmentType;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class SupplyNullableValidationTest {

    @Test
    void 미확인_공급값은_null로_보존한다() {
        SupplyRow supplyRow = SupplyRowSeed.create(
                createAnnouncement(),
                null,
                null,
                1,
                "원문 단지",
                "36A",
                "1114010100100010000",
                null,
                SupplyCategory.NEW_SUPPLY);
        LeaseTerms.Amounts amounts = new LeaseTerms.Amounts(null, null, null);

        assertAll(
                () -> assertNull(supplyRow.getExpectedMoveInMonth()),
                () -> assertNull(amounts.rentalDeposit()),
                () -> assertNull(amounts.monthlyRent()),
                () -> assertNull(amounts.convertedDeposit())
        );
    }

    @Test
    void 선택_금액은_Long_범위의_음이_아닌_정수여야_한다() {
        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new LeaseTerms.Amounts(new BigDecimal("1.5"), null, null)
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new LeaseTerms.Amounts(null, new BigDecimal("9223372036854775808"), null)
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new LeaseTerms.Amounts(null, null, new BigDecimal("-1"))
                )
        );
    }

    @Test
    void 선택_문자열은_존재하면_비어_있을_수_없다() {
        assertThrows(
                IllegalArgumentException.class,
                () -> SupplyRowSeed.create(
                        createAnnouncement(), null, null, 1, "원문 단지", "36A",
                        " ", null, SupplyCategory.NEW_SUPPLY)
        );
    }

    @Test
    void 경쟁률은_null_또는_음이_아닌_값만_허용한다() {
        assertAll(
                () -> assertDoesNotThrow(() -> createAnnouncement(null, null)),
                () -> assertDoesNotThrow(() -> createAnnouncement(new BigDecimal("1.2500"), new BigDecimal("2.5000"))),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> createAnnouncement(new BigDecimal("-0.0001"), null)
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> createAnnouncement(null, new BigDecimal("-0.0001"))
                )
        );
    }

    private Announcement createAnnouncement() {
        return createAnnouncement(null, null);
    }

    private Announcement createAnnouncement(BigDecimal actualCompetitionRate, BigDecimal predictedCompetitionRate) {
        return announcement()
                .sourceAnnouncementIdentifier("ADMIN_ENTRY-source-announcement-id")
                .name("행복주택 모집공고")
                .status(AnnouncementPublicationType.fromStoredValue("원공고"))
                .supplyType(RentalType.fromStoredValue("행복주택"))
                .recruitmentType(RecruitmentType.fromStoredValue("신규모집"))
                .provider(AgencyCode.fromStoredValue("LH"))
                .postedDate(LocalDate.of(2026, 8, 1))
                .applicationPeriod(LocalDate.of(2026, 8, 10), LocalDate.of(2026, 8, 14))
                .winnerAnnouncementDate(LocalDate.of(2026, 9, 1))
                .originalUrl("https://example.com/announcements/1")
                .actualCompetitionRate(actualCompetitionRate)
                .predictedCompetitionRate(predictedCompetitionRate)
                .receptionPlaces(List.of(
                        ReceptionPlace.create("LH 청약센터", "인터넷", null, "1600-1004", "https://apply.lh.or.kr")))
                .build();
    }
}
