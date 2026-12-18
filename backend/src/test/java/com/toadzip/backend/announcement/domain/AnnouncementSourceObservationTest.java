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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 기관 원천 값이 들어왔을 때 공고 상태마다 원천을 따를지(바뀜), 덮지 않고 원천 확인으로 돌릴지(검토)를 표로 고정한다. 규칙은 기관마다 같다.
 * 바뀜은 원천이 알려 준 필드를 모두 원천 값으로 바꾸고 지키는 필드만 그대로 둔 것이고, 바뀌지 않음은 원천 필드가 하나도 바뀌지 않은 것이다.
 * 필드 하나만 보면 필드별로 덮어쓰는 회귀를 놓친다.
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

    private static final Set<Field> SOURCE_FIELDS = EnumSet.of(Field.NAME, Field.SUPPLY_TYPE,
            Field.RECRUITMENT_TYPE, Field.POSTED_DATE, Field.APPLICATION_START, Field.APPLICATION_END,
            Field.WINNER_DATE, Field.ORIGINAL_URL);

    /**
     * 기관 원천 공고는 미확정으로 들어오므로 미확정 공고를 바탕으로 상태를 얹는다. 지키는 필드는 바뀜일 때 원천을 따르지 않는 필드다.
     * 확정 상태는 관리자가 고쳤거나(확정 대기) 정본을 확정했거나(확정 대기) 공개된(확정) 공고다.
     */
    @ParameterizedTest(name = "{0}: 바뀜={1}, 검토={2}, 지키는 필드=[{3}]")
    @CsvSource({
            "UNTOUCHED,          true,  false,",
            // 일정을 확인한 공고는 일정 전체를 지키고, 원천 일정이 다르면 원천 확인을 켠다.
            "SCHEDULE_REVIEWED,  true,  true,  APPLICATION_START APPLICATION_END WINNER_DATE",
            "ADMIN_REVISED,      false, true,",
            "SUPPLY_CONFIRMED,   false, true,",
            "PUBLISHED,          false, true,",
            "PUBLISHED_SCHEDULE_REVIEWED, false, true,",
            "TRASHED,            false, false,"
    })
    void 원천_값(State state, boolean changed, boolean review, String kept) {
        Announcement announcement = build(state);
        Map<Field, Object> before = snapshotBeforeSource(announcement);
        Instant adminUpdatedBefore = announcement.getAdminUpdatedAt();
        AnnouncementLifecycle lifecycleBefore = announcement.getLifecycle();

        boolean result = announcement.observeSource(source());

        assertThat(result).isEqualTo(changed);
        assertThat(snapshot(announcement)).isEqualTo(expectedAfter(before, changed, fields(kept)));
        assertThat(announcement.isSourceReviewRequired()).isEqualTo(review);
        assertThat(announcement.getAdminUpdatedAt()).isEqualTo(adminUpdatedBefore);
        assertThat(announcement.getLifecycle()).isEqualTo(lifecycleBefore);
    }

    /** 원천이 모르는(null) 값은 따르는 공고에서도 지우지 않고, 확정 공고와 다르다고 보지도 않는다. 일정은 원천이 주는 묶음째 따른다. */
    @ParameterizedTest(name = "{0}: 검토={1}")
    @CsvSource({
            "UNTOUCHED,        false",
            "ADMIN_REVISED,    false",
            "PUBLISHED,        false"
    })
    void 원천이_모르는_값은_지우지도_다르다고_보지도_않는다(State state, boolean review) {
        Announcement announcement = build(state);
        Map<Field, Object> before = snapshot(announcement);

        boolean result = announcement.observeSource(new AgencyAnnouncementSnapshot(null, null, null, null, null,
                null, null));

        assertThat(result).isFalse();
        assertThat(snapshot(announcement)).isEqualTo(before);
        assertThat(announcement.isSourceReviewRequired()).isEqualTo(review);
    }

    @Test
    void 원천을_따르는_공고는_원천이_읽지_못한_일정을_비우고_시작이_종료보다_늦은_기간은_읽지_못한_것으로_본다() {
        Announcement announcement = build(State.UNTOUCHED);

        boolean result = announcement.observeSource(new AgencyAnnouncementSnapshot(null, null, null, null, null,
                new AgencyAnnouncementSnapshot.Schedule(SOURCE_END, SOURCE_START, SOURCE_WINNER), null));

        assertThat(result).isTrue();
        assertThat(announcement.getApplicationStartDate()).isNull();
        assertThat(announcement.getApplicationEndDate()).isNull();
        assertThat(announcement.getWinnerAnnouncementDate()).isEqualTo(SOURCE_WINNER);
    }

    /** 정정·취소공고를 원공고에 잇는 것은 관리자가 고치거나 휴지통에 넣은 공고만 건너뛴다. 정본 확정은 막지 않는다. */
    @ParameterizedTest(name = "{0}: 이음={1}")
    @CsvSource({
            "UNTOUCHED,          true",
            "ADMIN_REVISED,      false",
            "SUPPLY_CONFIRMED,   true",
            "SCHEDULE_REVIEWED,  true",
            "PUBLISHED,          true",
            "TRASHED,            false"
    })
    void 정정공고_연결(State state, boolean linked) {
        Announcement original = announcement().build();
        Announcement revision = build(state);

        assertThat(revision.linkRevision(original, AnnouncementPublicationType.CORRECTION)).isEqualTo(linked);
        assertThat(revision.getPreviousAnnouncement() == original).isEqualTo(linked);
    }

    /** 원천 정정 사유는 관리자가 고칠 수 없는 값이라 관리자가 기본정보를 고친 공고와 휴지통 공고만 빼고 원천을 따른다. */
    @ParameterizedTest(name = "{0}: 정정 사유를 따름={1}")
    @CsvSource({
            "UNTOUCHED,          true",
            "ADMIN_REVISED,      false",
            "SUPPLY_CONFIRMED,   true",
            "SCHEDULE_REVIEWED,  true",
            "PUBLISHED,          true",
            "TRASHED,            false"
    })
    void 원천_정정_사유(State state, boolean follows) {
        Announcement announcement = build(state);

        announcement.observeSource(new AgencyAnnouncementSnapshot(null, null, null, null, null, null,
                "원천 정정 사유"));

        assertThat("원천 정정 사유".equals(announcement.getCorrectionCancellationReason())).isEqualTo(follows);
        assertThat(announcement.isSourceReviewRequired()).isFalse();
    }

    /**
     * 원천이 지금 값과 같은 값을 주면 보호된 공고라도 원천 확인을 켜지 않는다. 같은지 비교하지 않고 보호 상태면 늘 표시하면, 정제할 때마다
     * 관리자가 고치거나 정본을 확정한 공고가 모두 검토 대상이 된다.
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource({"UNTOUCHED", "SCHEDULE_REVIEWED", "ADMIN_REVISED", "SUPPLY_CONFIRMED", "PUBLISHED",
            "PUBLISHED_SCHEDULE_REVIEWED"})
    void 원천이_지금_값과_같으면_바꾸지도_원천_확인을_켜지도_않는다(State state) {
        Announcement announcement = build(state);

        boolean result = announcement.observeSource(new AgencyAnnouncementSnapshot(announcement.getName(),
                announcement.getPostedDate(), announcement.getOriginalUrl(), announcement.getSupplyType(),
                announcement.getRecruitmentType(), new AgencyAnnouncementSnapshot.Schedule(
                        announcement.getApplicationStartDate(), announcement.getApplicationEndDate(),
                        announcement.getWinnerAnnouncementDate()), null));

        assertThat(result).isFalse();
        assertThat(announcement.isSourceReviewRequired()).isFalse();
    }

    /**
     * 원천 확인은 일정을 확인했는지와 관계없이 원천 일정이 다르면 켠다(기관 공통). 기본정보는 그대로이고 일정만 다른 원천으로, 확정 공고와 일정을
     * 확인한 미확정 공고 모두 일정을 지키고 원천 확인을 켜는지 본다.
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource({"SCHEDULE_REVIEWED", "PUBLISHED", "PUBLISHED_SCHEDULE_REVIEWED"})
    void 원천_일정만_달라도_일정을_지키고_원천_확인을_켠다(State state) {
        Announcement announcement = build(state);
        LocalDate start = announcement.getApplicationStartDate();

        boolean result = announcement.observeSource(new AgencyAnnouncementSnapshot(announcement.getName(),
                announcement.getPostedDate(), announcement.getOriginalUrl(), announcement.getSupplyType(),
                announcement.getRecruitmentType(), new AgencyAnnouncementSnapshot.Schedule(SOURCE_START, SOURCE_END,
                announcement.getWinnerAnnouncementDate()), null));

        assertThat(result).isFalse();
        assertThat(announcement.getApplicationStartDate()).isEqualTo(start);
        assertThat(announcement.isSourceReviewRequired()).isTrue();
    }

    private static AgencyAnnouncementSnapshot source() {
        return new AgencyAnnouncementSnapshot(SOURCE_NAME, SOURCE_POSTED, SOURCE_URL, SOURCE_SUPPLY_TYPE,
                SOURCE_RECRUITMENT_TYPE, new AgencyAnnouncementSnapshot.Schedule(SOURCE_START, SOURCE_END,
                SOURCE_WINNER), null);
    }

    /** 미확정 바탕은 모집유형이 비어 있으므로 원천과 다른 값을 넣어, 모집유형을 따르는지도 보이게 한다. */
    private static Announcement build(State state) {
        Announcement announcement = state.apply(announcement()).build();
        if (announcement.getRecruitmentType() == null) {
            ReflectionTestUtils.setField(announcement, "recruitmentType",
                    RecruitmentType.NEW);
        }
        return announcement;
    }

    private static Map<Field, Object> snapshot(Announcement announcement) {
        Map<Field, Object> values = new EnumMap<>(Field.class);
        for (Field field : Field.values()) {
            values.put(field, field.valueOf(announcement));
        }
        return values;
    }

    /** 갱신 전 값을 떠 두고, 갱신 대상 필드가 원천 값과 이미 같아 바뀜을 가려내지 못하는 데이터가 아닌지 먼저 확인한다. */
    private static Map<Field, Object> snapshotBeforeSource(Announcement announcement) {
        Map<Field, Object> before = snapshot(announcement);
        for (Field field : SOURCE_FIELDS) {
            assertThat(before.get(field)).as("%s 갱신 전 값", field).isNotEqualTo(field.source);
        }
        return before;
    }

    /** 바뀜이면 대상 필드 중 지키는 필드만 빼고 원천 값이 되고, 그 밖의 필드는 모두 갱신 전 값 그대로다. */
    private static Map<Field, Object> expectedAfter(Map<Field, Object> before, boolean changed, Set<Field> kept) {
        Map<Field, Object> expected = new EnumMap<>(before);
        if (!changed) {
            return expected;
        }
        for (Field field : SOURCE_FIELDS) {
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

    /** 원천 반영 전후로 비교하는 공고 필드와 원천 값이다. 원천 값이 없는(null) 필드는 원천 반영이 바꾸면 안 되는 필드다. */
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

    /** 공고 상태. 공개(확정)만 공개 공고로 만들고 나머지는 원천처럼 미확정으로 들어온 공고에 얹는다. */
    enum State {
        UNTOUCHED(AnnouncementFixture::unconfirmed),
        SCHEDULE_REVIEWED(fixture -> fixture.unconfirmed().applicationPeriodConfirmed()),
        ADMIN_REVISED(fixture -> fixture.unconfirmed().adminRevised()),
        SUPPLY_CONFIRMED(fixture -> fixture.unconfirmed().supplyConfirmed()),
        PUBLISHED(fixture -> fixture),
        PUBLISHED_SCHEDULE_REVIEWED(AnnouncementFixture::applicationPeriodConfirmed),
        TRASHED(fixture -> fixture.unconfirmed().trashed());

        private final UnaryOperator<AnnouncementFixture> change;

        State(UnaryOperator<AnnouncementFixture> change) {
            this.change = change;
        }

        AnnouncementFixture apply(AnnouncementFixture fixture) {
            return change.apply(fixture);
        }
    }
}
