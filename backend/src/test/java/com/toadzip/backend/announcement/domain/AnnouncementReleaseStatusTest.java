package com.toadzip.backend.announcement.domain;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.RentalType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

class AnnouncementReleaseStatusTest {

    private static final String REQUIREMENTS = "접수 기간과 공급·모집유형을 모두 채운 뒤 공개할 수 있습니다.";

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

        announcement.reviseByAdmin(revisionBasics(), FIXED_NOW);
        assertThat(announcement.isPublished()).isFalse();
        assertThat(announcement.getApplicationEndDate()).isEqualTo(LocalDate.of(2026, 8, 14));

        assertThat(announcement.publish(liveComplex())).isTrue();
        assertThat(announcement.isPublished()).isTrue();
        assertThat(announcement.publish(liveComplex())).isFalse();
    }

    @Test
    void 필수값이_빈_미확정_공고는_공개하지_못한다() {
        Announcement announcement = unconfirmed();

        assertThatThrownBy(() -> announcement.publish(liveComplex()))
                .isExactlyInstanceOf(AdminDataConflictException.class).hasMessage(REQUIREMENTS);
        assertThat(announcement.isPublished()).isFalse();
    }

    /**
     * 원천이 일정과 공급유형을 모두 채워도 모집유형 하나가 빠진 미확정 공고는 공개하지 못한다. SH·GH 원천은 모집유형을 채우지 않으므로
     * 도메인 경로로 모집유형만 빠진 공고를 만든다.
     */
    @Test
    void 모집유형만_빠진_미확정_공고는_공개하지_못한다() {
        Announcement announcement = unconfirmed();
        announcement.observeSource(new AgencyAnnouncementSnapshot(null, null, null, RentalType.HAPPY_HOUSING, null,
                new AgencyAnnouncementSnapshot.Schedule(LocalDate.of(2026, 8, 10), LocalDate.of(2026, 8, 14),
                        LocalDate.of(2026, 9, 1)), null, List.of()), false);

        assertThat(announcement.getApplicationStartDate()).isNotNull();
        assertThat(announcement.getApplicationEndDate()).isNotNull();
        assertThat(announcement.getWinnerAnnouncementDate()).isNotNull();
        assertThat(announcement.getSupplyType()).isNotNull();
        assertThat(announcement.getRecruitmentType()).isNull();
        assertThatThrownBy(() -> announcement.publish(liveComplex()))
                .isExactlyInstanceOf(AdminDataConflictException.class).hasMessage(REQUIREMENTS);
        assertThat(announcement.isPublished()).isFalse();
    }

    /**
     * 모집유형이 아닌 공개 요건 값 하나만 빠져도 공개하지 못한다. 모집유형만 빠진 공고는 위 도메인 경로로 만든다. 나머지는 도메인 경로로 만들
     * 수 없다: 원천 경로는 모집유형을 늘 비우고, 관리자 저장과 공개 공고 생성은 다섯 값을 모두 요구한다. 그래서 요건 판단 자체를 보려고 채운
     * 공고에서 값 하나를 리플렉션으로 직접 비운다. 이 테스트는 엔티티 필드 이름에 묶여 있다(일정 날짜는 값 객체
     * {@code applicationSchedule} 안에 있다). 필드를 옮기거나 이름을 바꾸면 아래도 함께 고친다.
     */
    @ParameterizedTest
    @ValueSource(strings = {"applicationStartDate", "applicationEndDate", "supplyType"})
    void 공개_요건_중_하나만_빠져도_공개하지_못한다(String missing) {
        Announcement announcement = unconfirmed();
        announcement.reviseByAdmin(revisionBasics(), FIXED_NOW);
        Object holder = missing.equals("supplyType") ? announcement
                : ReflectionTestUtils.getField(announcement, "applicationSchedule");
        ReflectionTestUtils.setField(holder, missing, null);

        assertThatThrownBy(() -> announcement.publish(liveComplex()))
                .isExactlyInstanceOf(AdminDataConflictException.class).hasMessage(REQUIREMENTS);
    }

    /** 공고문이 당첨자를 '자격 검증 후 개별 안내'하는 공고는 당첨자 발표일 없이 공개한다. */
    @Test
    void 당첨자_발표일이_없어도_접수_기간과_유형이_있으면_공개한다() {
        Announcement announcement = unconfirmed();
        announcement.reviseByAdmin(revisionFixture().winnerAnnouncementDate(null).basics(), FIXED_NOW);

        assertThat(announcement.publish(liveComplex())).isTrue();
        assertThat(announcement.getWinnerAnnouncementDate()).isNull();
    }

    /** 공개는 관리자가 단지를 확인했다는 뜻이라 휴지통이 아닌 단지가 하나는 이어져 있어야 한다. */
    @Test
    void 휴지통이_아닌_단지가_이어지지_않은_공고는_공개하지_못한다() {
        Announcement announcement = unconfirmed();
        announcement.reviseByAdmin(revisionBasics(), FIXED_NOW);
        HousingComplex trashed = complex();
        trashed.moveToTrash(FIXED_NOW);

        assertThat(Announcement.confirmsComplex(List.of())).isFalse();
        assertThat(Announcement.confirmsComplex(List.of(trashed))).isFalse();
        assertThat(Announcement.confirmsComplex(List.of(trashed, complex()))).isTrue();
        assertThatThrownBy(() -> announcement.publish(List.of(trashed)))
                .isExactlyInstanceOf(AdminDataConflictException.class).hasMessage("공개하려면 주택형을 삭제되지 않은 단지에 연결해야 합니다.");
        assertThat(announcement.isPublished()).isFalse();
    }

    /** 사람이 값을 정하면(관리자 보정·정본 확정) 확정 대기가 되고, 공개하면 확정이다. 휴지통은 상태를 바꾸지 않아 복원하면 그대로다. */
    @Test
    void 수명주기는_보정과_정본_확정으로_확정_대기가_되고_공개로_확정이_되며_휴지통은_상태를_바꾸지_않는다() {
        Announcement revised = unconfirmed();
        revised.reviseByAdmin(revisionBasics(), FIXED_NOW);
        Announcement supplied = unconfirmed();
        supplied.confirmSupply(FIXED_NOW);
        Announcement trashed = unconfirmed();
        trashed.moveToTrash(FIXED_NOW);

        assertThat(unconfirmed().getLifecycle()).isEqualTo(AnnouncementLifecycle.UNCONFIRMED);
        assertThat(revised.getLifecycle()).isEqualTo(AnnouncementLifecycle.CONFIRMED_PENDING);
        assertThat(revised.getReleaseStatus()).isEqualTo(AnnouncementReleaseStatus.UNCONFIRMED);
        assertThat(supplied.getLifecycle()).isEqualTo(AnnouncementLifecycle.CONFIRMED_PENDING);
        assertThat(trashed.getLifecycle()).isEqualTo(AnnouncementLifecycle.UNCONFIRMED);
        trashed.restore(FIXED_NOW);
        assertThat(trashed.getLifecycle()).isEqualTo(AnnouncementLifecycle.UNCONFIRMED);

        revised.publish(liveComplex());
        assertThat(revised.getLifecycle()).isEqualTo(AnnouncementLifecycle.CONFIRMED);
        assertThat(revised.getReleaseStatus()).isEqualTo(AnnouncementReleaseStatus.PUBLISHED);
        assertThat(revision().getLifecycle()).isEqualTo(AnnouncementLifecycle.CONFIRMED);
    }

    @Test
    void 공개된_공고의_관리자_보정은_공개_상태를_바꾸지_않는다() {
        Announcement published = revision();

        published.reviseByAdmin(revisionBasics(), FIXED_NOW);
        assertThat(published.isPublished()).isTrue();
        assertThat(published.publish(liveComplex())).isFalse();
    }

    private static Announcement revisionOf(AnnouncementPublicationType type) {
        Announcement original = AnnouncementFixture.announcement().build();
        return AnnouncementFixture.announcement()
                .revisionOf(original, original.getSourceAnnouncementIdentifier(), type).build();
    }

    private static List<HousingComplex> liveComplex() {
        return List.of(complex());
    }

    private static HousingComplex complex() {
        return HousingComplex.create("두꺼비 행복주택", "source-complex-id", RentalType.HAPPY_HOUSING,
                Address.create("서울특별시 중구 세종대로 110", "1114010100100010000", "1114010100", "11", "11140",
                        new BigDecimal("37.5665"), new BigDecimal("126.9780")),
                500, AgencyCode.SH, LocalDate.of(2020, 6, 30), "개별난방", "아파트", "계단식", true, 420,
                "https://example.com/complex.png", 25);
    }

    private Announcement unconfirmed() {
        return Announcement.createUnconfirmed("SH:1", "SH 공고", AgencyCode.SH, LocalDate.of(2026, 8, 1),
                "https://example.com/sh/1");
    }

    private Announcement revision() {
        return revisionFixture().build();
    }

    private AnnouncementBasics revisionBasics() {
        return revisionFixture().basics();
    }

    private AnnouncementFixture revisionFixture() {
        return AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier("SH:1")
                .name("SH 공고")
                .supplyType(RentalType.HAPPY_HOUSING)
                .provider(AgencyCode.SH)
                .postedDate(LocalDate.of(2026, 8, 1))
                .applicationPeriod(LocalDate.of(2026, 8, 10), LocalDate.of(2026, 8, 14))
                .winnerAnnouncementDate(LocalDate.of(2026, 9, 1))
                .originalUrl("https://example.com/sh/1");
    }
}
