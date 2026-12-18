package com.toadzip.backend.announcement.domain;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.announcement.domain.RecruitmentType;
import com.toadzip.backend.announcement.fixture.AnnouncementFixture;
import com.toadzip.backend.housing.domain.RentalType;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class AnnouncementSourceUpdateTest {

    @Test
    void LH_원천에서_바뀐_공고_정보를_갱신하고_같은_값이면_갱신하지_않으며_접수처는_그대로_둔다() {
        ReceptionPlace place = receptionPlace();
        Announcement announcement = announcement("기존 공고명", List.of(place));
        LhAnnouncementValues changed = changedValues();

        assertThat(announcement.updateFromLh(changed)).isTrue();

        assertThat(announcement.getName()).isEqualTo("변경 공고명");
        assertThat(announcement.getRecruitmentType()).isEqualTo(RecruitmentType.WAITLIST);
        assertThat(announcement.getPostedDate()).isEqualTo(LocalDate.of(2026, 8, 2));
        assertThat(announcement.getApplicationEndDate()).isEqualTo(LocalDate.of(2026, 8, 15));
        assertThat(announcement.getOriginalUrl()).isEqualTo("https://example.com/announcements/changed");
        assertThat(announcement.getReceptionPlaces()).containsExactly(place);
        assertThat(announcement.updateFromLh(changed)).isFalse();
        assertThat(announcement.isSourceReviewRequired()).isFalse();
    }

    @Test
    void 정본을_확정한_공고는_LH_원천_값이_달라도_덮지_않고_원천_확인을_켠다() {
        Announcement announcement = announcement("기존 공고명");
        announcement.confirmSupply(FIXED_NOW);

        assertThat(announcement.updateFromLh(changedValues())).isFalse();

        assertThat(announcement.getName()).isEqualTo("기존 공고명");
        assertThat(announcement.getApplicationEndDate()).isEqualTo(LocalDate.of(2026, 8, 14));
        assertThat(announcement.isSourceReviewRequired()).isTrue();
    }

    @Test
    void LH_보강은_LH_공고_ID와_정정_사유만_채우고_접수처는_그대로_둔다() {
        ReceptionPlace online = receptionPlace();
        ReceptionPlace visit = ReceptionPlace.create("견본주택", ReceptionMethod.VISIT, "서울시 1", null, null);
        Announcement announcement = announcement("기존 공고명", List.of(online, visit));

        assertThat(announcement.enrichFromLh("PAN-1", "접수 기간 정정")).isTrue();

        assertThat(announcement.getLhPanId()).isEqualTo("PAN-1");
        assertThat(announcement.getCorrectionCancellationReason()).isEqualTo("접수 기간 정정");
        assertThat(announcement.getReceptionPlaces()).containsExactly(online, visit);
        // 같은 값으로 다시 보강하면 바꾸지 않고, LH가 사유를 주지 않으면 있던 사유를 둔다.
        assertThat(announcement.enrichFromLh("PAN-1", "접수 기간 정정")).isFalse();
        assertThat(announcement.enrichFromLh("PAN-1", null)).isFalse();
        assertThat(announcement.getCorrectionCancellationReason()).isEqualTo("접수 기간 정정");
    }

    @Test
    void 정본만_확정한_공고의_정정_사유는_관리자가_고칠_수_없으므로_원천_확인_없이_원천을_따른다() {
        Announcement announcement = announcement("기존 공고명");
        announcement.confirmSupply(FIXED_NOW);

        assertThat(announcement.enrichFromLh("PAN-1", null)).isFalse();
        assertThat(announcement.isSourceReviewRequired()).isFalse();

        assertThat(announcement.enrichFromLh("PAN-1", "접수 기간 정정")).isTrue();
        assertThat(announcement.getCorrectionCancellationReason()).isEqualTo("접수 기간 정정");
        assertThat(announcement.isSourceReviewRequired()).isFalse();
    }

    @Test
    void 자동_공개가_공고문으로_값을_정한_뒤에는_같은_원천과의_차이로_원천_확인을_남기지_않고_원천이_바뀌면_켠다() {
        Announcement announcement = announcement("기존 공고명");
        announcement.observeSourceValues(List.of("접수 8월 10일"));
        announcement.acknowledgeSourceAsOfNotice();
        announcement.confirmSupply(FIXED_NOW);

        // 정제는 기관 값이 저장값과 다르면 원천 확인을 켠 뒤 마지막에 원천 지문을 남긴다.
        assertThat(announcement.updateFromLh(changedValues())).isFalse();
        assertThat(announcement.isSourceReviewRequired()).isTrue();
        announcement.observeSourceValues(List.of("접수 8월 10일"));

        assertThat(announcement.isSourceReviewRequired()).isFalse();

        announcement.updateFromLh(changedValues());
        announcement.observeSourceValues(List.of("접수 8월 12일"));

        assertThat(announcement.isSourceReviewRequired()).isTrue();
    }

    @Test
    void 관리자가_확인한_원천과_같은_원천이면_정제가_켠_원천_확인을_다시_끄고_원천이_바뀌면_다시_켠다() {
        Announcement announcement = announcement("기존 공고명");
        announcement.confirmSupply(FIXED_NOW);
        announcement.requireSourceReview();
        announcement.observeSourceValues(List.of("접수 8월 10일"));

        announcement.acknowledgeSourceReview(FIXED_NOW);
        announcement.requireSourceReview();
        announcement.observeSourceValues(List.of("접수 8월 10일"));

        assertThat(announcement.isSourceReviewRequired()).isFalse();

        announcement.requireSourceReview();
        announcement.observeSourceValues(List.of("접수 8월 12일"));

        assertThat(announcement.isSourceReviewRequired()).isTrue();
    }

    @Test
    void 확인할_원천_변경이_없으면_원천_확인_완료를_거절한다() {
        Announcement announcement = announcement("기존 공고명");

        assertThatThrownBy(() -> announcement.acknowledgeSourceReview(FIXED_NOW)).isInstanceOf(IllegalStateException.class);
    }

    private static LhAnnouncementValues changedValues() {
        return new LhAnnouncementValues("변경 공고명", RentalType.NATIONAL_RENTAL, RecruitmentType.WAITLIST,
                LocalDate.of(2026, 8, 2), LocalDate.of(2026, 8, 11), LocalDate.of(2026, 8, 15),
                LocalDate.of(2026, 9, 2), "https://example.com/announcements/changed");
    }

    private Announcement announcement(String name) {
        return announcement(name, List.of(receptionPlace()));
    }

    private Announcement announcement(String name, List<ReceptionPlace> places) {
        return AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier("ADMIN_ENTRY-source-announcement-id")
                .name(name)
                .postedDate(LocalDate.of(2026, 8, 1))
                .applicationPeriod(LocalDate.of(2026, 8, 10), LocalDate.of(2026, 8, 14))
                .winnerAnnouncementDate(LocalDate.of(2026, 9, 1))
                .originalUrl("https://example.com/announcements/1")
                .receptionPlaces(places)
                .build();
    }

    private ReceptionPlace receptionPlace() {
        return ReceptionPlace.create(
                "LH 청약센터",
                ReceptionMethod.ONLINE,
                null,
                "1600-1004",
                "https://example.com/apply"
        );
    }
}
