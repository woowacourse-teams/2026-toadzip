package com.toadzip.backend.announcement.domain;

import static com.toadzip.backend.announcement.fixture.AnnouncementFixture.announcement;
import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.fixture.AnnouncementFixture;
import com.toadzip.backend.housing.domain.RentalType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.function.UnaryOperator;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * 기관 원천 값이 들어왔을 때 공고 상태마다 원천을 따를지(바뀜), 덮지 않고 원천 확인으로 돌릴지(검토)를 표로 고정한다. 값 출처 정책으로 갱신
 * 메서드를 하나로 합칠 때 이 표가 그대로여야 한다.
 */
class AnnouncementSourceObservationTest {

    private static final String SOURCE_NAME = "원천이 바꾼 공고명";
    private static final LocalDate SOURCE_START = LocalDate.of(2026, 12, 1);
    private static final LocalDate SOURCE_END = LocalDate.of(2026, 12, 5);
    private static final LocalDate SOURCE_WINNER = LocalDate.of(2027, 1, 15);

    /** LH 공고는 공개 상태로 들어오므로 공개 공고를 바탕으로 상태를 얹는다. */
    @ParameterizedTest(name = "{0}: 바뀜={1}, 검토={2}")
    @CsvSource({
            // 손대지 않았으면 공개됐어도 LH 원천을 따른다.
            "UNTOUCHED,          true,  false",
            "ADMIN_REVISED,      false, true",
            "SUPPLY_CONFIRMED,   false, true",
            // 접수 기간만 지키고 나머지는 원천을 따른다.
            "SCHEDULE_REVIEWED,  true,  false",
            "TRASHED,            false, false"
    })
    void LH_원천_값(State state, boolean changed, boolean review) {
        Announcement announcement = state.apply(announcement()).build();
        LocalDate startBefore = announcement.getApplicationStartDate();
        LocalDate endBefore = announcement.getApplicationEndDate();
        Instant adminUpdatedBefore = announcement.getAdminUpdatedAt();

        boolean result = announcement.updateFromLh(new LhAnnouncementValues(SOURCE_NAME, RentalType.NATIONAL_RENTAL,
                RecruitmentType.NEW, LocalDate.of(2026, 10, 1), SOURCE_START, SOURCE_END, SOURCE_WINNER,
                "https://apply.lh.or.kr/fixture"));

        assertThat(result).isEqualTo(changed);
        assertThat(announcement.getName().equals(SOURCE_NAME)).isEqualTo(changed);
        assertThat(announcement.isSourceReviewRequired()).isEqualTo(review);
        assertThat(announcement.getAdminUpdatedAt()).isEqualTo(adminUpdatedBefore);
        if (state == State.SCHEDULE_REVIEWED) {
            assertThat(announcement.getApplicationStartDate()).isEqualTo(startBefore);
            assertThat(announcement.getApplicationEndDate()).isEqualTo(endBefore);
        }
    }

    /** SH·GH 공고는 미확정으로 들어오므로 미확정 공고를 바탕으로 상태를 얹는다. PUBLISHED만 공개 공고다. */
    @ParameterizedTest(name = "{0}: 바뀜={1}, 검토={2}")
    @CsvSource({
            "UNTOUCHED,          true,  false",
            "PUBLISHED,          false, true",
            "ADMIN_REVISED,      false, true",
            "SUPPLY_CONFIRMED,   false, true",
            "SCHEDULE_REVIEWED,  true,  false",
            "TRASHED,            false, false"
    })
    void SH_GH_원천_공고명(State state, boolean changed, boolean review) {
        Announcement announcement = state.applyToAgencySource().build();

        Instant adminUpdatedBefore = announcement.getAdminUpdatedAt();

        boolean result = announcement.updateFromAgencySource(SOURCE_NAME, LocalDate.of(2026, 10, 1),
                "https://apply.lh.or.kr/fixture");

        assertThat(announcement.getAdminUpdatedAt()).isEqualTo(adminUpdatedBefore);

        assertThat(result).isEqualTo(changed);
        assertThat(announcement.getName().equals(SOURCE_NAME)).isEqualTo(changed);
        assertThat(announcement.isSourceReviewRequired()).isEqualTo(review);
    }

    @ParameterizedTest(name = "{0}: 바뀜={1}, 검토={2}")
    @CsvSource({
            "UNTOUCHED,          true,  false",
            "PUBLISHED,          false, true",
            "ADMIN_REVISED,      false, true",
            "SUPPLY_CONFIRMED,   false, true",
            "SCHEDULE_REVIEWED,  false, true",
            "TRASHED,            false, false"
    })
    void SH_GH_원천_일정(State state, boolean changed, boolean review) {
        Announcement announcement = state.applyToAgencySource().build();

        Instant adminUpdatedBefore = announcement.getAdminUpdatedAt();

        boolean result = announcement.observeSourceSchedule(SOURCE_START, SOURCE_END, SOURCE_WINNER);

        assertThat(announcement.getAdminUpdatedAt()).isEqualTo(adminUpdatedBefore);

        assertThat(result).isEqualTo(changed);
        assertThat(SOURCE_WINNER.equals(announcement.getWinnerAnnouncementDate())).isEqualTo(changed);
        assertThat(announcement.isSourceReviewRequired()).isEqualTo(review);
    }

    @ParameterizedTest(name = "{0}: 바뀜={1}, 검토={2}")
    @CsvSource({
            "UNTOUCHED,          true,  false",
            "PUBLISHED,          false, true",
            "ADMIN_REVISED,      false, true",
            "SUPPLY_CONFIRMED,   false, true",
            // 접수 기간 확인은 공급유형을 지키지 않는다.
            "SCHEDULE_REVIEWED,  true,  false",
            "TRASHED,            false, false"
    })
    void SH_GH_원천_공급유형(State state, boolean changed, boolean review) {
        Announcement announcement = state.applyToAgencySource().build();

        Instant adminUpdatedBefore = announcement.getAdminUpdatedAt();

        boolean result = announcement.observeSourceSupplyType(RentalType.PERMANENT_RENTAL);

        assertThat(announcement.getAdminUpdatedAt()).isEqualTo(adminUpdatedBefore);

        assertThat(result).isEqualTo(changed);
        assertThat(announcement.getSupplyType() == RentalType.PERMANENT_RENTAL).isEqualTo(changed);
        assertThat(announcement.isSourceReviewRequired()).isEqualTo(review);
    }

    /** 정정·취소공고를 원공고에 잇는 것은 관리자가 고치거나 휴지통에 넣은 공고만 건너뛴다. 정본 확정은 막지 않는다. */
    @ParameterizedTest(name = "{0}: 이음={1}")
    @CsvSource({
            "UNTOUCHED,          true",
            "ADMIN_REVISED,      false",
            "SUPPLY_CONFIRMED,   true",
            "SCHEDULE_REVIEWED,  true",
            "TRASHED,            false"
    })
    void 정정공고_연결(State state, boolean linked) {
        Announcement original = announcement().build();
        Announcement revision = state.apply(announcement()).build();

        assertThat(revision.linkRevision(original, AnnouncementPublicationType.CORRECTION)).isEqualTo(linked);
        assertThat(revision.getPreviousAnnouncement() == original).isEqualTo(linked);
    }

    /** LH 상세의 정정 사유는 관리자가 고칠 수 없는 값이라 정본만 확정한 공고에서도 원천을 따른다. */
    @ParameterizedTest(name = "{0}: 정정 사유를 따름={1}")
    @CsvSource({
            "UNTOUCHED,          true",
            "ADMIN_REVISED,      false",
            "SUPPLY_CONFIRMED,   true",
            "SCHEDULE_REVIEWED,  true",
            "TRASHED,            false"
    })
    void LH_정정_사유(State state, boolean follows) {
        Announcement announcement = state.apply(announcement()).build();

        announcement.enrichFromLh("P1", "원천 정정 사유");

        assertThat("원천 정정 사유".equals(announcement.getCorrectionCancellationReason())).isEqualTo(follows);
    }

    /**
     * 원천이 지금 값과 같은 값을 주면 보호된 공고라도 원천 확인을 켜지 않는다. 같은지 비교하지 않고 보호 상태면 늘 표시하면, 정제할 때마다
     * 관리자가 고치거나 정본을 확정한 공고가 모두 검토 대상이 된다.
     */
    @ParameterizedTest(name = "{0} / {1}")
    @CsvSource({
            "LH_VALUES,     UNTOUCHED",
            "LH_VALUES,     ADMIN_REVISED",
            "LH_VALUES,     SUPPLY_CONFIRMED",
            "AGENCY_NAME,   PUBLISHED",
            "AGENCY_NAME,   ADMIN_REVISED",
            "AGENCY_NAME,   SUPPLY_CONFIRMED",
            "SCHEDULE,      PUBLISHED",
            "SCHEDULE,      ADMIN_REVISED",
            "SCHEDULE,      SUPPLY_CONFIRMED",
            "SCHEDULE,      SCHEDULE_REVIEWED",
            "SUPPLY_TYPE,   PUBLISHED",
            "SUPPLY_TYPE,   ADMIN_REVISED",
            "SUPPLY_TYPE,   SUPPLY_CONFIRMED"
    })
    void 원천이_지금_값과_같으면_바꾸지도_원천_확인을_켜지도_않는다(SameSource method, State state) {
        Announcement announcement = method == SameSource.LH_VALUES
                ? state.apply(announcement()).build()
                : state.applyToAgencySource().build();

        boolean result = method.observe(announcement);

        assertThat(result).isFalse();
        assertThat(announcement.isSourceReviewRequired()).isFalse();
    }

    enum SameSource {
        LH_VALUES {
            @Override
            boolean observe(Announcement announcement) {
                return announcement.updateFromLh(new LhAnnouncementValues(announcement.getName(),
                        announcement.getSupplyType(), announcement.getRecruitmentType(), announcement.getPostedDate(),
                        announcement.getApplicationStartDate(), announcement.getApplicationEndDate(),
                        announcement.getWinnerAnnouncementDate(), announcement.getOriginalUrl()));
            }
        },
        AGENCY_NAME {
            @Override
            boolean observe(Announcement announcement) {
                return announcement.updateFromAgencySource(announcement.getName(), announcement.getPostedDate(),
                        announcement.getOriginalUrl());
            }
        },
        SCHEDULE {
            @Override
            boolean observe(Announcement announcement) {
                return announcement.observeSourceSchedule(announcement.getApplicationStartDate(),
                        announcement.getApplicationEndDate(), announcement.getWinnerAnnouncementDate());
            }
        },
        SUPPLY_TYPE {
            @Override
            boolean observe(Announcement announcement) {
                return announcement.observeSourceSupplyType(announcement.getSupplyType());
            }
        };

        abstract boolean observe(Announcement announcement);
    }

    enum State {
        UNTOUCHED(fixture -> fixture),
        PUBLISHED(fixture -> fixture),
        ADMIN_REVISED(AnnouncementFixture::adminRevised),
        SUPPLY_CONFIRMED(AnnouncementFixture::supplyConfirmed),
        SCHEDULE_REVIEWED(AnnouncementFixture::applicationPeriodConfirmed),
        TRASHED(AnnouncementFixture::trashed);

        private final UnaryOperator<AnnouncementFixture> change;

        State(UnaryOperator<AnnouncementFixture> change) {
            this.change = change;
        }

        AnnouncementFixture apply(AnnouncementFixture fixture) {
            return change.apply(fixture);
        }

        AnnouncementFixture applyToAgencySource() {
            AnnouncementFixture fixture = announcement().supplyType(RentalType.HAPPY_HOUSING);
            if (this != PUBLISHED) {
                fixture.unconfirmed();
            }
            return apply(fixture);
        }
    }
}
