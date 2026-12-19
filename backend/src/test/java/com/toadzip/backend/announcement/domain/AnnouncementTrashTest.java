package com.toadzip.backend.announcement.domain;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.datachange.exception.AdminDataTrashedException;
import com.toadzip.backend.housing.domain.AgencyCode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** 휴지통 공고는 복구하기 전에는 관리자·공고문 보정으로 바뀌지 않는다. 원천 관찰과 자동 정정 연결이 건너뛰는 것은 AnnouncementSourceObservationTest가 지킨다. */
class AnnouncementTrashTest {

    private static final Instant LATER = FIXED_NOW.plusSeconds(60);
    private static final LocalDate START = LocalDate.of(2026, 10, 10);
    private static final LocalDate END = LocalDate.of(2026, 10, 20);

    @Test
    void 휴지통_공고는_관리자_변경과_공고문_보정을_휴지통_오류로_거절하고_값을_바꾸지_않는다() {
        AnnouncementFixture fixture = AnnouncementFixture.announcement().unconfirmed().trashed();
        Announcement trashed = fixture.build();

        List<Executable> changes = List.of(
                () -> trashed.validateAdminRevision(fixture.basics()),
                () -> trashed.reviseByAdmin(fixture.basics(), LATER),
                () -> trashed.confirmSupply(LATER),
                () -> trashed.confirmApplicationPeriod(START, END, LATER),
                () -> trashed.publish(List.of()),
                () -> trashed.recordAdminChange(LATER),
                () -> trashed.acknowledgeSourceReview(LATER),
                () -> trashed.acknowledgeSourceAsOfNotice());
        for (Executable change : changes) {
            assertThatThrownBy(change::execute).isInstanceOf(AdminDataTrashedException.class);
        }

        assertThat(trashed.isSupplyConfirmed()).isFalse();
        assertThat(trashed.isApplicationScheduleReviewed()).isFalse();
        assertThat(trashed.isPublished()).isFalse();
        assertThat(trashed.isAdminModified()).isFalse();
        assertThat(trashed.getAdminUpdatedAt()).isEqualTo(FIXED_NOW);
    }

    @Test
    void 휴지통_공고는_정정공고_확인의_정정공고로도_이전_공고로도_잇지_않는다() {
        Announcement previous = lhAnnouncement("1");
        Announcement trashedCorrection = lhAnnouncement("2");
        trashedCorrection.moveToTrash(FIXED_NOW);

        assertThatThrownBy(() -> confirmRevision(trashedCorrection, previous))
                .isInstanceOf(AdminDataTrashedException.class);

        Announcement trashedPrevious = lhAnnouncement("3");
        trashedPrevious.moveToTrash(FIXED_NOW);
        Announcement correction = lhAnnouncement("4");

        assertThatThrownBy(() -> confirmRevision(correction, trashedPrevious))
                .isInstanceOf(AdminDataTrashedException.class);

        assertThat(trashedCorrection.getPreviousAnnouncement()).isNull();
        assertThat(correction.getPreviousAnnouncement()).isNull();
        assertThat(correction.getStatus()).isEqualTo(AnnouncementPublicationType.ORIGINAL);
        assertThat(correction.previousFollowedSource()).isNull();
        assertThat(previous.followedSource()).isNotEqualTo(SourceKey.of(AgencyCode.LH, "previous"));
        assertThat(trashedPrevious.followedSource()).isNotEqualTo(SourceKey.of(AgencyCode.LH, "previous"));
    }

    @Test
    void 이전_공고가_휴지통에_있으면_정정공고를_복구하지_않는다() {
        Announcement previous = AnnouncementFixture.announcement().build();
        Announcement correction = AnnouncementFixture.announcement().build();
        correction.linkRevision(previous, AnnouncementPublicationType.CORRECTION);
        correction.moveToTrash(FIXED_NOW);
        previous.moveToTrash(FIXED_NOW);

        assertThatThrownBy(() -> correction.restore(LATER))
                .isInstanceOf(AdminDataTrashedException.class).hasMessage("이전 공고를 먼저 복구해 주세요.");
        assertThat(correction.isAdminDeleted()).isTrue();

        previous.restore(LATER);
        correction.restore(LATER);
        assertThat(correction.isAdminDeleted()).isFalse();
    }

    private static Announcement lhAnnouncement(String panId) {
        return AnnouncementFixture.announcement().provider(AgencyCode.LH).sourceAnnouncementIdentifier("LH:" + panId)
                .build();
    }

    private static void confirmRevision(Announcement correction, Announcement previous) {
        correction.confirmSourceRevision(previous, SourceKey.of(AgencyCode.LH, "previous"),
                SourceKey.of(AgencyCode.LH, "corrected"), "https://apply.lh.or.kr/notice.pdf", "공식 정정 확인");
    }
}
