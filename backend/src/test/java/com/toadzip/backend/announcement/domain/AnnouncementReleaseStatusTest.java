package com.toadzip.backend.announcement.domain;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.announcement.fixture.AnnouncementFixture;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

class AnnouncementReleaseStatusTest {

    @Test
    void 미확정_공고는_일정과_유형_없이_만들고_식별값은_요구한다() {
        Announcement unconfirmed = unconfirmed();

        assertThat(unconfirmed.getReleaseStatus()).isEqualTo(AnnouncementReleaseStatus.UNCONFIRMED);
        assertThat(unconfirmed.getApplicationStartDate()).isNull();
        assertThat(unconfirmed.getSupplyType()).isNull();
        assertThatThrownBy(() -> Announcement.createUnconfirmed("SH:1", " ", AgencyCode.SH,
                LocalDate.of(2026, 8, 1), "https://example.com/sh/1")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Announcement.createUnconfirmed("SH:1", "공고", AgencyCode.SH, null,
                "https://example.com/sh/1")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 관리자가_필수값을_채워도_미확정_공고는_그대로_두고_공개는_따로_한_번만_한다() {
        Announcement announcement = unconfirmed();

        announcement.reviseByAdmin(revision(), FIXED_NOW);
        assertThat(announcement.isPublished()).isFalse();
        assertThat(announcement.getApplicationEndDate()).isEqualTo(LocalDate.of(2026, 8, 14));
        assertThat(announcement.hasPublishRequirements()).isTrue();

        assertThat(announcement.publish()).isTrue();
        assertThat(announcement.isPublished()).isTrue();
        assertThat(announcement.publish()).isFalse();
    }

    @Test
    void 필수값이_빈_미확정_공고는_공개하지_못한다() {
        Announcement announcement = unconfirmed();

        assertThat(announcement.hasPublishRequirements()).isFalse();
        assertThatThrownBy(announcement::publish).isInstanceOf(IllegalStateException.class);
        assertThat(announcement.isPublished()).isFalse();
    }

    /**
     * 원천이 일정과 공급유형을 모두 채워도 모집유형 하나가 빠진 미확정 공고는 공개하지 못한다. SH·GH 원천은 모집유형을 채우지 않으므로
     * 도메인 경로로 모집유형만 빠진 공고를 만든다.
     */
    @Test
    void 모집유형만_빠진_미확정_공고는_공개하지_못한다() {
        Announcement announcement = unconfirmed();
        announcement.observeSourceSchedule(LocalDate.of(2026, 8, 10), LocalDate.of(2026, 8, 14),
                LocalDate.of(2026, 9, 1));
        announcement.observeSourceSupplyType(RentalType.HAPPY_HOUSING);

        assertThat(announcement.getApplicationStartDate()).isNotNull();
        assertThat(announcement.getApplicationEndDate()).isNotNull();
        assertThat(announcement.getWinnerAnnouncementDate()).isNotNull();
        assertThat(announcement.getSupplyType()).isNotNull();
        assertThat(announcement.getRecruitmentType()).isNull();
        assertThat(announcement.hasPublishRequirements()).isFalse();
        assertThatThrownBy(announcement::publish).isInstanceOf(IllegalStateException.class);
        assertThat(announcement.isPublished()).isFalse();
    }

    /**
     * 모집유형이 아닌 공개 요건 값 하나만 빠져도 공개하지 못한다. 모집유형만 빠진 공고는 위 도메인 경로로 만든다. 나머지는 도메인 경로로 만들
     * 수 없다: 원천 경로는 모집유형을 늘 비우고, 관리자 저장과 공개 공고 생성은 다섯 값을 모두 요구한다. 그래서 요건 판단 자체를 보려고 채운
     * 공고에서 값 하나를 리플렉션으로 직접 비운다. 이 테스트는 엔티티 필드 이름에 묶여 있으므로 일정·유형 필드를 값 객체로 옮기거나 이름을
     * 바꾸면 아래 필드 이름도 함께 고친다.
     */
    @ParameterizedTest
    @ValueSource(strings = {"applicationStartDate", "applicationEndDate", "winnerAnnouncementDate", "supplyType"})
    void 공개_요건_중_하나만_빠져도_공개하지_못한다(String missing) {
        Announcement announcement = unconfirmed();
        announcement.reviseByAdmin(revision(), FIXED_NOW);
        ReflectionTestUtils.setField(announcement, missing, null);

        assertThat(announcement.hasPublishRequirements()).isFalse();
        assertThatThrownBy(announcement::publish).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 공개된_공고의_관리자_보정은_공개_상태를_바꾸지_않는다() {
        Announcement published = revision();

        published.reviseByAdmin(revision(), FIXED_NOW);
        assertThat(published.isPublished()).isTrue();
        assertThat(published.publish()).isFalse();
    }

    private Announcement unconfirmed() {
        return Announcement.createUnconfirmed("SH:1", "SH 공고", AgencyCode.SH, LocalDate.of(2026, 8, 1),
                "https://example.com/sh/1");
    }

    private Announcement revision() {
        return AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier("SH:1")
                .name("SH 공고")
                .supplyType(RentalType.HAPPY_HOUSING)
                .provider(AgencyCode.SH)
                .postedDate(LocalDate.of(2026, 8, 1))
                .applicationPeriod(LocalDate.of(2026, 8, 10), LocalDate.of(2026, 8, 14))
                .winnerAnnouncementDate(LocalDate.of(2026, 9, 1))
                .originalUrl("https://example.com/sh/1")
                .build();
    }
}
