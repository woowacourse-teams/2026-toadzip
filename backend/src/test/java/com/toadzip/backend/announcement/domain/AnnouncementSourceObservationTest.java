package com.toadzip.backend.announcement.domain;

import static com.toadzip.backend.announcement.fixture.AnnouncementFixture.announcement;
import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.fixture.AnnouncementFixture;
import com.toadzip.backend.housing.domain.RentalType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * 기관 원천 값이 들어왔을 때 공고 상태마다 원천을 따를지(바뀜), 덮지 않고 원천 확인으로 돌릴지(검토)를 표로 고정한다. 값 출처 정책으로 갱신
 * 메서드를 하나로 합칠 때 이 표가 그대로여야 한다. 바뀜은 갱신 메서드가 맡은 원천 필드를 모두 원천 값으로 바꾸고 지키는 필드만 그대로 둔
 * 것이고, 바뀌지 않음은 원천 필드가 하나도 바뀌지 않은 것이다. 필드 하나만 보면 필드별로 덮어쓰는 회귀를 놓친다.
 */
class AnnouncementSourceObservationTest {

    private static final String SOURCE_NAME = "원천이 바꾼 공고명";
    private static final RentalType SOURCE_SUPPLY_TYPE = RentalType.PERMANENT_RENTAL;
    private static final RecruitmentType SOURCE_RECRUITMENT_TYPE = RecruitmentType.WAITLIST;
    private static final LocalDate SOURCE_POSTED = LocalDate.of(2026, 10, 2);
    private static final LocalDate SOURCE_START = LocalDate.of(2026, 12, 1);
    private static final LocalDate SOURCE_END = LocalDate.of(2026, 12, 5);
    private static final LocalDate SOURCE_WINNER = LocalDate.of(2027, 1, 15);
    private static final String SOURCE_URL = "https://apply.lh.or.kr/source";

    private static final Set<Field> LH_FIELDS = EnumSet.of(Field.NAME, Field.SUPPLY_TYPE, Field.RECRUITMENT_TYPE,
            Field.POSTED_DATE, Field.APPLICATION_START, Field.APPLICATION_END, Field.WINNER_DATE, Field.ORIGINAL_URL);
    private static final Set<Field> AGENCY_BASIC_FIELDS = EnumSet.of(Field.NAME, Field.POSTED_DATE,
            Field.ORIGINAL_URL);
    private static final Set<Field> SCHEDULE_FIELDS = EnumSet.of(Field.APPLICATION_START, Field.APPLICATION_END,
            Field.WINNER_DATE);
    private static final Set<Field> SUPPLY_TYPE_FIELDS = EnumSet.of(Field.SUPPLY_TYPE);

    /**
     * LH 공고는 공개 상태로 들어오므로 공개 공고를 바탕으로 상태를 얹는다. 지키는 필드는 바뀜일 때 원천을 따르지 않는 필드다. LH 갱신이 늘
     * 그대로 두는 공고 상태·정정 연결·정정 사유가 기본값으로 덮이는 회귀도 보이도록, 바탕은 정정 사유가 있는 정정공고로 한다.
     */
    @ParameterizedTest(name = "{0}: 바뀜={1}, 검토={2}, 지키는 필드=[{3}]")
    @CsvSource({
            // 손대지 않았으면 공개됐어도 LH 원천을 따른다.
            "UNTOUCHED,          true,  false,",
            "ADMIN_REVISED,      false, true,",
            "SUPPLY_CONFIRMED,   false, true,",
            // 접수 기간만 지키고 나머지는 원천을 따른다.
            "SCHEDULE_REVIEWED,  true,  false, APPLICATION_START APPLICATION_END",
            "TRASHED,            false, false,"
    })
    void LH_원천_값(State state, boolean changed, boolean review, String kept) {
        Announcement original = announcement().build();
        Announcement announcement = state.apply(announcement()
                .revisionOf(original, original.getSourceAnnouncementIdentifier(),
                        AnnouncementPublicationType.CORRECTION)
                .correctionCancellationReason("기존 정정 사유")).build();
        Map<Field, Object> before = snapshotBeforeSource(announcement, LH_FIELDS);
        Instant adminUpdatedBefore = announcement.getAdminUpdatedAt();

        boolean result = announcement.updateFromLh(new LhAnnouncementValues(SOURCE_NAME, SOURCE_SUPPLY_TYPE,
                SOURCE_RECRUITMENT_TYPE, SOURCE_POSTED, SOURCE_START, SOURCE_END, SOURCE_WINNER, SOURCE_URL));

        assertThat(result).isEqualTo(changed);
        assertThat(snapshot(announcement)).isEqualTo(expectedAfter(before, changed, LH_FIELDS, fields(kept)));
        assertThat(announcement.isSourceReviewRequired()).isEqualTo(review);
        assertThat(announcement.getAdminUpdatedAt()).isEqualTo(adminUpdatedBefore);
    }

    /** SH·GH 공고는 미확정으로 들어오므로 미확정 공고를 바탕으로 상태를 얹고, 공개된 공고는 손대지 않은 공개 공고로 본다. */
    @ParameterizedTest(name = "{0} {1}: 바뀜={2}, 검토={3}")
    @CsvSource({
            "UNCONFIRMED, UNTOUCHED,          true,  false",
            "PUBLISHED,   UNTOUCHED,          false, true",
            "UNCONFIRMED, ADMIN_REVISED,      false, true",
            "UNCONFIRMED, SUPPLY_CONFIRMED,   false, true",
            // 접수 기간 확인은 공고명·게시일·원문 URL을 지키지 않는다.
            "UNCONFIRMED, SCHEDULE_REVIEWED,  true,  false",
            "UNCONFIRMED, TRASHED,            false, false"
    })
    void SH_GH_원천_기본정보(Base base, State state, boolean changed, boolean review) {
        Announcement announcement = build(base, state);
        Map<Field, Object> before = snapshotBeforeSource(announcement, AGENCY_BASIC_FIELDS);
        Instant adminUpdatedBefore = announcement.getAdminUpdatedAt();

        boolean result = announcement.updateFromAgencySource(SOURCE_NAME, SOURCE_POSTED, SOURCE_URL);

        assertThat(result).isEqualTo(changed);
        assertThat(snapshot(announcement)).isEqualTo(expectedAfter(before, changed, AGENCY_BASIC_FIELDS, Set.of()));
        assertThat(announcement.isSourceReviewRequired()).isEqualTo(review);
        assertThat(announcement.getAdminUpdatedAt()).isEqualTo(adminUpdatedBefore);
    }

    @ParameterizedTest(name = "{0} {1}: 바뀜={2}, 검토={3}")
    @CsvSource({
            "UNCONFIRMED, UNTOUCHED,          true,  false",
            "PUBLISHED,   UNTOUCHED,          false, true",
            "UNCONFIRMED, ADMIN_REVISED,      false, true",
            "UNCONFIRMED, SUPPLY_CONFIRMED,   false, true",
            // SH·GH는 접수 기간을 확인하면 당첨자 발표일까지 일정 전체를 지킨다.
            "UNCONFIRMED, SCHEDULE_REVIEWED,  false, true",
            "UNCONFIRMED, TRASHED,            false, false"
    })
    void SH_GH_원천_일정(Base base, State state, boolean changed, boolean review) {
        Announcement announcement = build(base, state);
        Map<Field, Object> before = snapshotBeforeSource(announcement, SCHEDULE_FIELDS);
        Instant adminUpdatedBefore = announcement.getAdminUpdatedAt();

        boolean result = announcement.observeSourceSchedule(SOURCE_START, SOURCE_END, SOURCE_WINNER);

        assertThat(result).isEqualTo(changed);
        assertThat(snapshot(announcement)).isEqualTo(expectedAfter(before, changed, SCHEDULE_FIELDS, Set.of()));
        assertThat(announcement.isSourceReviewRequired()).isEqualTo(review);
        assertThat(announcement.getAdminUpdatedAt()).isEqualTo(adminUpdatedBefore);
    }

    @ParameterizedTest(name = "{0} {1}: 바뀜={2}, 검토={3}")
    @CsvSource({
            "UNCONFIRMED, UNTOUCHED,          true,  false",
            "PUBLISHED,   UNTOUCHED,          false, true",
            "UNCONFIRMED, ADMIN_REVISED,      false, true",
            "UNCONFIRMED, SUPPLY_CONFIRMED,   false, true",
            // 접수 기간 확인은 공급유형을 지키지 않는다.
            "UNCONFIRMED, SCHEDULE_REVIEWED,  true,  false",
            "UNCONFIRMED, TRASHED,            false, false"
    })
    void SH_GH_원천_공급유형(Base base, State state, boolean changed, boolean review) {
        Announcement announcement = build(base, state);
        Map<Field, Object> before = snapshotBeforeSource(announcement, SUPPLY_TYPE_FIELDS);
        Instant adminUpdatedBefore = announcement.getAdminUpdatedAt();

        boolean result = announcement.observeSourceSupplyType(SOURCE_SUPPLY_TYPE);

        assertThat(result).isEqualTo(changed);
        assertThat(snapshot(announcement)).isEqualTo(expectedAfter(before, changed, SUPPLY_TYPE_FIELDS, Set.of()));
        assertThat(announcement.isSourceReviewRequired()).isEqualTo(review);
        assertThat(announcement.getAdminUpdatedAt()).isEqualTo(adminUpdatedBefore);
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
        Announcement revision = build(Base.PUBLISHED, state);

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
        Announcement announcement = build(Base.PUBLISHED, state);

        announcement.enrichFromLh("P1", "원천 정정 사유");

        assertThat("원천 정정 사유".equals(announcement.getCorrectionCancellationReason())).isEqualTo(follows);
    }

    /**
     * 원천이 지금 값과 같은 값을 주면 보호된 공고라도 원천 확인을 켜지 않는다. 같은지 비교하지 않고 보호 상태면 늘 표시하면, 정제할 때마다
     * 관리자가 고치거나 정본을 확정한 공고가 모두 검토 대상이 된다.
     */
    @ParameterizedTest(name = "{0} / {1} {2}")
    @CsvSource({
            "LH_VALUES,     PUBLISHED,   UNTOUCHED",
            "LH_VALUES,     PUBLISHED,   ADMIN_REVISED",
            "LH_VALUES,     PUBLISHED,   SUPPLY_CONFIRMED",
            "AGENCY_NAME,   PUBLISHED,   UNTOUCHED",
            "AGENCY_NAME,   UNCONFIRMED, ADMIN_REVISED",
            "AGENCY_NAME,   UNCONFIRMED, SUPPLY_CONFIRMED",
            "SCHEDULE,      PUBLISHED,   UNTOUCHED",
            "SCHEDULE,      UNCONFIRMED, ADMIN_REVISED",
            "SCHEDULE,      UNCONFIRMED, SUPPLY_CONFIRMED",
            "SCHEDULE,      UNCONFIRMED, SCHEDULE_REVIEWED",
            "SUPPLY_TYPE,   PUBLISHED,   UNTOUCHED",
            "SUPPLY_TYPE,   UNCONFIRMED, ADMIN_REVISED",
            "SUPPLY_TYPE,   UNCONFIRMED, SUPPLY_CONFIRMED"
    })
    void 원천이_지금_값과_같으면_바꾸지도_원천_확인을_켜지도_않는다(SameSource method, Base base, State state) {
        Announcement announcement = build(base, state);

        boolean result = method.observe(announcement);

        assertThat(result).isFalse();
        assertThat(announcement.isSourceReviewRequired()).isFalse();
    }

    private static Announcement build(Base base, State state) {
        return state.apply(base.apply(announcement())).build();
    }

    private static Map<Field, Object> snapshot(Announcement announcement) {
        Map<Field, Object> values = new EnumMap<>(Field.class);
        for (Field field : Field.values()) {
            values.put(field, field.valueOf(announcement));
        }
        return values;
    }

    /** 갱신 전 값을 떠 두고, 갱신 대상 필드가 원천 값과 이미 같아 바뀜을 가려내지 못하는 데이터가 아닌지 먼저 확인한다. */
    private static Map<Field, Object> snapshotBeforeSource(Announcement announcement, Set<Field> targets) {
        Map<Field, Object> before = snapshot(announcement);
        for (Field field : targets) {
            assertThat(before.get(field)).as("%s 갱신 전 값", field).isNotEqualTo(field.source);
        }
        return before;
    }

    /** 바뀜이면 대상 필드 중 지키는 필드만 빼고 원천 값이 되고, 그 밖의 필드는 모두 갱신 전 값 그대로다. */
    private static Map<Field, Object> expectedAfter(Map<Field, Object> before, boolean changed, Set<Field> targets,
            Set<Field> kept) {
        Map<Field, Object> expected = new EnumMap<>(before);
        if (!changed) {
            return expected;
        }
        for (Field field : targets) {
            if (!kept.contains(field)) {
                expected.put(field, field.source);
            }
        }
        return expected;
    }

    private static Set<Field> fields(String names) {
        Set<Field> fields = EnumSet.noneOf(Field.class);
        if (names == null) {
            return fields;
        }
        Arrays.stream(names.split(" ")).map(Field::valueOf).forEach(fields::add);
        return fields;
    }

    /**
     * 원천 갱신 전후로 비교하는 공고 필드와 이 테스트가 원천 값으로 넣는 값이다. 원천 값이 없는(null) 필드는 어떤 원천 갱신도 바꾸면 안 되는
     * 필드다.
     */
    enum Field {
        NAME(Announcement::getName, SOURCE_NAME),
        SUPPLY_TYPE(Announcement::getSupplyType, SOURCE_SUPPLY_TYPE),
        RECRUITMENT_TYPE(Announcement::getRecruitmentType, SOURCE_RECRUITMENT_TYPE),
        POSTED_DATE(Announcement::getPostedDate, SOURCE_POSTED),
        APPLICATION_START(Announcement::getApplicationStartDate, SOURCE_START),
        APPLICATION_END(Announcement::getApplicationEndDate, SOURCE_END),
        WINNER_DATE(Announcement::getWinnerAnnouncementDate, SOURCE_WINNER),
        ORIGINAL_URL(Announcement::getOriginalUrl, SOURCE_URL),
        STATUS(Announcement::getStatus, null),
        PREVIOUS_ANNOUNCEMENT(Announcement::getPreviousAnnouncement, null),
        PREVIOUS_SOURCE_IDENTIFIER(Announcement::getPreviousSourceAnnouncementIdentifier, null),
        CORRECTION_REASON(Announcement::getCorrectionCancellationReason, null);

        private final Function<Announcement, Object> getter;
        private final Object source;

        Field(Function<Announcement, Object> getter, Object source) {
            this.getter = getter;
            this.source = source;
        }

        Object valueOf(Announcement announcement) {
            return getter.apply(announcement);
        }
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

    /** 바탕 공고: LH처럼 공개 상태로 들어왔는지, SH·GH처럼 미확정으로 들어왔는지. */
    enum Base {
        PUBLISHED(fixture -> fixture),
        UNCONFIRMED(AnnouncementFixture::unconfirmed);

        private final UnaryOperator<AnnouncementFixture> change;

        Base(UnaryOperator<AnnouncementFixture> change) {
            this.change = change;
        }

        AnnouncementFixture apply(AnnouncementFixture fixture) {
            return change.apply(fixture);
        }
    }

    /** 바탕 공고에 얹는 보호 상태. */
    enum State {
        UNTOUCHED(fixture -> fixture),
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
    }
}
