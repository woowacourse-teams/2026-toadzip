package com.toadzip.backend.announcement.domain;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import com.toadzip.backend.datachange.exception.AdminDataTrashedException;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 관리자가 공고를 등록하거나 기본정보·접수 기간을 확정하는 진입점. */
class AnnouncementAdminConfirmationTest {

    private static final LocalDate START = LocalDate.of(2026, 10, 10);
    private static final LocalDate END = LocalDate.of(2026, 10, 20);

    private static AnnouncementBasics basics(LocalDate start, LocalDate end) {
        return new AnnouncementBasics("관리자 공고", RentalType.HAPPY_HOUSING, RecruitmentType.NEW, AgencyCode.LH,
                LocalDate.of(2026, 10, 1), start, end, LocalDate.of(2026, 11, 30), "https://apply.lh.or.kr/notice",
                List.of());
    }

    @Test
    void 관리자가_등록한_공고는_공개되고_공급표를_확정한_공고다() {
        Announcement registered = Announcement.register("ADMIN_ENTRY-ANNOUNCEMENT-1", basics(START, END), FIXED_NOW);

        assertThat(registered.isPublished()).isTrue();
        assertThat(registered.getLifecycle()).isEqualTo(AnnouncementLifecycle.CONFIRMED);
        assertThat(registered.getSupplyConfirmedAt()).isEqualTo(FIXED_NOW);
        assertThat(registered.getStatus()).isEqualTo(AnnouncementPublicationType.ORIGINAL);
        assertThat(registered.getApplicationEndDate()).isEqualTo(END);
    }

    @Test
    void 기본정보_묶음은_공고를_만들_때와_같은_문구로_빈_값을_거절한다() {
        assertThatThrownBy(() -> new AnnouncementBasics(" ", RentalType.HAPPY_HOUSING, RecruitmentType.NEW,
                AgencyCode.LH, LocalDate.of(2026, 10, 1), START, END, LocalDate.of(2026, 11, 30), "https://a.b", null))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("공고명은 필수다.");
        assertThatThrownBy(() -> basics(START, null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(basics(START, END).receptionPlaces()).isEmpty();
    }

    @Test
    void 접수_기간_확정은_관리자_저장_시각을_남기고_그_기간은_기본정보_수정이_바꾸지_못한다() {
        Announcement announcement = AnnouncementFixture.announcement().applicationPeriod(START, END).build();

        announcement.confirmApplicationPeriod(START.plusDays(1), END.plusDays(1), FIXED_NOW);

        assertThat(announcement.getAdminUpdatedAt()).isEqualTo(FIXED_NOW);
        assertThat(announcement.isApplicationScheduleReviewed()).isTrue();
        assertThat(announcement.getApplicationStartDate()).isEqualTo(START.plusDays(1));
        assertThatThrownBy(() -> announcement.reviseByAdmin(basics(START, END), FIXED_NOW))
                .isInstanceOf(AdminDataInvalidException.class).hasMessage("검증된 접수 일정은 일정 관리에서 수정해 주세요.");
        assertThatCode(() -> announcement.reviseByAdmin(basics(START.plusDays(1), END.plusDays(1)), FIXED_NOW))
                .doesNotThrowAnyException();
    }

    @Test
    void 휴지통_공고는_기본정보를_바꾸지_않는다() {
        Announcement trashed = AnnouncementFixture.announcement().trashed().build();

        assertThatThrownBy(() -> trashed.validateAdminRevision(basics(START, END)))
                .isInstanceOf(AdminDataTrashedException.class);
        assertThat(trashed.getName()).isEqualTo("테스트 공고");
    }
}
