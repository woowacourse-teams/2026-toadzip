package com.toadzip.backend.announcement.domain;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.fixture.AnnouncementFixture;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class AnnouncementSupplyConfirmationTest {

    @Test
    void 새_공고는_공급표를_쓰기_전까지_확정하지_않는다() {
        assertThat(announcement("21026").isSupplyConfirmed()).isFalse();
        assertThat(announcement("ADMIN_ENTRY-ANNOUNCEMENT-a").isSupplyConfirmed()).isFalse();
    }

    @Test
    void 정본_확정은_공급표_쓰기만_하고_관리자_저장_표시는_확정하지_않는다() {
        Announcement schedule = announcement("21026");
        schedule.recordAdminScheduleChange(FIXED_NOW);
        assertThat(schedule.isSupplyConfirmed()).isFalse();
        assertThat(schedule.getAdminUpdatedAt()).isEqualTo(FIXED_NOW);

        Announcement review = announcement("21028");
        review.recordAdminDocumentReview(FIXED_NOW);
        assertThat(review.isSupplyConfirmed()).isFalse();
        assertThat(review.getAdminUpdatedAt()).isEqualTo(FIXED_NOW);

        // 공급정보 저장은 공급표 쓰기(SupplySheetStore.replace)가 확정한다. 저장 표시만으로는 확정하지 않는다.
        Announcement supply = announcement("21027");
        supply.recordAdminSupplyChange(FIXED_NOW);
        assertThat(supply.isSupplyConfirmed()).isFalse();
        assertThat(supply.getAdminUpdatedAt()).isEqualTo(FIXED_NOW);
    }

    @Test
    void 공급표_확정은_넘긴_시각을_남기고_처음_확정한_시각을_지킨다() {
        Announcement announcement = announcement("21026");

        announcement.confirmSupply(FIXED_NOW);
        announcement.confirmSupply(FIXED_NOW.plusSeconds(60));

        assertThat(announcement.isSupplyConfirmed()).isTrue();
        assertThat(announcement.getSupplyConfirmedAt()).isEqualTo(FIXED_NOW);
    }

    @Test
    void 출처는_LH_공고_ID_관리자_식별자_순서로_정하고_나머지는_과거_마이홈_공고다() {
        Announcement myHome = announcement("21026");
        assertThat(myHome.origin()).isEqualTo(AnnouncementOrigin.MYHOME_LEGACY);
        myHome.enrichFromLh("P1", null);
        assertThat(myHome.origin()).isEqualTo(AnnouncementOrigin.LH_SOURCE);

        Announcement admin = announcement("ADMIN_ENTRY-ANNOUNCEMENT-a");
        assertThat(admin.origin()).isEqualTo(AnnouncementOrigin.ADMIN_ENTRY);
        admin.enrichFromLh("P2", null);
        assertThat(admin.origin()).isEqualTo(AnnouncementOrigin.LH_SOURCE);
    }

    @Test
    void GH와_SH_원천으로_만든_공고는_기관_원천_출처다() {
        assertThat(announcement("GH:801").origin()).isEqualTo(AnnouncementOrigin.GH_SOURCE);
        assertThat(announcement("SH:309337").origin()).isEqualTo(AnnouncementOrigin.SH_SOURCE);
        assertThat(announcement("GHX801").origin()).isEqualTo(AnnouncementOrigin.MYHOME_LEGACY);
    }

    private Announcement announcement(String identifier) {
        return AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier(identifier)
                .name("공고")
                .postedDate(LocalDate.of(2026, 8, 1))
                .applicationPeriod(LocalDate.of(2026, 8, 10), LocalDate.of(2026, 8, 14))
                .winnerAnnouncementDate(LocalDate.of(2026, 9, 1))
                .originalUrl("https://example.com/announcements/1")
                .build();
    }
}
