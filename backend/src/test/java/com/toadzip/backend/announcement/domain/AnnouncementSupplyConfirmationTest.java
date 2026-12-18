package com.toadzip.backend.announcement.domain;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.announcement.fixture.AnnouncementFixture;
import com.toadzip.backend.housing.domain.AgencyCode;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class AnnouncementSupplyConfirmationTest {

    @Test
    void 새_공고는_공급표를_쓰기_전까지_확정하지_않는다() {
        assertThat(announcement("LH:21026").isSupplyConfirmed()).isFalse();
        assertThat(announcement("ADMIN_ENTRY-ANNOUNCEMENT-a").isSupplyConfirmed()).isFalse();
    }

    @Test
    void 정본_확정은_공급표_쓰기만_하고_관리자_저장_표시는_확정하지_않는다() {
        Announcement schedule = announcement("LH:21026");
        schedule.recordAdminScheduleChange(FIXED_NOW);
        assertThat(schedule.isSupplyConfirmed()).isFalse();
        assertThat(schedule.getAdminUpdatedAt()).isEqualTo(FIXED_NOW);

        Announcement review = announcement("LH:21028");
        review.recordAdminDocumentReview(FIXED_NOW);
        assertThat(review.isSupplyConfirmed()).isFalse();
        assertThat(review.getAdminUpdatedAt()).isEqualTo(FIXED_NOW);

        // 공급정보 저장은 공급표 쓰기(SupplySheetStore.replace)가 확정한다. 저장 표시만으로는 확정하지 않는다.
        Announcement supply = announcement("LH:21027");
        supply.recordAdminSupplyChange(FIXED_NOW);
        assertThat(supply.isSupplyConfirmed()).isFalse();
        assertThat(supply.getAdminUpdatedAt()).isEqualTo(FIXED_NOW);
    }

    @Test
    void 공급표_확정은_넘긴_시각을_남기고_처음_확정한_시각을_지킨다() {
        Announcement announcement = announcement("LH:21026");

        announcement.confirmSupply(FIXED_NOW);
        announcement.confirmSupply(FIXED_NOW.plusSeconds(60));

        assertThat(announcement.isSupplyConfirmed()).isTrue();
        assertThat(announcement.getSupplyConfirmedAt()).isEqualTo(FIXED_NOW);
    }

    @Test
    void 출처는_공고가_따르는_원천_키의_종류다() {
        assertThat(announcement("LH:2026000123").origin()).isEqualTo(AnnouncementOrigin.LH_SOURCE);
        assertThat(announcement("GH:801").origin()).isEqualTo(AnnouncementOrigin.GH_SOURCE);
        assertThat(announcement("SH:309337").origin()).isEqualTo(AnnouncementOrigin.SH_SOURCE);
        assertThat(announcement("ADMIN_ENTRY-ANNOUNCEMENT-a").origin()).isEqualTo(AnnouncementOrigin.ADMIN_ENTRY);
    }

    @Test
    void 공식_근거로_LH_공고를_따르게_되면_처음_만든_원천과_관계없이_LH_원천_공고다() {
        Announcement admin = announcement("ADMIN_ENTRY-ANNOUNCEMENT-a");
        admin.confirmSourceRevision(announcement("LH:P1"), SourceKey.lh("P1"), SourceKey.lh("P2"),
                "https://apply.lh.or.kr/notice", "정정");
        assertThat(admin.origin()).isEqualTo(AnnouncementOrigin.LH_SOURCE);
    }

    @Test
    void 알려진_원천_키가_아닌_식별자로는_공고를_만들_수_없다() {
        assertThatThrownBy(() -> announcement("21026")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> announcement("GHX801")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Announcement.createUnconfirmed("21026", "공고", AgencyCode.SH, LocalDate.of(2026, 8, 1),
                "https://example.com/announcements/1")).isInstanceOf(IllegalArgumentException.class);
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
