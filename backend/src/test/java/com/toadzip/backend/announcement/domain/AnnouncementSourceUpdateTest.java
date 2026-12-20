package com.toadzip.backend.announcement.domain;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class AnnouncementSourceUpdateTest {

    @Test
    void 미확정_공고는_원천에서_바뀐_공고_정보를_따르고_같은_값이면_갱신하지_않으며_접수처는_그대로_둔다() {
        Announcement announcement = unconfirmed();
        List<ReceptionPlace> places = announcement.getReceptionPlaces();
        AgencyAnnouncementSnapshot changed = changedSnapshot();

        assertThat(announcement.observeSource(changed, false)).isTrue();

        assertThat(announcement.getName()).isEqualTo("변경 공고명");
        assertThat(announcement.getRecruitmentType()).isEqualTo(RecruitmentType.WAITLIST);
        assertThat(announcement.getPostedDate()).isEqualTo(LocalDate.of(2026, 8, 2));
        assertThat(announcement.getApplicationEndDate()).isEqualTo(LocalDate.of(2026, 8, 15));
        assertThat(announcement.getOriginalUrl()).isEqualTo("https://example.com/announcements/changed");
        assertThat(announcement.getReceptionPlaces()).isEqualTo(places);
        assertThat(announcement.observeSource(changed, false)).isFalse();
        assertThat(announcement.isSourceReviewRequired()).isFalse();
    }

    @Test
    void 정본을_확정한_공고는_원천_값이_달라도_덮지_않고_원천_확인을_켠다() {
        Announcement announcement = announcement("기존 공고명");
        announcement.confirmSupply(FIXED_NOW);

        assertThat(announcement.observeSource(changedSnapshot(), false)).isFalse();

        assertThat(announcement.getName()).isEqualTo("기존 공고명");
        assertThat(announcement.getApplicationEndDate()).isEqualTo(LocalDate.of(2026, 8, 14));
        assertThat(announcement.isSourceReviewRequired()).isTrue();
    }

    @Test
    void 원천_정정_사유를_따르고_원천이_사유를_주지_않으면_있던_사유를_두며_접수처는_그대로_둔다() {
        ReceptionPlace online = receptionPlace();
        ReceptionPlace visit = ReceptionPlace.create("견본주택", ReceptionMethod.VISIT, "서울시 1", null, null);
        Announcement announcement = announcement("기존 공고명", List.of(online, visit));

        announcement.observeSource(reasonOnly("접수 기간 정정"), false);

        assertThat(announcement.getCorrectionCancellationReason()).isEqualTo("접수 기간 정정");
        assertThat(announcement.getReceptionPlaces()).containsExactly(online, visit);
        announcement.observeSource(reasonOnly(null), false);
        assertThat(announcement.getCorrectionCancellationReason()).isEqualTo("접수 기간 정정");
    }

    @Test
    void LH_원천으로_만든_공고는_미확정이고_LH_공고_ID를_남긴다() {
        Announcement announcement = Announcement.createFromSource(SourceKey.of(AgencyCode.LH, "PAN-1"), AgencyCode.LH,
                changedSnapshot());

        assertThat(announcement.getLifecycle()).isEqualTo(AnnouncementLifecycle.UNCONFIRMED);
        assertThat(announcement.isPublished()).isFalse();
        assertThat(announcement.followedSource()).isEqualTo(SourceKey.of(AgencyCode.LH, "PAN-1"));
        assertThat(announcement.origin()).isEqualTo("LH_SOURCE");
        assertThat(announcement.getName()).isEqualTo("변경 공고명");
        assertThat(announcement.getWinnerAnnouncementDate()).isEqualTo(LocalDate.of(2026, 9, 2));
    }

    @Test
    void 정본만_확정한_공고의_정정_사유는_관리자가_고칠_수_없으므로_원천_확인_없이_원천을_따른다() {
        Announcement announcement = announcement("기존 공고명");
        announcement.confirmSupply(FIXED_NOW);

        assertThat(announcement.observeSource(reasonOnly(null), false)).isFalse();
        assertThat(announcement.isSourceReviewRequired()).isFalse();

        announcement.observeSource(reasonOnly("접수 기간 정정"), false);
        assertThat(announcement.getCorrectionCancellationReason()).isEqualTo("접수 기간 정정");
        assertThat(announcement.isSourceReviewRequired()).isFalse();
    }

    @Test
    void 자동_공개가_공고문으로_값을_정한_뒤에는_같은_원천과의_차이로_원천_확인을_남기지_않고_원천이_바뀌면_켠다() {
        Announcement announcement = announcement("기존 공고명");
        announcement.observeSource(fingerprintOnly("접수 8월 10일"), false);
        announcement.acknowledgeSourceAsOfNotice();
        announcement.confirmSupply(FIXED_NOW);

        // 기관 값이 저장값과 달라 켠 원천 확인도 같은 관찰에서 남긴 지문이 확인한 원천과 같으면 다시 끈다.
        assertThat(announcement.observeSource(changedSnapshot("접수 8월 10일"), false)).isFalse();
        assertThat(announcement.isSourceReviewRequired()).isFalse();

        announcement.observeSource(changedSnapshot("접수 8월 12일"), false);

        assertThat(announcement.isSourceReviewRequired()).isTrue();
    }

    @Test
    void 관리자가_확인한_원천과_같은_원천이면_정제가_켠_원천_확인을_다시_끄고_원천이_바뀌면_다시_켠다() {
        Announcement announcement = announcement("기존 공고명");
        announcement.confirmSupply(FIXED_NOW);
        announcement.observeSource(fingerprintOnly("접수 8월 10일"), true);

        // 원천을 따르지 않는 공고가 지키는 행의 차이(keptRowsDiffer)도 관찰이 남긴 지문으로 함께 판단한다.
        announcement.acknowledgeSourceReview(FIXED_NOW);
        announcement.observeSource(fingerprintOnly("접수 8월 10일"), true);

        assertThat(announcement.isSourceReviewRequired()).isFalse();

        announcement.observeSource(fingerprintOnly("접수 8월 12일"), true);

        assertThat(announcement.isSourceReviewRequired()).isTrue();
    }

    @Test
    void 확인할_원천_변경이_없으면_원천_확인_완료를_거절한다() {
        Announcement announcement = announcement("기존 공고명");

        assertThatThrownBy(() -> announcement.acknowledgeSourceReview(FIXED_NOW))
                .isExactlyInstanceOf(AdminDataConflictException.class).hasMessage("확인할 원천 변경이 없습니다.");
    }

    private static AgencyAnnouncementSnapshot changedSnapshot() {
        return changedSnapshot("변경 원천");
    }

    private static AgencyAnnouncementSnapshot changedSnapshot(String fingerprint) {
        return new AgencyAnnouncementSnapshot("변경 공고명", LocalDate.of(2026, 8, 2),
                "https://example.com/announcements/changed", RentalType.NATIONAL_RENTAL, RecruitmentType.WAITLIST,
                new AgencyAnnouncementSnapshot.Schedule(LocalDate.of(2026, 8, 11), LocalDate.of(2026, 8, 15),
                        LocalDate.of(2026, 9, 2)), null, List.of(fingerprint));
    }

    /** 공고 값은 아무것도 알려 주지 않고 원천 지문만 남기는 관찰. */
    private static AgencyAnnouncementSnapshot fingerprintOnly(String fingerprint) {
        return new AgencyAnnouncementSnapshot(null, null, null, null, null, null, null, List.of(fingerprint));
    }

    private static AgencyAnnouncementSnapshot reasonOnly(String reason) {
        return new AgencyAnnouncementSnapshot(null, null, null, null, null, null, reason, List.of());
    }

    private Announcement unconfirmed() {
        return AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier("SH:1")
                .name("기존 공고명")
                .postedDate(LocalDate.of(2026, 8, 1))
                .applicationPeriod(LocalDate.of(2026, 8, 10), LocalDate.of(2026, 8, 14))
                .winnerAnnouncementDate(LocalDate.of(2026, 9, 1))
                .originalUrl("https://example.com/announcements/1")
                .unconfirmed()
                .build();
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
